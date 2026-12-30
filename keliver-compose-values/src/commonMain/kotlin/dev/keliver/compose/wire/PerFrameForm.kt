/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.compose.wire

import androidx.compose.runtime.Immutable
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimatedRefCodec
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * MS4-51b (docs/PER_FRAME_LAMBDAS.md §5, docs/COMPOSE_GENERATOR_DESIGN.md §37): what crosses for a per-frame value lambda
 * (`LinearProgressIndicator(progress = { … })`, `Modifier.offset { … }`) instead of the lambda: the FORM the guest
 * recognised by probing it, which the host evaluates each frame against its own copy of the input. Nothing crosses
 * while the input moves; a new form crosses once per change of guest state, of the input's target or of its identity.
 *
 * **The wire, version 1** (frozen at 0.5.0; a later grammar is a new `"v"` and a new core lock level, never an edit):
 * ```
 * {"v":1,
 *  "in":{"anim":<AnimatedRef>,"t":"f"|"dp","to":<target>},   // absent: a constant form
 *  "out":[<component>, …],                                   // one per output component (a Float: 1; an IntOffset: x, y)
 *  "ctor":"IntOffset",                                       // absent for a Float
 *  "fb":[<number>, …]}                                       // the guest's own value at composition, per component
 * <component> = {"k":<number>}                               // a constant
 *             | {"pass":true}                                // the input itself, bitwise
 *             | {"lines":[<line>, …],"cuts":[<number>, …],"r":true?}
 * <line>      = [<intercept>]                                // a constant piece (a clamp's bound): exact
 *             | [<slope>,<intercept>]                        // slope * x + intercept, in Float, multiply then add
 * ```
 * `cuts` has one entry fewer than `lines` and increases strictly: piece `i` applies from `cuts[i-1]` (inclusive). With
 * exactly three pieces whose first and last are constant (a clamp), the middle piece's value is also clamped between
 * them. `"r":true` rounds the piece's value with `roundToInt()` (an Int output: one line only in version 1). The JSON is
 * CLOSED: an unknown key, an unknown component, a missing field, a non-finite number or cuts that do not increase are
 * errors ([PerFrameFormException]), never ignored; the host then draws [fallback] and reports once.
 *
 * **Version 2** (MS4-51b slice 2a, design §37.1) adds one input kind, a remote object's per-frame field, which the host
 * reads from its own state each frame:
 * ```
 * {"v":2,"in":{"remote":{"obj":"r4","cls":9,"m":1}}, …}               // the guest's object id, its class tag, the member's lock tag
 * ```
 * A guest writes the LOWEST version that carries its form: every form version 1 can express is still written as version 1,
 * byte for byte. A `remote` input in a version-1 form is an error.
 *
 * **Two inputs** (MS4-51b remainder, design §37.4; version 2 too: before the 0.5.0 freeze the output kinds and the inputs of
 * version 2 are one grammar, as §37.1's version rule says, and a form's payload is not in the lock): a second input `"in2"`
 * of either kind, and three component kinds over the two inputs (`x` is `in`, `y` is `in2`; each part is one of the
 * one-input kinds `k`, `pass` or `lines`, never nested):
 * ```
 * {"v":2,"in":<input>,"in2":<input>,"out":[…],"fb":[…]}
 * <component> = {"sum":[<part of x>,<part of y>]}      // a(x) + b(y), in Float
 *             | {"prod":[<part of x>,<part of y>]}     // a(x) * b(y), in Float
 *             | {"y":<part of y>}                      // follows the second input only
 *             | {"sprod":[k,m,<part of x>,<part of y>]} // k + m * (a(x) * b(y)), in Float, in that order
 * ```
 * (a part of `x` alone is the one-input kinds above). A component kind of this list in a form without `in2` is an error. A two-input
 * form has a Float, a `Layer:` or an `IntOffset` constructor; in an `IntOffset` form each component is a constant, a rounded line of
 * the first input, `{"y":<rounded line>}`, or `{"rnd":<sum | prod | sprod>}` (the value rounded with `roundToInt()`, design §37.4 (E)).
 *
 * **Three inputs** (design §37.4 (D); version 2 too): a third input `"in3"` (only with `in2`; never for an `IntOffset`) and
 * ```
 * <component> = {"z":<part of z>}                                   // follows the third input only
 *             | {"on":[i,j],"c":<sum | prod | sprod>}               // a component of two inputs over inputs i < j (0 to 2)
 * ```
 * A component follows at most TWO of the three inputs (a setter of a block that reads three); one that follows all three is refused
 * by the guest. New component kinds after 0.5.0 need a new wire version (`"v":3`) and a lock record (design §37.4).
 *
 * @form per-frame v2
 */
@Immutable
@Serializable(with = PerFrameForm.Codec::class)
public class PerFrameForm(
  /** The form as it crosses (the codec writes it as it is). */
  public val json: JsonElement,
) {
  override fun equals(other: Any?): Boolean = other is PerFrameForm && other.json == json
  override fun hashCode(): Int = json.hashCode()
  override fun toString(): String = "PerFrameForm($json)"

  /** The guest's own value at composition, per component, or null when even that cannot be read. */
  public fun fallback(): FloatArray? {
    val fb = (json as? JsonObject)?.get("fb") as? JsonArray ?: return null
    return FloatArray(fb.size) { (fb[it] as? JsonPrimitive)?.floatOrNull?.takeIf { f -> f.isFinite() } ?: return null }
  }

  /** Decodes the form for evaluation; throws [PerFrameFormException] for anything version 1 does not define. */
  public fun compile(): CompiledPerFrameForm = decode(json)

  @KeliverGeneratedApi
  public object Codec : JsonCodec<PerFrameForm>("dev.keliver.compose.wire.PerFrameForm") {
    override fun toJson(value: PerFrameForm): JsonElement = value.json
    override fun fromJson(json: JsonElement): PerFrameForm = PerFrameForm(json)
    override fun harmless(): PerFrameForm = PerFrameForm(JsonObject(emptyMap()))
  }

  public companion object {
    /** The newest grammar this side knows: [compile] accepts versions 1 to this one. */
    public const val VERSION: Int = 2

    /** The version a form with a remote-object input is written as (design §37.1). */
    public const val VERSION_REMOTE_INPUT: Int = 2

    /** The version a form with a second input is written as (design §37.4; the same grammar as the remote input's). */
    public const val VERSION_TWO_INPUTS: Int = 2
    public const val CTOR_INT_OFFSET: String = "IntOffset"
    public const val INPUT_FLOAT: String = "f"
    public const val INPUT_DP: String = "dp"
  }
}

/** A per-frame form a host cannot evaluate (a newer grammar, or a malformed one). */
public class PerFrameFormException internal constructor(
  message: String,
  /** Why, in one of three fixed texts: a report may show it, where [message] can quote the form. */
  public val reason: String,
) : IllegalArgumentException(message)

/** The texts of [PerFrameFormException.reason]. */
internal object PerFrameRefusal {
  const val UNKNOWN_VERSION = "its version is not known to this host"
  const val UNKNOWN_PART = "it has a part that is not known to this host"
  const val MALFORMED = "it is malformed"
}

/** The input a form follows: an animated reference (the host runs the real `animate*AsState` for it). */
public class PerFrameInput(
  public val ref: AnimatedRef,
  /** [PerFrameForm.INPUT_FLOAT] or [PerFrameForm.INPUT_DP]. */
  public val type: String,
  /** The reference's current target (a Dp's value in dp). */
  public val target: Float,
)

/**
 * MS4-51b slice 2a (wire version 2): the input is a remote object's per-frame field, which the host reads from its own
 * state: [obj] the guest's object id (`RemoteObjectWire.id`), [cls] its class tag (`RemoteObjectWire.type`), [member]
 * the field's lock tag.
 */
public class PerFrameRemoteInput(public val obj: String, public val cls: Int, public val member: Int) {
  override fun equals(other: Any?): Boolean = other is PerFrameRemoteInput && other.obj == obj && other.cls == cls && other.member == member
  override fun hashCode(): Int = (obj.hashCode() * 31 + cls) * 31 + member
  override fun toString(): String = "PerFrameRemoteInput($obj, class $cls, member $member)"
}

/** One output component of a form. */
public sealed class PerFrameComponent {
  /** The value for input [x], in `Float` (an Int output's value as a Float). */
  public abstract fun eval(x: Float): Float

  /** The value for the two inputs [x] and [y] (a form with `in2`); a one-input component follows [x] only. */
  public open fun eval2(x: Float, y: Float): Float = eval(x)

  /** The value for the three inputs (a form with `in3`, design §37.4 (D)); a component of two inputs follows [x] and [y]. */
  public open fun eval3(x: Float, y: Float, z: Float): Float = eval2(x, y)

  /** The value for two inputs as an `Int` output takes it (an `IntOffset` form with `in2`, design §37.4 (E)). */
  public open fun evalInt2(x: Float, y: Float): Int = evalInt(x)

  /** [evalInt2], or null where the value is NaN (`0 * Infinity`), which `roundToInt()` refuses: the host then draws `fb`. */
  public open fun evalInt2OrNull(x: Float, y: Float): Int? = evalInt2(x, y)

  /** Follows the THIRD input only (version 2, `{"z":…}`): [inner] over `z`. */
  public class OfThird(public val inner: PerFrameComponent) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a third-input component needs three inputs")
    override fun eval2(x: Float, y: Float): Float = throw IllegalStateException("a third-input component needs three inputs")
    override fun eval3(x: Float, y: Float, z: Float): Float = inner.eval(z)
    override fun toString(): String = "of the third input: $inner"
  }

  /**
   * A component of TWO inputs over the pair of a three-input form that is not the first two (version 2,
   * `{"on":[i,j],"c":<component>}`, `i < j`, each 0 to 2): [inner] is evaluated with input `i` as its first and `j` as its second.
   */
  public class On(public val i: Int, public val j: Int, public val inner: PerFrameComponent) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a component over a pair of inputs needs three inputs")
    override fun eval2(x: Float, y: Float): Float = throw IllegalStateException("a component over a pair of inputs needs three inputs")
    override fun eval3(x: Float, y: Float, z: Float): Float = inner.eval2(pick(i, x, y, z), pick(j, x, y, z))
    private fun pick(n: Int, x: Float, y: Float, z: Float): Float = if (n == 0) {
      x
    } else if (n == 1) {
      y
    } else {
      z
    }
    override fun toString(): String = "over inputs $i and $j: $inner"
  }

  /**
   * [inner] (a sum, a product or a shifted product of two inputs) rounded with `roundToInt()`: an `IntOffset` component over
   * two inputs (version 2, `{"rnd":<component>}`; design §37.4 (E)). Its Float value is the rounded Int, as a `Lines` with
   * `"r":true` gives.
   */
  public class Rounded(public val inner: PerFrameComponent) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a rounded component of two inputs needs both inputs")
    override fun eval2(x: Float, y: Float): Float = inner.eval2(x, y).let { if (it.isNaN()) it else it.roundToInt().toFloat() }
    override fun evalInt2(x: Float, y: Float): Int = inner.eval2(x, y).roundToInt()
    override fun evalInt2OrNull(x: Float, y: Float): Int? = inner.eval2(x, y).takeIf { !it.isNaN() }?.roundToInt()
    override fun toString(): String = "rounded ($inner)"
  }

  /** Follows the SECOND input only (version 2, `{"y":…}`): [inner] over `y`. */
  public class OfSecond(public val inner: PerFrameComponent) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a second-input component needs both inputs")
    override fun eval2(x: Float, y: Float): Float = inner.eval(y)
    override fun evalInt2(x: Float, y: Float): Int = inner.evalInt(y)
    override fun toString(): String = "of the second input: $inner"
  }

  /** `a(x) + b(y)`, in `Float` (version 2, `{"sum":[a,b]}`). */
  public class Sum(public val a: PerFrameComponent, public val b: PerFrameComponent) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a sum of two inputs needs both inputs")
    override fun eval2(x: Float, y: Float): Float = a.eval(x) + b.eval(y)
    override fun toString(): String = "($a) + ($b)"
  }

  /** `a(x) * b(y)`, in `Float` (version 2, `{"prod":[a,b]}`). */
  public class Prod(public val a: PerFrameComponent, public val b: PerFrameComponent) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a product of two inputs needs both inputs")
    override fun eval2(x: Float, y: Float): Float = a.eval(x) * b.eval(y)
    override fun toString(): String = "($a) * ($b)"
  }

  /**
   * `k + m * (a(x) * b(y))`, in `Float`, in that order: multiply the parts, scale, then add (version 2, `{"sprod":[k,m,a,b]}`;
   * design §37.4: a shifted or scaled product, `1f - p * q`).
   */
  public class ShiftedProd(
    public val k: Float,
    public val m: Float,
    public val a: PerFrameComponent,
    public val b: PerFrameComponent,
  ) : PerFrameComponent() {
    override fun eval(x: Float): Float = throw IllegalStateException("a shifted product of two inputs needs both inputs")
    override fun eval2(x: Float, y: Float): Float = k + m * (a.eval(x) * b.eval(y))
    override fun toString(): String = "$k + $m * (($a) * ($b))"
  }

  /** The value for input [x] as an `Int` output takes it (`roundToInt()`, exact beyond 2^24 where [eval]'s Float is not). */
  public open fun evalInt(x: Float): Int = eval(x).roundToInt()

  /**
   * [evalInt], or null where the value is NaN (an input that is infinite, times a slope of 0), which `roundToInt()` refuses: the host
   * then draws `fb`, as for two inputs ([evalInt2OrNull]).
   */
  public open fun evalIntOrNull(x: Float): Int? = eval(x).takeIf { !it.isNaN() }?.roundToInt()

  public class Constant(public val value: Float) : PerFrameComponent() {
    override fun eval(x: Float): Float = value
    override fun toString(): String = "constant $value"
  }

  public object PassThrough : PerFrameComponent() {
    override fun eval(x: Float): Float = x
    override fun toString(): String = "pass-through"
  }

  /**
   * Continuous piecewise-linear: piece `i` applies from `cuts[i - 1]`; a constant piece returns its value exactly. With
   * [rounded], `roundToInt()` of the value (an Int output).
   */
  public class Lines(
    public val cuts: FloatArray,
    public val slopes: FloatArray,
    public val intercepts: FloatArray,
    public val constant: BooleanArray,
    public val rounded: Boolean,
  ) : PerFrameComponent() {
    private val clampLo: Float
    private val clampHi: Float
    private val clamped: Boolean = slopes.size == 3 && constant[0] && constant[2]

    init {
      clampLo = if (clamped) minOf(intercepts[0], intercepts[2]) else 0f
      clampHi = if (clamped) maxOf(intercepts[0], intercepts[2]) else 0f
    }

    override fun eval(x: Float): Float = if (rounded) unrounded(x).let { if (it.isNaN()) it else it.roundToInt().toFloat() } else unrounded(x)

    override fun evalInt(x: Float): Int = unrounded(x).roundToInt()

    override fun evalIntOrNull(x: Float): Int? = unrounded(x).takeIf { !it.isNaN() }?.roundToInt()

    private fun unrounded(x: Float): Float {
      var i = 0
      while (i < cuts.size && x >= cuts[i]) i++
      // Multiply, then add, in Float: two IEEE operations (Kotlin does not fuse them).
      val y = if (constant[i]) intercepts[i] else slopes[i] * x + intercepts[i]
      return if (clamped) y.coerceIn(clampLo, clampHi) else y
    }

    override fun toString(): String = buildString {
      append(if (rounded) "rounded " else "").append("lines")
      for (i in slopes.indices) {
        append(if (i == 0) " [" else " [from ${cuts[i - 1]}: ")
        append(if (constant[i]) "${intercepts[i]}" else "${slopes[i]}x + ${intercepts[i]}").append(']')
      }
    }
  }
}

/** A decoded form: what a host evaluates each frame. */
@KeliverGeneratedApi
public class CompiledPerFrameForm(
  /** An animated input, or null (a remote input: [remote]; a constant form: both null). */
  public val input: PerFrameInput?,
  public val components: List<PerFrameComponent>,
  /** Null for a Float; [PerFrameForm.CTOR_INT_OFFSET]. */
  public val ctor: String?,
  public val fallback: FloatArray,
  /** A remote object's per-frame field (version 2), or null. */
  public val remote: PerFrameRemoteInput?,
  /** The second input (version 2, design §37.4): an animated one, or null. At most one of [input2] and [remote2]. */
  public val input2: PerFrameInput?,
  /** The second input when it is a remote object's per-frame field, or null. */
  public val remote2: PerFrameRemoteInput?,
  /** The third input (version 2, design §37.4 (D)): an animated one, or null. At most one of [input3] and [remote3]. */
  public val input3: PerFrameInput?,
  /** The third input when it is a remote object's per-frame field, or null. */
  public val remote3: PerFrameRemoteInput?,
) {
  public constructor(
    input: PerFrameInput?,
    components: List<PerFrameComponent>,
    ctor: String?,
    fallback: FloatArray,
    remote: PerFrameRemoteInput?,
    input2: PerFrameInput?,
    remote2: PerFrameRemoteInput?,
  ) : this(input, components, ctor, fallback, remote, input2, remote2, null, null)

  public constructor(input: PerFrameInput?, components: List<PerFrameComponent>, ctor: String?, fallback: FloatArray, remote: PerFrameRemoteInput?) :
    this(input, components, ctor, fallback, remote, null, null, null, null)

  public constructor(input: PerFrameInput?, components: List<PerFrameComponent>, ctor: String?, fallback: FloatArray) :
    this(input, components, ctor, fallback, null, null, null, null, null)

  /** Whether the form has a second input. */
  public val hasSecond: Boolean get() = input2 != null || remote2 != null

  /** Whether the form has a third input (it then has a second). */
  public val hasThird: Boolean get() = input3 != null || remote3 != null

  /** Component [index]'s value for the three inputs (a form with a third input). */
  public fun eval3(index: Int, x: Float, y: Float, z: Float): Float = components[index].eval3(x, y, z)

  /** Component [index]'s value for the two inputs, as an `Int` output takes it (an `IntOffset` form with a second input). */
  public fun evalInt2(index: Int, x: Float, y: Float): Int = components[index].evalInt2(x, y)

  /** [evalInt2], or null where the value is NaN. */
  public fun evalInt2OrNull(index: Int, x: Float, y: Float): Int? = components[index].evalInt2OrNull(x, y)

  /** Component [index]'s value for input [x]. */
  public fun eval(index: Int, x: Float): Float = components[index].eval(x)

  /** Component [index]'s value for the two inputs (a form with a second input). */
  public fun eval2(index: Int, x: Float, y: Float): Float = components[index].eval2(x, y)

  /** Component [index]'s value for input [x], as an `Int` output takes it. */
  public fun evalInt(index: Int, x: Float): Int = components[index].evalInt(x)

  /** [evalInt], or null where the value is NaN. */
  public fun evalIntOrNull(index: Int, x: Float): Int? = components[index].evalIntOrNull(x)
}

private fun fail(message: String, reason: String = PerFrameRefusal.MALFORMED): Nothing =
  throw PerFrameFormException("Keliver: a per-frame form this host cannot evaluate: $message", reason)

private fun JsonObject.closed(allowed: Set<String>, what: String) {
  for (k in keys) if (k !in allowed) fail("$what has an unknown key '$k'", PerFrameRefusal.UNKNOWN_PART)
}

private fun JsonElement?.finite(what: String): Float {
  val p = this as? JsonPrimitive ?: fail("$what is not a number")
  if (p.isString) fail("$what is not a number")
  val d = p.doubleOrNull ?: fail("$what is not a number")
  // Rounded to a real Float through its bits (on Kotlin/JS `toFloat()` alone keeps the double, so 1e39 would pass).
  val f = Float.fromBits(d.toFloat().toRawBits())
  if (!f.isFinite()) fail("$what is not finite")
  return f
}

private fun decode(json: JsonElement): CompiledPerFrameForm {
  val o = json as? JsonObject ?: fail("not an object")
  o.closed(setOf("v", "in", "in2", "in3", "out", "ctor", "fb"), "the form")
  val v = (o["v"] as? JsonPrimitive)?.intOrNull ?: fail("no version")
  if (v !in 1..PerFrameForm.VERSION) fail("version $v (this host knows 1 to ${PerFrameForm.VERSION})", PerFrameRefusal.UNKNOWN_VERSION)
  val inJson = o["in"]
  val remote = (inJson as? JsonObject)?.takeIf { "remote" in it }?.let { decodeRemoteInput(it, v) }
  val input = if (remote == null) inJson?.let { decodeInput(it) } else null
  val in2Json = o["in2"]
  if (in2Json != null) {
    if (v < PerFrameForm.VERSION_TWO_INPUTS) fail("a second input in a version-$v form (it needs version ${PerFrameForm.VERSION_TWO_INPUTS})")
    if (inJson == null) fail("'in2' without 'in'")
  }
  val remote2 = (in2Json as? JsonObject)?.takeIf { "remote" in it }?.let { decodeRemoteInput(it, v) }
  val input2 = if (remote2 == null) in2Json?.let { decodeInput(it) } else null
  val twoInputs = in2Json != null
  val in3Json = o["in3"]
  if (in3Json != null) {
    if (v < PerFrameForm.VERSION_TWO_INPUTS) fail("a third input in a version-$v form (it needs version ${PerFrameForm.VERSION_TWO_INPUTS})")
    if (in2Json == null) fail("'in3' without 'in2'")
  }
  val remote3 = (in3Json as? JsonObject)?.takeIf { "remote" in it }?.let { decodeRemoteInput(it, v) }
  val input3 = if (remote3 == null) in3Json?.let { decodeInput(it) } else null
  val inputCount = if (in3Json != null) {
    3
  } else if (twoInputs) {
    2
  } else {
    1
  }
  val out = o["out"] as? JsonArray ?: fail("no 'out'")
  if (out.isEmpty()) fail("'out' is empty")
  val components = out.mapIndexed { i, c -> decodeComponent(c, i, inputCount, nested = false) }
  val ctor = o["ctor"]?.let { c ->
    val s = (c as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("'ctor' is not a string")
    // MS4-51b slice 2b: the layer output kind (PerFrameLayerForm), version 2 and later; its component count is its setter list's.
    if (s != PerFrameForm.CTOR_INT_OFFSET && !s.startsWith(PerFrameLayerForm.PREFIX)) fail("an unknown constructor '$s'", PerFrameRefusal.UNKNOWN_PART)
    if (s.startsWith(PerFrameLayerForm.PREFIX) && v < 2) fail("a layer form in a version-$v form (it needs version 2)")
    s
  }
  val layerNames = PerFrameLayerForm.names(ctor)
  val expected = layerNames?.size ?: if (ctor == PerFrameForm.CTOR_INT_OFFSET) 2 else 1
  if (components.size != expected) fail("${components.size} components where ${ctor ?: "a Float"} has $expected")
  if (input == null && remote == null && components.any { it !is PerFrameComponent.Constant }) fail("a form with no input must be constant")
  if (ctor == PerFrameForm.CTOR_INT_OFFSET && components.any { it is PerFrameComponent.PassThrough }) fail("an Int component cannot pass a Float input through")
  if (inputCount == 3 && ctor == PerFrameForm.CTOR_INT_OFFSET) fail("an IntOffset form with three inputs (version 2 has three inputs for a Float or a layer form)")
  if (twoInputs && ctor == PerFrameForm.CTOR_INT_OFFSET) {
    // Design §37.4 (E): an Int component over two inputs is a constant, a rounded line of one input, or a rounded sum, product or shifted product.
    for ((i, c) in components.withIndex()) {
      val own = if (c is PerFrameComponent.OfSecond) c.inner else c
      if (own is PerFrameComponent.PassThrough || c is PerFrameComponent.Sum || c is PerFrameComponent.Prod || c is PerFrameComponent.ShiftedProd) {
        fail("component $i of an IntOffset form is not rounded (an Int component of two inputs is a rounded line of one, or a rounded sum, product or shifted product)")
      }
    }
  }
  if (ctor != PerFrameForm.CTOR_INT_OFFSET && components.any { it is PerFrameComponent.Rounded }) fail("a rounded component outside an IntOffset form")
  val fb = o["fb"] as? JsonArray ?: fail("no 'fb'")
  if (fb.size != expected) fail("'fb' has ${fb.size} values where $expected are needed")
  val fallback = FloatArray(fb.size) { fb[it].finite("fb[$it]") }
  return CompiledPerFrameForm(input, components, ctor, fallback, remote, input2, remote2, input3, remote3)
}

/** Version 2's remote input: `{"remote":{"obj":<string>,"cls":<int>,"m":<int>}}`, closed. */
internal fun decodeRemoteInput(o: JsonObject, version: Int): PerFrameRemoteInput {
  o.closed(setOf("remote"), "'in' with a remote input")
  if (version < PerFrameForm.VERSION_REMOTE_INPUT) fail("a remote input in a version-$version form (it needs version ${PerFrameForm.VERSION_REMOTE_INPUT})")
  val r = o["remote"] as? JsonObject ?: fail("'remote' is not an object")
  r.closed(setOf("obj", "cls", "m"), "'remote'")
  val obj = (r["obj"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("'remote' has no object id")
  fun int(key: String): Int = (r[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: fail("'remote' has no integer '$key'")
  return PerFrameRemoteInput(obj, int("cls"), int("m"))
}

internal fun decodeInput(json: JsonElement): PerFrameInput {
  val o = json as? JsonObject ?: fail("'in' is not an object")
  o.closed(setOf("anim", "t", "to"), "'in'")
  val anim = o["anim"] ?: fail("'in' has no 'anim'")
  if (anim !is JsonObject) fail("'anim' is not an object")
  val ref = try {
    AnimatedRefCodec.fromJson(anim)
  } catch (e: Exception) {
    fail("'anim' is not an animated reference (${e.message})")
  }
  val t = (o["t"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail("'in' has no type")
  if (t != PerFrameForm.INPUT_FLOAT && t != PerFrameForm.INPUT_DP) fail("an unknown input type '$t'", PerFrameRefusal.UNKNOWN_PART)
  return PerFrameInput(ref, t, o["to"].finite("'to'"))
}

private val MULTI_INPUT_KINDS = listOf("sum", "prod", "y", "sprod", "z", "on", "rnd")

/** [inputs] is how many inputs the form has (1 to 3): the component kinds over more than one need that many. */
private fun decodeComponent(json: JsonElement, index: Int, inputs: Int, nested: Boolean): PerFrameComponent {
  val o = json as? JsonObject ?: fail("component $index is not an object")
  return when {
    MULTI_INPUT_KINDS.any { it in o } -> {
      val kind = MULTI_INPUT_KINDS.first { it in o }
      o.closed(if (kind == "on") setOf("on", "c") else setOf(kind), "component $index")
      if (nested) fail("component $index nests a '$kind' inside another component")
      val needs = if (kind == "z" || kind == "on") 3 else 2
      if (inputs < needs) {
        fail("component $index is a '$kind' in a form with ${if (inputs == 1) "one input" else "two inputs"} (it needs $needs)")
      }
      fun part(e: JsonElement) = decodeComponent(e, index, inputs, nested = true)
      fun parts(n: Int): List<PerFrameComponent> {
        val a = o.getValue(kind) as? JsonArray ?: fail("component $index's '$kind' is not an array")
        if (a.size != n) fail("component $index's '$kind' has ${a.size} parts ($n needed)")
        return a.map(::part)
      }
      when (kind) {
        "sprod" -> {
          val parts = o.getValue(kind) as? JsonArray ?: fail("component $index's 'sprod' is not an array")
          if (parts.size != 4) fail("component $index's 'sprod' has ${parts.size} entries (k, m and two parts: 4 needed)")
          PerFrameComponent.ShiftedProd(
            parts[0].finite("component $index's 'sprod' offset"),
            parts[1].finite("component $index's 'sprod' scale"),
            part(parts[2]),
            part(parts[3]),
          )
        }
        "y" -> PerFrameComponent.OfSecond(part(o.getValue("y")))
        "z" -> PerFrameComponent.OfThird(part(o.getValue("z")))
        "sum" -> parts(2).let { PerFrameComponent.Sum(it[0], it[1]) }
        "prod" -> parts(2).let { PerFrameComponent.Prod(it[0], it[1]) }
        "on" -> {
          val pair = o.getValue("on") as? JsonArray ?: fail("component $index's 'on' is not an array")
          val ij = pair.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull ?: fail("component $index's 'on' has a non-integer") }
          if (ij.size != 2 || ij[0] !in 0..2 || ij[1] !in 0..2 || ij[0] >= ij[1]) fail("component $index's 'on' is not a pair of inputs i < j, each 0 to 2")
          val c = decodeComponent(o["c"] ?: fail("component $index's 'on' has no 'c'"), index, inputs, nested = false)
          if (c !is PerFrameComponent.Sum && c !is PerFrameComponent.Prod && c !is PerFrameComponent.ShiftedProd) {
            fail("component $index's 'on' is over something other than a sum, a product or a shifted product")
          }
          PerFrameComponent.On(ij[0], ij[1], c)
        }
        else -> {
          // "rnd": a sum, a product or a shifted product of two inputs, rounded (an IntOffset component).
          val c = decodeComponent(o.getValue("rnd"), index, inputs, nested = false)
          if (c !is PerFrameComponent.Sum && c !is PerFrameComponent.Prod && c !is PerFrameComponent.ShiftedProd) {
            fail("component $index's 'rnd' rounds something other than a sum, a product or a shifted product of two inputs")
          }
          PerFrameComponent.Rounded(c)
        }
      }
    }
    "k" in o -> {
      o.closed(setOf("k"), "component $index")
      PerFrameComponent.Constant(o["k"].finite("component $index's constant"))
    }
    "pass" in o -> {
      o.closed(setOf("pass"), "component $index")
      if ((o["pass"] as? JsonPrimitive)?.booleanOrNull != true) fail("component $index's 'pass' is not true")
      PerFrameComponent.PassThrough
    }
    "lines" in o -> {
      o.closed(setOf("lines", "cuts", "r"), "component $index")
      val lines = o["lines"] as? JsonArray ?: fail("component $index's 'lines' is not an array")
      if (lines.isEmpty() || lines.size > MAX_PIECES) fail("component $index has ${lines.size} pieces (1 to $MAX_PIECES)")
      val cuts = (o["cuts"] ?: JsonArray(emptyList())) as? JsonArray ?: fail("component $index's 'cuts' is not an array")
      if (cuts.size != lines.size - 1) fail("component $index has ${cuts.size} cuts for ${lines.size} pieces")
      val c = FloatArray(cuts.size) { cuts[it].finite("component $index's cut $it") }
      for (i in 1 until c.size) if (c[i] <= c[i - 1]) fail("component $index's cuts do not increase")
      val slopes = FloatArray(lines.size)
      val intercepts = FloatArray(lines.size)
      val constant = BooleanArray(lines.size)
      for ((i, l) in lines.withIndex()) {
        val a = l as? JsonArray ?: fail("component $index's piece $i is not an array")
        when (a.size) {
          1 -> {
            constant[i] = true
            intercepts[i] = a[0].finite("component $index's piece $i")
          }
          2 -> {
            slopes[i] = a[0].finite("component $index's piece $i's slope")
            intercepts[i] = a[1].finite("component $index's piece $i's intercept")
          }
          else -> fail("component $index's piece $i has ${a.size} numbers")
        }
      }
      val r = o["r"]?.let { (it as? JsonPrimitive)?.booleanOrNull ?: fail("component $index's 'r' is not a boolean") } ?: false
      if (r && lines.size != 1) fail("component $index is rounded with ${lines.size} pieces (version 1 rounds one line)")
      PerFrameComponent.Lines(c, slopes, intercepts, constant, r)
    }
    else -> fail("component $index is of an unknown kind (${o.keys})", PerFrameRefusal.UNKNOWN_PART)
  }
}

/** At most 4 corners (docs/PER_FRAME_LAMBDAS.md §3.1 step 5). */
private const val MAX_PIECES = 5

/** Writes a component (the guest's side of the codec). */
@KeliverGeneratedApi
public fun PerFrameComponent.toJson(): JsonElement = when (this) {
  is PerFrameComponent.Constant -> JsonObject(mapOf("k" to JsonPrimitive(value.toCompact())))
  PerFrameComponent.PassThrough -> JsonObject(mapOf("pass" to JsonPrimitive(true)))
  is PerFrameComponent.OfSecond -> JsonObject(mapOf("y" to inner.toJson()))
  is PerFrameComponent.OfThird -> JsonObject(mapOf("z" to inner.toJson()))
  is PerFrameComponent.On -> JsonObject(mapOf("on" to JsonArray(listOf(JsonPrimitive(i), JsonPrimitive(j))), "c" to inner.toJson()))
  is PerFrameComponent.Rounded -> JsonObject(mapOf("rnd" to inner.toJson()))
  is PerFrameComponent.Sum -> JsonObject(mapOf("sum" to JsonArray(listOf(a.toJson(), b.toJson()))))
  is PerFrameComponent.Prod -> JsonObject(mapOf("prod" to JsonArray(listOf(a.toJson(), b.toJson()))))
  is PerFrameComponent.ShiftedProd -> JsonObject(
    mapOf("sprod" to JsonArray(listOf(JsonPrimitive(k.toCompact()), JsonPrimitive(m.toCompact()), a.toJson(), b.toJson()))),
  )
  is PerFrameComponent.Lines -> JsonObject(
    buildMap {
      put(
        "lines",
        JsonArray(
          slopes.indices.map { i ->
            if (constant[i]) {
              JsonArray(listOf(JsonPrimitive(intercepts[i].toCompact())))
            } else {
              JsonArray(listOf(JsonPrimitive(slopes[i].toCompact()), JsonPrimitive(intercepts[i].toCompact())))
            }
          },
        ),
      )
      if (cuts.isNotEmpty()) put("cuts", JsonArray(cuts.map { JsonPrimitive(it.toCompact()) }))
      if (rounded) put("r", JsonPrimitive(true))
    },
  )
}

/** Writes a form whose input is a remote object's per-frame field: version 2 (the guest's side of the codec). */
@KeliverGeneratedApi
public fun perFrameFormJson(remote: PerFrameRemoteInput, components: List<PerFrameComponent>, ctor: String?, fallback: FloatArray): PerFrameForm =
  PerFrameForm(
    JsonObject(
      buildMap {
        put("v", JsonPrimitive(PerFrameForm.VERSION_REMOTE_INPUT))
        put(
          "in",
          JsonObject(
            mapOf(
              "remote" to JsonObject(
                mapOf("obj" to JsonPrimitive(remote.obj), "cls" to JsonPrimitive(remote.cls), "m" to JsonPrimitive(remote.member)),
              ),
            ),
          ),
        )
        put("out", JsonArray(components.map { it.toJson() }))
        if (ctor != null) put("ctor", JsonPrimitive(ctor))
        put("fb", JsonArray(fallback.map { JsonPrimitive(it.toCompact()) }))
      },
    ),
  )

internal fun animatedInputJson(input: PerFrameInput): JsonElement = JsonObject(
  mapOf("anim" to AnimatedRefCodec.toJson(input.ref), "t" to JsonPrimitive(input.type), "to" to JsonPrimitive(input.target.toCompact())),
)

internal fun remoteInputJson(remote: PerFrameRemoteInput): JsonElement = JsonObject(
  mapOf("remote" to JsonObject(mapOf("obj" to JsonPrimitive(remote.obj), "cls" to JsonPrimitive(remote.cls), "m" to JsonPrimitive(remote.member)))),
)

/**
 * Writes a form with TWO inputs (design §37.4), each an animated reference ([first], [second]) or a remote object's
 * per-frame field ([firstRemote], [secondRemote]): version 2, `in` and `in2`. The components are over the two inputs
 * (`sum`, `prod`, `y`, or the one-input kinds over the first).
 */
@KeliverGeneratedApi
public fun perFrameFormJson(
  first: PerFrameInput?,
  firstRemote: PerFrameRemoteInput?,
  second: PerFrameInput?,
  secondRemote: PerFrameRemoteInput?,
  components: List<PerFrameComponent>,
  ctor: String?,
  fallback: FloatArray,
): PerFrameForm {
  require((first == null) != (firstRemote == null) && (second == null) != (secondRemote == null)) { "each input is animated or remote" }
  return PerFrameForm(
    JsonObject(
      buildMap {
        put("v", JsonPrimitive(PerFrameForm.VERSION_TWO_INPUTS))
        put("in", first?.let(::animatedInputJson) ?: remoteInputJson(firstRemote!!))
        put("in2", second?.let(::animatedInputJson) ?: remoteInputJson(secondRemote!!))
        put("out", JsonArray(components.map { it.toJson() }))
        if (ctor != null) put("ctor", JsonPrimitive(ctor))
        put("fb", JsonArray(fallback.map { JsonPrimitive(it.toCompact()) }))
      },
    ),
  )
}

/**
 * Writes a form with THREE inputs (design §37.4 (D)): version 2, `in`, `in2` and `in3`, each an animated reference or a remote
 * object's per-frame field (the first of each pair that is non-null). The components are over the three inputs (`z`, `on`,
 * `z`, `on`, and the kinds of one and two inputs).
 */
@KeliverGeneratedApi
public fun perFrameFormJson(
  inputs: List<PerFrameInput?>,
  remotes: List<PerFrameRemoteInput?>,
  components: List<PerFrameComponent>,
  ctor: String?,
  fallback: FloatArray,
): PerFrameForm {
  require(inputs.size == 3 && remotes.size == 3 && (0..2).all { (inputs[it] == null) != (remotes[it] == null) }) { "three inputs, each animated or remote" }
  return PerFrameForm(
    JsonObject(
      buildMap {
        put("v", JsonPrimitive(PerFrameForm.VERSION_TWO_INPUTS))
        for ((n, key) in listOf("in", "in2", "in3").withIndex()) {
          put(key, inputs[n]?.let(::animatedInputJson) ?: remoteInputJson(remotes[n]!!))
        }
        put("out", JsonArray(components.map { it.toJson() }))
        if (ctor != null) put("ctor", JsonPrimitive(ctor))
        put("fb", JsonArray(fallback.map { JsonPrimitive(it.toCompact()) }))
      },
    ),
  )
}

/** Writes a whole form with an animated input or none: version 1, as slice 1 wrote it (the guest's side of the codec). */
@KeliverGeneratedApi
public fun perFrameFormJson(input: PerFrameInput?, components: List<PerFrameComponent>, ctor: String?, fallback: FloatArray): PerFrameForm =
  PerFrameForm(
    JsonObject(
      buildMap {
        put("v", JsonPrimitive(1))
        if (input != null) {
          put(
            "in",
            JsonObject(
              mapOf(
                "anim" to AnimatedRefCodec.toJson(input.ref),
                "t" to JsonPrimitive(input.type),
                "to" to JsonPrimitive(input.target.toCompact()),
              ),
            ),
          )
        }
        put("out", JsonArray(components.map { it.toJson() }))
        if (ctor != null) put("ctor", JsonPrimitive(ctor))
        put("fb", JsonArray(fallback.map { JsonPrimitive(it.toCompact()) }))
      },
    ),
  )
