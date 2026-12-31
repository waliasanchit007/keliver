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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.COLOR_READ
import dev.keliver.compose.animation.core.DP_READ
import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameRemoteInput
import dev.keliver.compose.wire.RecordedDrawForm
import dev.keliver.compose.wire.RecordedDrawInput
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Runs the recordings of one drawing at [place] (`Canvas { … }`, as a message names it), and knows which moving values they read
 * (docs/MOVING_DRAWINGS.md). It lives as long as the drawing: what it learned of a value's range is used by the next recording.
 */
@KeliverGeneratedApi
public class MovingDrawing(private val place: String) {
  private val ranges = HashMap<Any, SeenRange>()
  private var kept: Kept? = null
  private var solved = 0
  private var refused = 0

  private var references: List<Pair<ReadHandle<*>, AnimatedRef>> = emptyList()
  private var generation = 0

  /**
   * A number that changes when an animation the last recording named has another spec, or an infinite one another end, which no state read
   * shows. Asked in composition, and captured by the recording's lambda, so that a changed one records again.
   */
  public fun references(): Int {
    if (references.any { (handle, ref) -> handle.ref != ref }) {
      references = emptyList()
      generation++
    }
    return generation
  }

  /**
   * Runs [record] at rest: an animated value gives its target, as ever, and a gesture's field stays an ordinary read. In a debug build
   * ([debug]) each animated value read is reported once: the drawing shows its target at once, where Compose moves.
   */
  public fun <R> still(debug: Boolean, record: () -> R): R {
    val run = ProbeRun().apply { remoteLive = true }
    val result = probing(run, record)
    if (debug) {
      for (read in run.discovered.keys) AnimationMismatches.report("`$place` reads ${named(read)}. $JUMPS $INSTEAD")
    }
    return result
  }

  /**
   * The commands of [record] at rest and, when they read values the host moves, the form that says how they follow them, as the last
   * command. [record] is told whether it is a trial run (whose failures are ours to see). [ready] false (the size it
   * read is not known): its result is not going to be drawn, and nothing more is run or reported.
   *
   * A drawing that cannot follow is recorded as on a host that moves nothing ([still]) and says so once, in every build.
   */
  public fun record(record: (trial: Boolean) -> JsonArray, ready: () -> Boolean): JsonArray {
    // It could not follow, several times over: not tried on every recording for ever. It has said so.
    if (refused >= GIVE_UP) return still(debug = false) { record(false) }
    val run = ProbeRun()
    val still = probing(run) { record(false) }
    if (run.discovered.isEmpty() || !ready()) return still
    val inputs = LinkedHashMap(run.discovered)
    try {
      val form = follow(still, inputs, record)
      references = inputs.keys.filterIsInstance<ReadHandle<*>>().map { it to it.ref }
      refused = 0
      return JsonArray(still + RecordedDrawForm.command(form))
    } catch (e: Unfollowable) {
      // Only a trial run read the size, which is not known yet: the recording at the real size tells.
      if (!ready()) return still
      refused++
      val reads = inputs.keys.joinToString(" and ") { named(it) }
      AnimationMismatches.report("`$place` reads $reads, but cannot follow it: ${e.message}. It jumps to the target, where Compose moves. $INSTEAD")
      return still(debug = false) { record(false) }
    }
  }

  /** The form for [inputs] (the values read, with where each stands); a value that only a trial run reads is added to them. */
  private fun follow(still: JsonArray, inputs: LinkedHashMap<Any, Any?>, record: (Boolean) -> JsonArray): JsonElement {
    while (true) {
      try {
        if (inputs.size > RecordedDrawForm.MAX_INPUTS) throw Unfollowable("it reads ${inputs.size} moving values (at most ${RecordedDrawForm.MAX_INPUTS})")
        val stands = inputs.map { (read, value) -> Stand(read, value, ranges.getOrPut(read) { SeenRange() }) }
        val wire = stands.map { it.input() }
        val parts = parts(still, stands, record)
        return RecordedDrawForm.json(wire, parts)
      } catch (e: AlsoReads) {
        for ((read, value) in e.reads) inputs[read] = value
      }
    }
  }

  private fun parts(still: JsonArray, stands: List<Stand>, record: (Boolean) -> JsonArray): List<JsonElement>? {
    val colors = BooleanArray(stands.size) { stands[it].isColor }
    kept?.takeIf { it.covers(stands) }?.let { k ->
      if (sampler(k.axes, still, stands, record).wrongAt(k.parts, colors, 2) == null) return trimmed(k.parts, still)
    }
    val axes = stands.flatMapIndexed { n, s -> s.axes(n, beyond = true) }
    // Every value has had one target only: nothing can move before the next one, which records again.
    if (axes.isEmpty()) return null
    if (solved++ > 0) PerFrameBudget.count(this, place)
    val (used, parts) = try {
      axes to sampler(axes, still, stands, record).parts(colors)
    } catch (e: Unfollowable) {
      if (!e.throws) throw e
      // It may throw only where a spring overshoots, which the host then draws as a straight continuation.
      val inside = stands.flatMapIndexed { n, s -> s.axes(n, beyond = false) }
      inside to sampler(inside, still, stands, record).parts(colors)
    }
    kept = Kept(stands.map { it.read }, used, parts)
    return trimmed(parts, still)
  }

  private fun sampler(axes: List<Axis>, still: JsonArray, stands: List<Stand>, record: (Boolean) -> JsonArray): DrawingSampler {
    val rest = DoubleArray(axes.size) { stands[axes[it].input].numbers[max(axes[it].channel, 0)] }
    return DrawingSampler(axes, rest, still) { point -> trial(axes, point, stands, record) }
  }

  /** The drawing with each value where [point] puts it. */
  private fun trial(axes: List<Axis>, point: DoubleArray, stands: List<Stand>, record: (Boolean) -> JsonArray): JsonArray {
    val numbers = stands.map { it.numbers.copyOf() }
    axes.forEachIndexed { n, a -> numbers[a.input][max(a.channel, 0)] = point[n] }
    val run = ProbeRun()
    run.values = stands.indices.associate { stands[it].read to stands[it].valueAt(numbers[it]) }
    var wrote = false
    var failure: Throwable? = null
    val commands = try {
      Snapshot.observe(writeObserver = { wrote = true }) { probing(run) { record(true) } }
    } catch (e: Throwable) { // On Kotlin/JS the engine's own errors (a RangeError) are no `Exception`.
      failure = e
      null
    }
    if (run.discovered.isNotEmpty()) throw AlsoReads(run.discovered)
    if (wrote) throw Unfollowable("it writes guest state, and is run several times to see how it moves")
    return commands ?: throw Unfollowable("it throws on the way (${failure?.message ?: failure})", throws = true)
  }

  /** The form's parts as they are sent: the one that is drawn at rest without its commands, which are the still drawing's. Null: none moves. */
  private fun trimmed(found: DrawingParts, still: JsonArray): List<JsonElement>? {
    val parts = found.json.map { it as JsonObject }
    if (parts.size == 1 && "out" !in parts[0]) return null
    return parts.map { part ->
      val moved = (part["out"] as? JsonArray).orEmpty().mapTo(HashSet()) { (it as JsonObject)["at"].toString() }
      val differences = ArrayList<Leaf>()
      val same = walk(part.getValue("do"), still, ArrayList(), null, null, differences) && differences.all { it.pathJson().toString() in moved }
      if (same) JsonObject(part - "do") else part
    }
  }
}

/** Recordings in a row that could not follow, after which it is not tried again. */
private const val GIVE_UP = 3

/** A trial run read values the runs before it did not. */
private class AlsoReads(val reads: Map<Any, Any?>) : Exception()

/** The last fit: for which values, over which ranges. */
private class Kept(val reads: List<Any>, val axes: List<Axis>, val parts: DrawingParts) {
  /** Whether every value of [stands] that moves does so inside the range the fit was made for. */
  fun covers(stands: List<Stand>): Boolean {
    if (stands.map { it.read } != reads) return false
    return stands.withIndex().all { (n, s) -> s.axes(n, beyond = false).all { a -> axes.any { it.slot == a.slot && it.channel == a.channel && it.low <= a.low && it.high >= a.high } } }
  }
}

/** The targets one value has had: it moves between them. A number is the first; a colour has four, each 0 to 1. */
private class SeenRange {
  val low = DoubleArray(RecordedDrawForm.SLOTS) { Double.POSITIVE_INFINITY }
  val high = DoubleArray(RecordedDrawForm.SLOTS) { Double.NEGATIVE_INFINITY }
  var ref: AnimatedRef? = null

  fun add(numbers: DoubleArray) {
    for (i in numbers.indices) {
      low[i] = min(low[i], numbers[i])
      high[i] = max(high[i], numbers[i])
    }
  }
}

/** One moving value the drawing reads, and where it stands ([value], its target): what is sent for it and where it can go. */
private class Stand(val read: Any, private val value: Any?, private val range: SeenRange) {
  val isColor: Boolean = read is ReadHandle<*> && read.type == COLOR_READ

  /** [value] as numbers: a colour's channels, or one. */
  val numbers: DoubleArray = if (isColor) channels(argbOf(value as Color)) else doubleArrayOf(finite(if (read is RemoteRead) value as Float else targetOf(value)))

  init {
    range.add(numbers)
    if (read is ReadHandle<*> && read.ref != range.ref) {
      range.ref = read.ref
      read.ref.infiniteTo?.let(::passes)
      read.ref.decoded()?.let(::passThrough)
    }
  }

  private fun finite(x: Float): Double = if (x.isFinite()) fr(x).toDouble() else throw Unfollowable("${named(read)} is $x")

  private fun argbOf(c: Color): Int {
    if (c == Color.Unspecified) throw Unfollowable("${named(read)} is Color.Unspecified")
    if (!c.isReference) return c.argb
    val theme = c.themeArgbOrNull() ?: throw Unfollowable("${named(read)} is `${c.referenceName}`, whose value only the host knows; animate a literal or a colorScheme colour")
    return if (c.alpha == 1f) theme else (theme and 0xFFFFFF) or ((c.alpha * 255).roundToInt() shl 24)
  }

  private fun channels(argb: Int) = DoubleArray(RecordedDrawForm.SLOTS) { ((argb ushr (24 - 8 * it)) and 0xFF) / 255.0 }

  /** An end or a keyframe on the wire: a number, or a colour's bits as text. */
  private fun passes(json: JsonElement) {
    val p = json as? JsonPrimitive ?: return
    if (isColor) p.content.toULongOrNull()?.let { range.add(channels(argbOf(Color(it)))) } else p.doubleOrNull?.let { range.add(doubleArrayOf(finite(it.toFloat()))) }
  }

  private fun passThrough(spec: DecodedSpec) {
    when (spec) {
      is DecodedSpec.Keyframes -> spec.entries.forEach { passes(it.value) }
      is DecodedSpec.Repeatable -> passThrough(spec.animation)
      is DecodedSpec.Infinite -> passThrough(spec.animation)
      else -> Unit
    }
  }

  fun input(): RecordedDrawInput = when {
    read is RemoteRead -> RecordedDrawInput(null, PerFrameForm.INPUT_FLOAT, 0f, 0, PerFrameRemoteInput(read.obj.id, read.obj.type, read.member))
    isColor -> RecordedDrawInput((read as ReadHandle<*>).ref, RecordedDrawForm.INPUT_COLOR, 0f, argbOf(value as Color), null)
    else -> RecordedDrawInput((read as ReadHandle<*>).ref, if (read.type == DP_READ) PerFrameForm.INPUT_DP else PerFrameForm.INPUT_FLOAT, numbers[0].toFloat(), 0, null)
  }

  /** What it moves over, as input [n]: none when it has stood still. [beyond]: with what a spring or an easing adds outside the targets. */
  fun axes(n: Int, beyond: Boolean): List<Axis> {
    if (read is RemoteRead) {
      val f = read.field
      return listOf(Axis(n, -1, fr(min(f.usualStart.toDouble(), range.low[0])).toDouble(), fr(max(f.usualEnd.toDouble(), range.high[0])).toDouble()))
    }
    if (isColor) {
      // The host mixes colours in another colour space, so on the way a channel may leave the span of its two ends.
      val mixes = (1..3).any { range.low[it] < range.high[it] }
      return (0..3).mapNotNull { c ->
        if (c > 0 && mixes) {
          Axis(n, c, 0.0, 1.0)
        } else if (range.low[c] < range.high[c]) {
          Axis(n, c, range.low[c], range.high[c])
        } else {
          null
        }
      }
    }
    if (range.low[0] == range.high[0]) return emptyList()
    val more = if (beyond) (range.high[0] - range.low[0]) * overshoot((read as ReadHandle<*>).ref) else 0.0
    return listOf(Axis(n, -1, fr(range.low[0] - more).toDouble(), fr(range.high[0] + more).toDouble()))
  }

  /** The value the drawing reads in a trial run. At rest it is the very one it reads outside one. */
  fun valueAt(at: DoubleArray): Any? = when {
    at.contentEquals(numbers) -> value
    isColor -> Color(at.fold(0) { argb, c -> (argb shl 8) or (c * 255).roundToInt() })
    read is RemoteRead -> at[0].toFloat()
    else -> (read as ReadHandle<*>).probeValue(at[0].toFloat())
  }
}

private fun AnimatedRef.decoded(): DecodedSpec? = spec?.takeUnless { it.isExplicitNull() }?.let {
  try {
    it.decode()
  } catch (e: IllegalArgumentException) {
    null
  }
}

/** How far past its targets an animation goes, as a share of the way. */
private fun overshoot(ref: AnimatedRef): Double {
  // A value of a transition that is interrupted goes on as a spring.
  val interrupted = if (ref.transition != 0) CARRIED else 0.0
  return max(interrupted, ref.decoded()?.let(::overshoot) ?: CARRIED)
}

private fun overshoot(spec: DecodedSpec): Double = when (spec) {
  is DecodedSpec.Spring -> spec.dampingRatio.toDouble().let { if (it >= 1) CARRIED else CARRIED + exp(-PI * it / sqrt(1 - it * it)) }
  is DecodedSpec.Tween -> overshoot(spec.easing)
  is DecodedSpec.Keyframes -> spec.entries.maxOfOrNull { overshoot(it.easing) } ?: 0.0
  is DecodedSpec.Repeatable -> overshoot(spec.animation)
  is DecodedSpec.Infinite -> overshoot(spec.animation)
  is DecodedSpec.Snap -> 0.0
}

/** A cubic easing whose handles leave 0..1 may too. */
private fun overshoot(easing: List<Float>?): Double =
  if (easing != null && easing.size == 4 && (easing[1] !in 0f..1f || easing[3] !in 0f..1f)) 0.5 else 0.0

/** What a spring adds that starts with the speed of the animation it replaces. */
private const val CARRIED = 0.05

private const val JUMPS =
  "On this host a drawing does not follow an animation: it jumps to the target, where Compose moves."

private const val INSTEAD =
  "Move or fade the whole drawing with `Modifier.graphicsLayer { … }`, which does follow it, or draw from an `Animatable` run in a " +
    "LaunchedEffect (one new recording crosses for each frame)."

/** Runs [block] with [run] answering the reads of values the host moves. */
internal inline fun <R> probing(run: ProbeRun, block: () -> R): R {
  val previous = PerFrameProbes.current
  PerFrameProbes.current = run
  try {
    return block()
  } finally {
    PerFrameProbes.current = previous
  }
}

/** A value the host moves, as a message names it: by the call that made it and its label. */
internal fun named(read: Any): String {
  if (read !is ReadHandle<*>) return "the host's per-frame field `${(read as RemoteRead).field.name}`"
  val type = read.kind.removePrefix("animate").removeSuffix("AsState")
  val call = when {
    read.ref.infiniteTo != null -> "rememberInfiniteTransition().animate$type"
    read.ref.transition != 0 -> "updateTransition().animate$type"
    else -> read.kind
  }
  return read.ref.label?.let { "the animated value '$it' ($call)" } ?: "an animated value ($call; give it a `label` to tell it apart)"
}
