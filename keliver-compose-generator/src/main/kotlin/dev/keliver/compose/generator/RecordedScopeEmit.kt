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
package dev.keliver.compose.generator

import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmProperty
import kotlin.metadata.KmType
import kotlin.metadata.KmValueParameter
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.jvm.signature
import kotlin.metadata.visibility

/** What a recorded scope is: a scope a guest block draws on, or a builder a guest passes as a value (`Path`). */
enum class ScopeKind { SCOPE, BUILDER }

/**
 * One recorded interface (MS4-22, G3; `values.json`'s `scopes`). [type] is Compose's interface.
 * [hostValues] are read-only properties the host supplies after layout (`size`); every other property
 * the guest cannot read is an error stub. [errors] gives a hint for a member or extension that does not
 * cross, by simple name, or a stub for something outside the scanned packages, by `pkg.name`.
 * A [ScopeKind.BUILDER] has a guest [factory] (`Path()`), and crosses as its recorded commands.
 */
class ScopeConfig(
  val type: String,
  val kind: ScopeKind = ScopeKind.SCOPE,
  val hostValues: Set<String> = emptySet(),
  val errors: Map<String, String> = emptyMap(),
  val factory: String? = null,
  /** Packages besides the type's own whose extension functions on the type are recorded (`translate`, `rotate`). */
  val extensionPackages: List<String> = emptyList(),
  /**
   * Types the host supplies when it replays (`TextMeasurer`), by Compose type → the replay's context
   * parameter name. A parameter of such a type is not the guest's: `drawText(textMeasurer, text, …)` is
   * `drawText(text, …)` in the guest, and the replay's caller gives the host's measurer.
   */
  val hostSupplied: Map<String, String> = emptyMap(),
  /** Members and extensions that cross by their types but are not recorded: an error stub (`drawImage`: no host image registry yet). */
  val stubs: Set<String> = emptySet(),
  /**
   * Functions that change the drawing size the guest reads (`inset`): `name(param,…)` (the parameter names
   * in order, a nested block as its name) → a Kotlin expression for the new size, over `cur` (the size
   * now) and the parameters (a defaulted one is nullable). For a function with blocks the new size holds
   * while its blocks run; for one without (`DrawTransform.inset`) it holds until the enclosing block
   * command, such as `withTransform`, ends.
   */
  val sizeChange: Map<String, String> = emptyMap(),
  /** A builder's functions that start its command list again (`reset`, `rewind`): what came before cannot matter to the host. */
  val restarts: Set<String> = emptySet(),
  /** Recorded setters (by property name) whose last value survives a restart (`fillType`, which a reset keeps). */
  val keepOnRestart: Set<String> = emptySet(),
  /**
   * MS4-45: the scope's extension properties and functions (`contentDescription`, `heading()`) are written in the
   * widget API's package (`dev.keliver.compose.ui.semantics`, where the same-source rewrite of
   * `import androidx.compose.ui.semantics.contentDescription` looks), not under the calls root, and the scope's
   * interface gets a typealias there. The interface and its recorder stay in the calls root.
   */
  val apiPackage: Boolean = false,
  /**
   * Extension properties and functions left out of the generated guest API altogether, no stub, by name: desktop-only
   * names (`awtRole`), and the semantics actions (MS4-45 slice 2: `onClick`, `pageUp`, `customActions`, …), whose guest
   * declarations are written by hand because their lambdas stay in the guest (docs/COMPOSE_GENERATOR_DESIGN.md §34).
   */
  val excluded: Set<String> = emptySet(),
  /**
   * Constants the scope's interface carries in a companion, by name → `Type = expression` (Compose's `DrawScope.DefaultFilterQuality`,
   * which the coil group's copied defaults name): the generated interface IS the screen's `DrawScope` (a typealias with
   * [apiPackage]), so Compose's companion constants must be on it.
   */
  val companionConstants: Map<String, String> = emptyMap(),
)

/**
 * A Compose type that a recorded scope's members take as the hand-written class a screen gets (keliver-compose-values), not as the
 * call record: `drawCircle(Color.Red, style = Stroke(4f))` compiles with Compose's imports. [wire] is the function in
 * `dev.keliver.calls.runtime` (`ScopeValueWire.kt`) that turns the class into the record's JSON, so the wire and the lock do not
 * change; a value no call can carry is refused there with an IllegalArgumentException. [omitWhen] is a value of [guest] that is
 * Compose's default and has no call (`Fill`): a defaulted parameter equal to it is left out, as when it is not passed.
 */
class ScopeValueType(val guest: String, val wire: String, val omitWhen: String? = null)

val SCOPE_VALUE_TYPES: Map<String, ScopeValueType> = mapOf(
  "androidx.compose.ui.graphics.Brush" to ScopeValueType("dev.keliver.compose.ui.graphics.Brush", "brushWire"),
  "androidx.compose.ui.graphics.ColorFilter" to ScopeValueType("dev.keliver.compose.ui.graphics.ColorFilter", "colorFilterWire"),
  "androidx.compose.ui.graphics.BlendMode" to ScopeValueType("dev.keliver.compose.ui.graphics.BlendMode", "blendModeWire"),
  "androidx.compose.ui.graphics.Shape" to ScopeValueType("dev.keliver.compose.ui.graphics.Shape", "shapeWire"),
  // A screen's `CornerRadius(8f)` is Compose's own (ui-geometry stays Compose's in the guest, as `Offset` and `Size` do).
  "androidx.compose.ui.geometry.CornerRadius" to ScopeValueType("androidx.compose.ui.geometry.CornerRadius", "cornerRadiusWire"),
  "androidx.compose.ui.geometry.RoundRect" to ScopeValueType("androidx.compose.ui.geometry.RoundRect", "roundRectWire"),
  // One class in keliver-compose-values (design §45.6): corner and chain cross as calls 419 and 418; a dash has no call yet and is refused.
  "androidx.compose.ui.graphics.PathEffect" to ScopeValueType("dev.keliver.compose.ui.graphics.PathEffect", "pathEffectWire"),
  // One class for a recorded Path and for an own icon's paths (design §54).
  "androidx.compose.ui.graphics.PathFillType" to ScopeValueType("dev.keliver.compose.ui.graphics.PathFillType", "pathFillTypeWire"),
  "androidx.compose.ui.graphics.StrokeCap" to ScopeValueType("dev.keliver.compose.ui.graphics.StrokeCap", "strokeCapWire"),
  "androidx.compose.ui.graphics.StrokeJoin" to ScopeValueType("dev.keliver.compose.ui.graphics.StrokeJoin", "strokeJoinWire"),
  "androidx.compose.ui.graphics.drawscope.DrawStyle" to
    ScopeValueType("dev.keliver.compose.ui.graphics.drawscope.DrawStyle", "drawStyleWire", omitWhen = "dev.keliver.compose.ui.graphics.drawscope.Fill"),
  "androidx.compose.ui.text.TextStyle" to ScopeValueType("dev.keliver.compose.ui.text.TextStyle", "textStyleWire"),
  "androidx.compose.ui.text.style.TextOverflow" to ScopeValueType("dev.keliver.compose.ui.text.style.TextOverflow", "textOverflowWire"),
)

class ScopeOutput(
  val guest: Map<String, String>,
  val host: Map<String, String>,
  val lock: ValuesLock,
  /** What does not cross, by reason, as in [ValuesReport.rejected]. */
  val rejected: Map<String, List<String>>,
  val recorded: Int,
  val stubs: Int,
  /** U67 for the values lock: a late wire field of an existing scope member with no Compose default ([lateRequiredFields]). */
  val lateFieldProblems: List<String> = emptyList(),
)

/**
 * G3, recorded interfaces (docs/COMPOSE_GENERIC_MECHANISMS.md §1.3, MS4-22): for each configured scope
 * the guest gets Compose's interface as a mirror whose calls are recorded, and the host gets a replay
 * that makes the same calls on its real scope. It is its own emitter and runs in the values run
 * ([runValues]), after the call records: it reads which types have mirrors and appends its members
 * to the same shared `values` lock (`scopes`), so there is one serial point for tags.
 *
 * What crosses, per scope:
 * - a Unit member or an extension on the scope whose required parameters all cross: a recorded
 *   command `{"c":tag,"a":{args},"b":{block:[commands]}}`; a defaulted parameter is nullable in the
 *   guest and left out of `a` when not passed, and the host evaluates Compose's own default
 *   (the rule every generic emitter has). A parameter of type `Scope.() -> Unit` is a nested block:
 *   the guest records the block against a new recording scope, and the command carries its commands
 *   in `b`;
 * - a public `var` of a type that crosses is a recorded setter (`GraphicsLayerScope.scaleX = …`);
 *   reading it in the guest is an error (a setter has no value to read back);
 * - a [ScopeConfig.hostValues] property (`size`) is the host's value, as of its last layout; the shared
 *   recorder ([dev.keliver.calls.runtime.CommandStack]) carries it, narrowed by [ScopeConfig.sizeChange]
 *   functions (`inset`) while their blocks run;
 * - every view of one recording (the outer scope, a nested block's receiver, `this@Canvas`) shares that
 *   recorder: a nested block pushes a command list, so a call through an outer scope lands in the block;
 * - everything else (a returned value, an unsupported type, a host-only property such as `center`
 *   or `drawContext`) is an error stub with a message.
 */
class RecordedScopeEmitter(
  private val index: GenericIndex,
  private val src: SourceReader,
  private val cfg: ValuesConfig,
  private val oldLock: ValuesLock,
  private val calls: ValuesOutput,
) {
  private val scopes = cfg.scopes
  private val scopeTypes = scopes.map { it.type }.toSet()
  private val builders = scopes.filter { it.kind == ScopeKind.BUILDER }.map { it.type }.toSet()
  private val rejected = linkedMapOf<String, MutableList<String>>()
  private var recordedCount = 0
  private var stubCount = 0
  private fun reject(reason: String, what: String) {
    rejected.getOrPut(reason) { mutableListOf() } += what
  }

  // ---------------------------------------------------------------- types (the same codecs as the call records)

  private class Hand(val guest: String, val enc: (String) -> String, val dec: (String) -> String)

  /** Hand types whose host decoder answers null for a wire value it does not know (an extension setter then sets nothing). */
  private val nullableDecoders = setOf("androidx.compose.ui.semantics.Role")

  private val hand = mapOf(
    // A theme colour is resolved from the snapshot in the guest (`colorWire`): the host's draw-phase decoder takes a literal colour only.
    "androidx.compose.ui.graphics.Color" to Hand("dev.keliver.compose.ui.graphics.Color", { "dev.keliver.calls.runtime.colorWire($it)" }, { "decodeColor($it)" }),
    "androidx.compose.ui.unit.Dp" to Hand("dev.keliver.compose.ui.unit.Dp", { "dev.keliver.compose.ui.unit.DpCodec.toJson($it)" }, { "decodeDp($it)" }),
    "androidx.compose.ui.unit.TextUnit" to Hand("dev.keliver.compose.ui.unit.TextUnit", { "dev.keliver.compose.ui.unit.TextUnitCodec.toJson($it)" }, { "decodeTextUnit($it)" }),
    // MS4-45: `role = Role.Button` is the widget API's hand-mirrored Role (the one `clickable(role)` takes), its wire an int.
    "androidx.compose.ui.semantics.Role" to Hand("dev.keliver.compose.ui.semantics.Role", { "dev.keliver.compose.ui.semantics.RoleCodec.toJson($it)" }, { "decodeRole($it)" }),
  ) + GEOMETRY.associateWith { fq ->
    // MS4-13 (C1-lite): Compose's own geometry types in the guest, with the call records' wire codecs.
    val simple = fq.substringAfterLast('.')
    val wire = simple.replaceFirstChar { it.lowercase() } + "Wire"
    Hand(fq, { "dev.keliver.calls.compose.ui.geometry.$wire($it)" }, { "decode$simple($it)" })
  }
  private val primitives = mapOf("kotlin.Float" to "float", "kotlin.Double" to "double", "kotlin.Int" to "int", "kotlin.Long" to "long", "kotlin.Boolean" to "boolean", "kotlin.String" to "content")

  private fun fqOf(t: KmType): String? = (t.classifier as? KmClassifier.Class)?.name?.replace('/', '.')
  private val KmValueParameter.valueType: KmType get() = varargElementType ?: type
  private val KmProperty.isVar: Boolean get() = setter != null
  private fun simpleOf(fq: String) = fq.removePrefix(packageOf(fq) + ".")
  private fun guestPkg(pkg: String) = cfg.guestRoot + "." + pkg.removePrefix("androidx.")
  private fun guestFq(fq: String) = guestPkg(packageOf(fq)) + "." + simpleOf(fq)

  private fun supported(t: KmType): Boolean {
    val fq = fqOf(t) ?: return false
    if (t.arguments.any { it.type == null }) return false
    return when (fq) {
      "kotlin.collections.List" -> t.arguments.singleOrNull()?.type?.let(::supported) == true
      else -> fq in primitives || fq in hand || fq in calls.mirrored || fq in builders
    }
  }

  private fun guestType(t: KmType, forceNullable: Boolean = false): String {
    val fq = fqOf(t)!!
    val base = when {
      fq == "kotlin.collections.List" -> "kotlin.collections.List<${guestType(t.arguments.single().type!!)}>"
      fq in primitives -> fq
      fq in hand -> hand.getValue(fq).guest
      fq in ADOPTED_GUEST_TYPES -> ADOPTED_GUEST_TYPES.getValue(fq)
      fq in SCOPE_VALUE_TYPES -> SCOPE_VALUE_TYPES.getValue(fq).guest
      else -> guestFq(fq).also { if (fq !in builders && fq !in calls.report.screenTypes) marked += fq }
    }
    return if (t.isNullable || forceNullable) "$base?" else base
  }

  /** The types the scopes' members take or return that have Keliver's marker: a screen that calls one would need an opt-in. */
  private val marked = sortedSetOf<String>()

  private fun hostType(t: KmType): String {
    val fq = fqOf(t)!!
    val args = if (t.arguments.isEmpty()) "" else t.arguments.joinToString(",", "<", ">") { a -> a.type?.let(::hostType) ?: "*" }
    return fq + args
  }

  private fun enc(t: KmType, v: String): String {
    val fq = fqOf(t)!!
    return when {
      fq == "kotlin.collections.List" -> "kotlinx.serialization.json.JsonArray($v.map { ${enc(t.arguments.single().type!!, "it")} })"
      fq == "kotlin.Float" -> "dev.keliver.calls.runtime.floatWire($v)"
      fq == "kotlin.Double" -> "dev.keliver.calls.runtime.doubleWire($v)"
      fq in primitives -> "kotlinx.serialization.json.JsonPrimitive($v)"
      fq in hand -> hand.getValue(fq).enc(v)
      fq in builders -> "$v.recorded"
      fq in ADOPTED_GUEST_TYPES -> "${guestPkg(packageOf(fq))}.${simpleOf(fq).replaceFirstChar { it.lowercase() }}Wire($v)"
      fq in SCOPE_VALUE_TYPES -> "dev.keliver.calls.runtime.${SCOPE_VALUE_TYPES.getValue(fq).wire}($v)"
      else -> "$v.call.toJson()"
    }
  }

  private fun dec(t: KmType, j: String): String {
    val fq = fqOf(t)!!
    val v = when {
      fq == "kotlin.collections.List" -> "$j.jsonArray.map { ${dec(t.arguments.single().type!!, "it")} }"
      fq == "kotlin.Float" -> "decodeFloat($j)"
      fq == "kotlin.Double" -> "decodeDouble($j)"
      fq in primitives -> "$j.jsonPrimitive.${primitives.getValue(fq)}"
      fq in hand -> hand.getValue(fq).dec(j)
      fq in builders -> "decode${simpleOf(fq)}($j)"
      else -> "(GeneratedReplay.replay($j) as ${hostType(t)})"
    }
    return if (t.isNullable) "(if ($j is kotlinx.serialization.json.JsonNull) null else $v)" else v
  }

  private fun typeText(t: KmType): String {
    val n = when (val c = t.classifier) {
      is KmClassifier.Class -> c.name
      is KmClassifier.TypeAlias -> c.name
      is KmClassifier.TypeParameter -> "T"
    }.substringAfterLast('/')
    val args = if (t.arguments.isEmpty()) "" else t.arguments.joinToString(",", "<", ">") { a -> a.type?.let(::typeText) ?: "*" }
    return n + args + (if (t.isNullable) "?" else "")
  }

  /** The scope a `Scope.() -> Unit` (or `(Scope) -> Unit`) parameter takes, or null. */
  private fun blockScope(t: KmType): String? {
    if (fqOf(t) != "kotlin.Function1" || t.arguments.size != 2) return null
    val recv = t.arguments[0].type?.let(::fqOf) ?: return null
    val ret = t.arguments[1].type?.let(::fqOf)
    return recv.takeIf { it in scopeTypes && ret == "kotlin.Unit" }
  }

  // ---------------------------------------------------------------- defaults on the host

  private fun resolveName(n: String, imports: Map<String, String>, pkg: String, ownerFq: String?): String = when {
    imports[n] != null -> imports.getValue(n)
    index.classes.containsKey("$pkg.$n") -> "$pkg.$n"
    index.packageProperties[pkg]?.any { it.name == n } == true -> "$pkg.$n"
    ownerFq != null && index.classes["$ownerFq.Companion"]?.properties?.any { it.name == n } == true -> "$ownerFq.$n"
    else -> n
  }

  private val hostImports = linkedSetOf<String>()

  private fun qualify(text: String, imports: Map<String, String>, pkg: String, ownerFq: String?): String {
    for (m in Regex("\\.([a-z][A-Za-z0-9_]*)\\b").findAll(text)) {
      val fq = imports[m.groupValues[1]] ?: continue
      if (fq.substringBeforeLast('.').let { p -> p.isNotEmpty() && p.none { it.isUpperCase() } }) hostImports += fq
    }
    return Regex("(?<![.\\w])([A-Z][A-Za-z0-9_]*)").replace(text) { m -> resolveName(m.value, imports, pkg, ownerFq) }
  }

  /**
   * Whether a copied default compiles at the host's call site, which is inside the real scope: a
   * name the scope has (`center`, `size`) does, because the call is made on it. It does not when it
   * names a sibling parameter (`size = this.size.offsetSize(topLeft)`) or a member Compose hides.
   */
  private fun hostEvaluable(text: String, siblings: Set<String>, ownerFq: String?): Boolean {
    if (Regex("(?<![.\\w])([a-z][A-Za-z0-9_]*)\\b").findAll(text).any { it.value in siblings }) return false
    for (m in Regex("(?<![.\\w])([A-Z][A-Za-z0-9_]*)").findAll(text)) {
      val k = index.classes[m.value] ?: continue
      if (k.visibility != Visibility.PUBLIC) return false
    }
    val owner = ownerFq?.let { index.classes[it] } ?: return true
    val hidden = owner.functions.filter { it.visibility != Visibility.PUBLIC }.map { it.name }.toSet() +
      owner.properties.filter { it.visibility != Visibility.PUBLIC }.map { it.name }
    return Regex("\\.([a-z][A-Za-z0-9_]*)").findAll(text).none { it.groupValues[1] in hidden }
  }

  // ---------------------------------------------------------------- one command

  /** A member, extension or setter that crosses: its guest declarations, its recording and its host call. */
  private class Command(val key: String, val iface: String, val impl: String, val ext: String, val host: String, val pkg: String = "")

  private class Plan(
    val carried: List<KmValueParameter>,
    val blocks: List<Pair<KmValueParameter, String>>,
    val omitted: List<KmValueParameter>,
    /** Parameters the host supplies from the replay's context (`TextMeasurer`), with the context variable's name. */
    val context: List<Pair<KmValueParameter, String>> = emptyList(),
  )

  /** Host-supplied types (`hostSupplied`): a parameter of one is not the guest's; the replay's caller provides it. */
  private val contextTypes: Map<String, String> = scopes.flatMap { it.hostSupplied.entries }.associate { it.key to it.value }

  /** The replay functions' extra parameters, and how a nested replay passes them on. */
  private val ctxSig = contextTypes.entries.joinToString("") { ", ${it.value}: ${it.key}? = null" }
  private val ctxPass = contextTypes.values.joinToString("") { ", $it" }

  private val newLevel = oldLock.level + 1
  private var nextTag = calls.lock.nextTag
  private var appended = false
  private val lockScopes = linkedMapOf<String, ValuesEntry>()

  /** The lock tag of each recorded setter, by (scope type, property): a restart keeps the last of those it names. */
  private val setterTags = mutableMapOf<Pair<String, String>, Int>()

  private val lateProblems = mutableListOf<String>()

  private fun lockEntry(key: String, wire: List<String>, required: Set<String> = emptySet(), defaults: Map<String, String> = emptyMap()): ValuesEntry {
    val existing = oldLock.scopes[key]
    val entry = if (existing == null) {
      appended = true
      ValuesEntry(nextTag++, newLevel, wire.associateWith { newLevel })
    } else {
      lateRequiredFields("scope member", key, existing, wire, required)?.let { lateProblems += it }
      if (wire.any { it !in existing.wire }) appended = true
      existing.copy(wire = wire.associateWith { existing.wire[it] ?: newLevel })
    }.recording(key, existing, defaults, cfg.defaultsRecord)
    lockScopes[key] = entry
    return entry
  }

  /** The hint appended to a stub's message: the config's, by simple name. */
  private fun hint(s: ScopeConfig, name: String) = s.errors[name]?.let { " $it" }.orEmpty()

  private fun deprecated(msg: String) = "@Deprecated(\"${msg.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")}\", level = DeprecationLevel.ERROR)"

  /** The recording of [tag] with these parameters, as statements (used in a member's body and in an extension's). */
  private fun recordBody(tag: Int, plan: Plan, indent: String, owner: ScopeConfig, name: String, params: List<KmValueParameter>): String = buildString {
    // A restart (a builder's reset) forgets what was recorded before, keeping the setters that survive it.
    if (owner.kind == ScopeKind.BUILDER && name in owner.restarts) {
      val keep = owner.keepOnRestart.mapNotNull { setterTags[owner.type to it] }
      appendLine("${indent}this.stack.restart(intArrayOf(${keep.joinToString()}))")
    }
    // Every nested block is recorded on the one shared recorder (H1): a new list is pushed, the block runs
    // against this scope (or, for another scope type, a view of the same recorder), and the list is popped
    // into the command's `b`. The size the guest reads is narrowed while the blocks run (H2).
    val sizeExpr = owner.sizeChange["$name(${params.joinToString(",") { it.name }})"]
    if (plan.blocks.isNotEmpty() || sizeExpr != null) appendLine("${indent}val cur = this.stack.size")
    if (sizeExpr != null) appendLine("${indent}this.stack.size = $sizeExpr")
    for ((p, scope) in plan.blocks) {
      // Qualified: an extension of an `apiPackage` scope is written outside the calls package that holds the recorder.
      val recv = if (scope == owner.type) "this" else "${guestPkg(packageOf(scope))}.${recordingClass(scopes.first { it.type == scope })}(this.stack)"
      appendLine("${indent}this.stack.beginBlock()")
      appendLine("$indent${p.name}($recv)")
      appendLine("${indent}val blk_${p.name} = this.stack.endBlock()")
    }
    if (plan.blocks.isNotEmpty()) appendLine("${indent}this.stack.size = cur")
    appendLine("${indent}recordConverted($tag, \"${simpleOf(owner.type)}.$name\", {kotlinx.serialization.json.buildJsonObject {")
    for (p in plan.carried) {
      val t = p.valueType
      if (p.declaresDefaultValue) {
        val omit = fqOf(t)?.let { SCOPE_VALUE_TYPES[it]?.omitWhen }?.let { " && ${p.name} != $it" }.orEmpty()
        appendLine("$indent  if (${p.name} != null$omit) put(\"${p.name}\", ${enc(t, p.name)})")
      } else if (t.isNullable) {
        appendLine("$indent  put(\"${p.name}\", ${p.name}?.let { ${enc(t, "it")} } ?: kotlinx.serialization.json.JsonNull)")
      } else {
        appendLine("$indent  put(\"${p.name}\", ${enc(t, p.name)})")
      }
    }
    if (plan.blocks.isEmpty()) {
      appendLine("$indent} }, null)")
    } else {
      appendLine("$indent} }, kotlinx.serialization.json.buildJsonObject {")
      for ((p, _) in plan.blocks) appendLine("$indent  put(\"${p.name}\", blk_${p.name})")
      appendLine("$indent})")
    }
  }

  /**
   * The guest package an extension of [s] in Compose package [p] is written in: the calls root, or (an [ScopeConfig.apiPackage] scope)
   * the widget API's package, where a screen's Compose imports (`androidx.compose.ui.text.drawText`) are rewritten to look.
   */
  private fun extPkg(s: ScopeConfig, p: String) = if (s.apiPackage) "dev.keliver.compose." + p.removePrefix("androidx.compose.") else guestPkg(p)

  private fun recordingClass(s: ScopeConfig) = "Recording${simpleOf(s.type)}"

  /**
   * Classifies a function's parameters: every parameter either crosses (carried), is a nested block, is
   * omitted (it has a default and its type does not cross), or the function cannot be recorded (a
   * required parameter's type does not cross: null).
   */
  private fun plan(params: List<KmValueParameter>, id: String): Plan? {
    val carried = mutableListOf<KmValueParameter>()
    val blocks = mutableListOf<Pair<KmValueParameter, String>>()
    val omitted = mutableListOf<KmValueParameter>()
    val context = mutableListOf<Pair<KmValueParameter, String>>()
    for (p in params) {
      val block = blockScope(p.type)
      when {
        fqOf(p.type) in contextTypes -> context += p to contextTypes.getValue(fqOf(p.type)!!)
        block != null && !p.declaresDefaultValue -> blocks += p to block
        p.varargElementType == null && supported(p.type) -> carried += p
        p.declaresDefaultValue -> omitted += p.also { reject("a defaulted parameter's type does not cross (left out of the guest's function)", "$id: ${it.name} (${typeText(it.type)})") }
        else -> return null
      }
    }
    return Plan(carried, blocks, omitted, context)
  }

  /** The guest's parameter list for [plan], in declaration order (carried and nested-block parameters). */
  private fun guestParams(params: List<KmValueParameter>, plan: Plan, withDefaults: Boolean): List<String> = params.mapNotNull { p ->
    val block = plan.blocks.firstOrNull { it.first == p }
    when {
      block != null -> "${p.name}: ${guestFq(block.second)}.() -> kotlin.Unit"
      p in plan.carried && p.declaresDefaultValue -> "${p.name}: ${guestType(p.valueType, forceNullable = true)}" + if (withDefaults) " = null" else ""
      p in plan.carried -> "${p.name}: ${guestType(p.valueType)}"
      else -> null
    }
  }

  /** Whether a defaulted, nullable parameter has a default other than `null`: that is not "not passed" (the call records' M3), so it is left out. */
  private fun nullableWithDefault(p: KmValueParameter, defaults: Map<String, String?>) =
    p.type.isNullable && p.declaresDefaultValue && (defaults[p.name] ?: "null").trim() != "null"

  /** The host's call of [target]: arguments from `a`, nested blocks from `b`, defaults as Compose has them. */
  private fun hostCall(target: String, id: String, params: List<KmValueParameter>, plan: Plan, defaults: Map<String, String?>, imports: Map<String, String>, pkg: String, ownerFq: String?, indent: String): String {
    val siblings = params.map { it.name }.toSet()
    val split = plan.carried.filter { p -> p.declaresDefaultValue && !hostEvaluable(defaults[p.name] ?: error("$id: no default text for ${p.name}"), siblings, ownerFq) }
    require(split.size <= 2) { "$id: more than two defaults need a presence split: ${split.map { it.name }}" }
    fun arg(p: KmValueParameter, present: Set<String>): String {
      val blockScope = plan.blocks.firstOrNull { it.first == p }?.second
      if (blockScope != null) return "${p.name} = { replay${simpleOf(blockScope)}(decoding { b!!.getValue(\"${p.name}\").jsonArray }$ctxPass) }"
      plan.context.firstOrNull { it.first == p }?.let { (_, v) -> return "${p.name} = $v ?: error(\"Keliver: this drawing needs the host's ${simpleOf(fqOf(p.type)!!)}: the replay was given none\")" }
      val decoded = dec(p.valueType, "it")

      // [decoding] is round the reads of the recorded text only: what the replayed call itself throws can depend on the frame.
      fun orDefault(default: String) = if (p.type.isNullable) "${p.name} = decoding { a[\"${p.name}\"].let { if (it == null) $default else $decoded } }" else "${p.name} = decoding { a[\"${p.name}\"]?.let { $decoded } } ?: $default"
      return when {
        !p.declaresDefaultValue || p.name in present -> "${p.name} = decoding { a.getValue(\"${p.name}\").let { $decoded } }"
        else -> orDefault("(${qualify(defaults.getValue(p.name)!!, imports, pkg, ownerFq)})")
      }
    }
    val callParams = params.filter { it in plan.carried || plan.blocks.any { b -> b.first == it } || plan.context.any { c -> c.first == it } }
    fun call(present: Set<String>, ind: String): String = "$target(\n" + callParams.filter { it !in split || it.name in present }.joinToString(",\n") { "$ind  ${arg(it, present)}" } + "\n$ind)"
    fun branch(rest: List<KmValueParameter>, present: Set<String>, ind: String): String {
      if (rest.isEmpty()) return call(present, ind)
      val p = rest.first()
      return "if (\"${p.name}\" in a) ${branch(rest.drop(1), present + p.name, ind)} else ${branch(rest.drop(1), present, ind)}"
    }
    return branch(split, emptySet(), indent)
  }

  private fun stubMessage(s: ScopeConfig, name: String, why: String) = "Keliver: `${simpleOf(s.type)}.$name` is not recorded: $why.${hint(s, name)}"

  /** Error stubs that did not become commands: members go in the interface, extensions beside it. */
  private class Stubs {
    val member = mutableListOf<String>()
    val ext = mutableListOf<Pair<String, String>>()
  }

  /** A function (member, or extension in [pkg]) of scope [s]: a command, or null with a stub appended to [stubs]. */
  private fun function(s: ScopeConfig, f: KmFunction, isExt: Boolean, pkg: String, stubs: Stubs, stubKeys: MutableSet<String>): Command? {
    val name = f.name
    val ownerFq = if (isExt) null else s.type
    val id = "${s.type}#$name(${f.valueParameters.joinToString(",") { it.name + ":" + typeText(it.valueType) }})"
    fun stub(why: String): Command? {
      // Every parameter is `Any?`, so two stubs with the same name and arity would clash on the JVM.
      val sig = "${if (isExt) "ext " else ""}$name/${f.valueParameters.size}"
      if (stubKeys.add(sig)) {
        val ps = f.valueParameters.joinToString { "${it.name}: kotlin.Any? = null" }
        val ret = if (fqOf(f.returnType) == "kotlin.Unit") "kotlin.Unit" else "kotlin.Nothing"
        val recv = if (isExt) "${guestFq(s.type)}." else ""
        if (isExt) {
          stubs.ext += pkg to "@dev.keliver.compose.KeliverErrorStub\n${deprecated(stubMessage(s, name, why))}\npublic fun $recv$name($ps): $ret = kotlin.error(\"not recorded\")"
        } else {
          stubs.member += "  @dev.keliver.compose.KeliverErrorStub\n  ${deprecated(stubMessage(s, name, why))}\n  public fun $name($ps): $ret = error(\"not recorded\")"
        }
        stubCount++
      }
      reject("does not cross, so an error stub: $why", id)
      return null
    }
    // MS4-45 slice 2: a name in `excluded` is written by hand (the semantics actions): no stub, no command, no lock entry.
    if (name in s.excluded) {
      reject("written by hand (the config's `excluded`), so neither a command nor a stub", id)
      return null
    }
    if (name in s.stubs) return stub("it stays a hand piece (see the config's `stubs`)")
    if (f.typeParameters.isNotEmpty()) return stub("it is generic")
    if (f.isSuspend) return stub("it suspends")
    if (f.signature?.descriptor?.contains("Landroidx/compose/runtime/Composer;") == true) return stub("it is composable")
    if (f.receiverParameterType != null && !isExt) return stub("it is an extension member")
    if (fqOf(f.returnType) != "kotlin.Unit") return stub("it returns a value, which the guest cannot read")
    val plan = plan(f.valueParameters, id) ?: return stub("a parameter's type does not cross (${f.valueParameters.filter { !supported(it.type) && blockScope(it.type) == null && !it.declaresDefaultValue }.joinToString { typeText(it.type) }})")
    val found = src.defaultsOf(pkg, if (isExt) null else simpleOf(s.type), name, f.valueParameters.map { it.name }, f.valueParameters.map { it.valueType.toRef() })
      ?: return stub("its default expressions were not found in the sources")
    val key = "${s.type}#$name" + f.valueParameters.joinToString(",", "(", ")") { it.name + ":" + typeText(it.valueType) }
    val imports = found.second
    val defaults = cfg.withOverrides(key, found.first)
    if (plan.carried.any { nullableWithDefault(it, defaults) }) return stub("a nullable parameter has a default other than null")
    val usedPlan = plan
    val sent = usedPlan.carried + usedPlan.blocks.map { it.first }
    val (defaulted, required) = sent.partition { it.declaresDefaultValue }
    val tag = lockEntry(
      key,
      sent.map { it.name },
      required.map { it.name }.toSet(),
      defaulted.associate { it.name to (defaults[it.name] ?: error("$key: no default text for ${it.name}")) },
    ).tag
    val gp = guestParams(f.valueParameters, usedPlan, true)
    val gpNoDefaults = guestParams(f.valueParameters, usedPlan, false)
    val split = usedPlan.carried.count { p -> p.declaresDefaultValue && !hostEvaluable(defaults[p.name] ?: "", f.valueParameters.map { it.name }.toSet(), ownerFq) }
    if (split > 2) return stub("more than two defaults need a presence split")
    recordedCount++
    val body = recordBody(tag, usedPlan, if (isExt) "  " else "    ", s, name, f.valueParameters)
    // A function whose Compose form takes a host-supplied parameter (`drawText(textMeasurer, text, …)`) is written WITHOUT it: Compose has no such
    // function, so it is Keliver's own and opt-in (design §45.6): `drawText("x")` needs `@OptIn(KeliverExperimentalApi::class)`.
    val own = if (usedPlan.context.isNotEmpty()) "@dev.keliver.compose.KeliverExperimentalApi\n" else ""
    val ownDoc = if (usedPlan.context.isNotEmpty()) " Compose has no overload without its TextMeasurer: this one is Keliver's own (opt-in), the host supplies the measurer." else ""
    val ifaceDecl = "  /** `$key`, recorded (lock tag $tag) and replayed on the host's real scope.$ownDoc */\n  ${own.replace("\n", "\n  ")}public fun $name(${gp.joinToString()})\n"
    val implDecl = "  ${own.replace("\n", "\n  ")}override fun $name(${gpNoDefaults.joinToString()}) {\n$body  }\n"
    val extDecl = "/** `$key`, recorded (lock tag $tag) and replayed on the host's real scope.$ownDoc */\n${own}public fun ${guestFq(s.type)}.$name(${gp.joinToString()}) {\n$body}\n"
    val target = if (isExt) name else name
    if (isExt) hostImports += "$pkg.$name"
    val hostBranch = "      $tag -> " + hostCall(target, id, f.valueParameters, usedPlan, defaults, imports, pkg, ownerFq ?: s.type, "      ") + " // $key"
    return if (isExt) Command(key, "", "", extDecl, hostBranch, pkg) else Command(key, ifaceDecl, implDecl, "", hostBranch, pkg)
  }

  /** A public `var` that crosses: a recorded setter; a read of it in the guest is an error. */
  private fun setter(s: ScopeConfig, p: KmProperty): Command {
    val key = "${s.type}#${p.name}="
    val tag = lockEntry(key, listOf(p.name)).tag
    setterTags[s.type to p.name] = tag
    recordedCount++
    val t = p.returnType
    val gt = guestType(t)
    val msg = "Keliver: `${simpleOf(s.type)}.${p.name}` cannot be read in the guest: it is a setter, recorded for the host to apply, and the guest's recording has no value to read back.${hint(s, p.name)}"
    val iface = "  ${deprecated(msg).replace("@Deprecated", "@get:Deprecated")}\n  public var ${p.name}: $gt\n"
    val encoded = if (t.isNullable) "value?.let { ${enc(t, "it")} } ?: kotlinx.serialization.json.JsonNull" else enc(t, "value")
    val impl = "  override var ${p.name}: $gt\n    get() = error(\"not readable\")\n    set(value) {\n      recordConverted($tag, \"${simpleOf(s.type)}.${p.name}\", {kotlinx.serialization.json.buildJsonObject { put(\"${p.name}\", $encoded) } }, null)\n    }\n"
    val host = "      $tag -> ${p.name} = decoding { ${dec(t, "a.getValue(\"${p.name}\")")} } // $key"
    return Command(key, iface, impl, "", host, "")
  }

  // ---------------------------------------------------------------- one scope

  private fun emitScope(s: ScopeConfig, guest: MutableMap<String, StringBuilder>, host: StringBuilder) {
    val fq = s.type
    val pkg = packageOf(fq)
    val name = simpleOf(fq)
    val km = index.classes[fq] ?: error("scopes: no class $fq")
    val supers = index.allSupertypes(fq).filter { it in scopeTypes }
    val upstream = supers.firstOrNull() // the configured scope this one extends (a chain of one level is enough for Compose's)
    val iface = StringBuilder()
    val impl = StringBuilder()
    val hostCases = StringBuilder()
    val stubs = Stubs()
    val stubKeys = mutableSetOf<String>()
    val exts = StringBuilder()
    val seenProps = mutableSetOf<String>()
    val jvm = index.jvmName(fq)

    // Properties: the host's values, recorded setters, and error stubs.
    val chain = if (upstream != null) listOf(fq) else listOf(fq) + index.allSupertypes(fq).filter { it.startsWith("androidx.") && it !in scopeTypes }
    for (owner in chain) {
      val ok = index.classes[owner] ?: continue
      for (p in ok.properties.filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType == null }) {
        if (!seenProps.add(p.name)) continue
        val own = owner == fq
        when {
          own && p.name in s.hostValues && supported(p.returnType) -> {
            iface.appendLine("  /** The host's `${p.name}`, as of its last layout (one round trip after a change). */")
            iface.appendLine("  public val ${p.name}: ${guestType(p.returnType)}")
            require(p.name == "size") { "$fq: the host value ${p.name} is not supported (only size, which the recorder's stack carries)" }
            impl.appendLine("  override val ${p.name}: ${guestType(p.returnType)} get() = stack.readSize()")
          }
          own && p.isVar && supported(p.returnType) -> setter(s, p).let {
            iface.append(it.iface)
            impl.append(it.impl)
            hostCases.appendLine(it.host)
          }
          p.name in supers.flatMap { sup -> index.classes[sup]?.properties?.map { it.name }.orEmpty() } -> {}
          else -> {
            val msg = "Keliver: `$name.${p.name}` is the host's, read at draw time; it does not reach the guest's recording.${hint(s, p.name)}"
            if (p.isVar) {
              iface.appendLine("  ${deprecated(msg)}")
              iface.appendLine("  public var ${p.name}: kotlin.Any?")
              iface.appendLine("    get() = error(\"not recorded\")")
              iface.appendLine("    set(value) = error(\"not recorded\")")
            } else {
              iface.appendLine("  ${deprecated(msg)}")
              iface.appendLine("  public val ${p.name}: kotlin.Nothing get() = error(\"not recorded\")")
            }
            stubCount++
            reject("a property the guest cannot read, so an error stub", "$fq#${p.name}")
          }
        }
      }
      // Members with a receiver (`Dp.toPx()`) need the host's density: a stub, for the types the guest has.
      for (f in ok.functions.filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType != null && owner != fq }) {
        val rt = f.receiverParameterType!!
        val rfq = fqOf(rt) ?: continue
        if (rfq !in hand && rfq !in primitives) continue
        if (!f.valueParameters.all { fqOf(it.type) in hand || fqOf(it.type) in primitives } || fqOf(f.returnType).let { it !in hand && it !in primitives }) continue
        val sig = f.name + "@" + rfq
        if (!stubKeys.add(sig)) continue
        val msg = "Keliver: `$name.${f.name}` needs the host's density at draw time and is not available in the guest: pass pixels, or compute from `size`.${hint(s, f.name)}"
        val ps = f.valueParameters.joinToString { "${it.name}: ${guestType(it.type)}" }
        iface.appendLine("  ${deprecated(msg)}")
        iface.appendLine("  public fun ${guestType(rt)}.${f.name}($ps): ${guestType(f.returnType)} = error(\"not recorded\")")
        stubCount++
      }
    }

    // MS4-45: public extension properties on the scope in its own package (`SemanticsPropertyReceiver.contentDescription`).
    // A `var` whose type crosses is a recorded setter, declared as an extension property in the guest's package; any other
    // is an error stub. They are Compose's own top-level declarations, so the host imports them for the replay.
    for (p in index.packageProperties[pkg].orEmpty().filter { it.receiverParameterType?.let(::fqOf) == fq }.sortedBy { it.name }) {
      if (p.name in s.excluded) continue
      if (!seenProps.add(p.name)) continue
      val recv = guestFq(fq)
      if (p.isVar && supported(p.returnType)) {
        val key = "$fq#${p.name}="
        val tag = lockEntry(key, listOf(p.name)).tag
        recordedCount++
        val t = p.returnType
        val gt = guestType(t)
        val msg = "Keliver: `$name.${p.name}` cannot be read in the guest: it is a setter, recorded for the host to apply, and the guest's recording has no value to read back.${hint(s, p.name)}"
        val encoded = if (t.isNullable) "value?.let { ${enc(t, "it")} } ?: kotlinx.serialization.json.JsonNull" else enc(t, "value")
        exts.appendLine("/** `$key`, recorded (lock tag $tag) and replayed on the host's real scope. */")
        exts.appendLine("public var $recv.${p.name}: $gt")
        exts.appendLine("  ${deprecated(msg)} get() = kotlin.error(\"not readable\")")
        exts.appendLine("  set(value) {")
        exts.appendLine("    recordConverted($tag, \"$name.${p.name}\", {kotlinx.serialization.json.buildJsonObject { put(\"${p.name}\", $encoded) } }, null)")
        exts.appendLine("  }")
        exts.appendLine()
        hostImports += "$pkg.${p.name}"
        // A hand decoder that answers null (a role int this host does not know) sets nothing: never a wrong value.
        val decoded = dec(t, "a.getValue(\"${p.name}\")")
        hostCases.appendLine(
          if (fqOf(t) in nullableDecoders) "      $tag -> decoding { $decoded }?.let { ${p.name} = it } // $key" else "      $tag -> ${p.name} = decoding { $decoded } // $key",
        )
      } else {
        val why = if (!p.isVar) "it is read-only" else "its type (${typeText(p.returnType)}) does not cross"
        val msg = "Keliver: `$name.${p.name}` is not recorded: $why.${hint(s, p.name)}"
        exts.appendLine(deprecated(msg))
        exts.appendLine("public var $recv.${p.name}: kotlin.Any?")
        exts.appendLine("  get() = kotlin.error(\"not recorded\")")
        exts.appendLine("  set(value) = kotlin.error(\"not recorded\")")
        exts.appendLine()
        stubCount++
        reject("an extension property that does not cross, so an error stub: $why", "$fq#${p.name}")
      }
    }

    // Functions: the scope's own members, then extensions on it.
    val ownFns = km.functions.filter { it.visibility == Visibility.PUBLIC && !index.isHidden(jvm, it) && it.name !in setOf("equals", "hashCode", "toString") }
    val commands = mutableListOf<Command>()
    for (f in ownFns) function(s, f, false, pkg, stubs, stubKeys)?.let { commands += it }
    val extPkgs = (listOf(pkg) + s.extensionPackages).distinct()
    for (p in extPkgs) {
      for (pf in index.packageFunctions[p].orEmpty()) {
        val f = pf.fn
        if (f.receiverParameterType?.let(::fqOf) != fq || index.isHidden(pf.facade, f)) continue
        function(s, f, true, p, stubs, stubKeys)?.let { commands += it }
      }
    }
    for (c in commands) {
      if (c.ext.isEmpty()) {
        iface.append(c.iface)
        impl.append(c.impl)
      } else {
        // An extension is a top-level function in the guest, in its Compose package.
        guest.getOrPut(extPkg(s, c.pkg)) { StringBuilder() }.also { if (c.pkg == pkg) exts.append(c.ext).appendLine() else it.append(c.ext).appendLine() }
      }
      hostCases.appendLine(c.host)
    }
    // Explicit stubs for what the scan cannot see (`drawText` lives in another package).
    for ((k, msg) in s.errors.filter { '.' in it.key }) {
      val epkg = packageOf(k)
      val en = k.substringAfterLast('.')
      val body = "@dev.keliver.compose.KeliverErrorStub\n${deprecated("Keliver: `$en` is not recorded: $msg")}\npublic fun ${guestFq(fq)}.$en(vararg args: kotlin.Any?): kotlin.Nothing = kotlin.error(\"not recorded\")\n"
      guest.getOrPut(extPkg(s, epkg)) { StringBuilder() }.appendLine(body)
      stubCount++
    }

    val g = guest.getOrPut(guestPkg(pkg)) { StringBuilder() }
    val superList = (if (upstream != null) listOf(guestFq(upstream)) else listOf("dev.keliver.calls.runtime.ScopeRecording")).joinToString()
    g.appendLine("/** Guest mirror of `$fq` (MS4-22, G3): its calls are recorded, and the host replays them on its real `$name`. */")
    g.appendLine("public interface $name : $superList {")
    g.append(iface)
    stubs.member.forEach { g.appendLine(it) }
    if (s.companionConstants.isNotEmpty()) {
      g.appendLine("  public companion object {")
      for ((cn, decl) in s.companionConstants.toSortedMap()) g.appendLine("    public val $cn: ${decl.substringBefore(" = ")} = ${decl.substringAfter(" = ")}")
      g.appendLine("  }")
    }
    g.appendLine("}")
    g.appendLine()
    g.appendLine("/** Records every call on the shared [stack]; the host replays them onto its real `$name`. Every view of one recording shares one stack. */")
    if (upstream != null) {
      g.appendLine("public class ${recordingClass(s)}(stack: dev.keliver.calls.runtime.CommandStack = dev.keliver.calls.runtime.CommandStack()) : $name, ${guestFq(upstream)} by ${recordingClass(scopes.first { it.type == upstream })}(stack) {")
    } else {
      g.appendLine("public class ${recordingClass(s)}(override val stack: dev.keliver.calls.runtime.CommandStack = dev.keliver.calls.runtime.CommandStack()) : $name {")
    }
    g.append(impl)
    g.appendLine("}")
    g.appendLine()
    if (s.kind == ScopeKind.BUILDER && s.factory != null) {
      g.appendLine("/** `${s.factory}()`: a new, empty $name the guest builds up; it crosses as its recorded commands. */")
      g.appendLine("public fun ${simpleOf(s.factory)}(): $name = ${recordingClass(s)}()")
      g.appendLine()
      // An `apiPackage` scope's factory is also written in the widget API's package (`Path()` with Compose's import);
      // the calls-package one stays (it is public API, and the call-record tests use it).
      if (s.apiPackage) {
        val api = guest.getOrPut("dev.keliver.compose." + pkg.removePrefix("androidx.compose.")) { StringBuilder() }
        api.appendLine("/** `${s.factory}()` as the widget API names it: a new, empty $name the guest builds up; it crosses as its recorded commands. */")
        api.appendLine("public fun ${simpleOf(s.factory)}(): $name = ${guestPkg(pkg)}.${recordingClass(s)}()")
        api.appendLine()
      }
    }
    // MS4-45 (apiPackage): the extensions and a typealias of the scope go where the same-source rewrite looks.
    val extTarget = if (s.apiPackage) guest.getOrPut("dev.keliver.compose." + pkg.removePrefix("androidx.compose.")) { StringBuilder() } else g
    if (s.apiPackage) {
      extTarget.appendLine("/** `$fq` as the widget API names it: the guest's recorded scope. */")
      extTarget.appendLine("public typealias $name = ${guestFq(fq)}")
      extTarget.appendLine()
    }
    extTarget.append(exts)
    // The standalone stubs (extension functions that do not cross).
    stubs.ext.forEach { (p, text) ->
      (if (p == pkg) extTarget else guest.getOrPut(extPkg(s, p)) { StringBuilder() }).also {
        it.appendLine(text)
        it.appendLine()
      }
    }

    // The host's replay.
    val hostFq = fq
    host.appendLine("/** Replays a guest's recorded `$name` commands on the real scope, in order (MS4-22, G3). */")
    host.appendLine("public fun $hostFq.replay$name(commands: kotlinx.serialization.json.JsonArray$ctxSig) {")
    // A command this host cannot decode is left out and reported once, never thrown in the draw pass (the rest is drawn).
    host.appendLine("  for (c in commands) ScopeReplayMismatches.guarded(\"$name\", c) { replay${name}Step(decoding { it.jsonObject }$ctxPass) }")
    host.appendLine("}")
    host.appendLine()
    // A scope that extends another (ContentDrawScope) has its own commands in `replay<Name>Own`, which
    // the scope it extends also tries when it meets a tag it does not know and `this` is the sub-scope:
    // a nested `DrawScope` block inside a `drawWithContent` replays on the same ContentDrawScope (H1).
    // A tag nothing knows is skipped and reported (M1): a newer guest's command must not crash the draw.
    val subs = scopes.filter { it.type != fq && fq in index.allSupertypes(it.type) }
    val own = if (upstream != null) "Own" else "Step"
    host.appendLine("internal fun $hostFq.replay$name$own(c: JsonObject$ctxSig)${if (upstream != null) ": Boolean" else ""} {")
    host.appendLine("  val a = decoding { c[\"a\"]?.jsonObject } ?: JsonObject(emptyMap())")
    host.appendLine("  val b = decoding { c[\"b\"]?.jsonObject }")
    host.appendLine("  when (val tag = decoding { c.getValue(\"c\").jsonPrimitive.int }) {")
    host.append(hostCases)
    if (upstream != null) {
      host.appendLine("    else -> return false")
    } else {
      val tries = subs.joinToString("") { "if (this is ${it.type} && replay${simpleOf(it.type)}Own(c$ctxPass)) Unit else " }
      host.appendLine("    else -> ${tries}ScopeReplayMismatches.unknownCommand(\"$name\", tag)")
    }
    host.appendLine("  }")
    if (upstream != null) host.appendLine("  return true")
    host.appendLine("}")
    host.appendLine()
    if (upstream != null) {
      host.appendLine("internal fun $hostFq.replay${name}Step(c: JsonObject$ctxSig) {")
      host.appendLine("  if (!replay${name}Own(c$ctxPass)) replay${simpleOf(upstream)}Step(c$ctxPass)")
      host.appendLine("}")
      host.appendLine()
    }
    if (s.kind == ScopeKind.BUILDER) {
      host.appendLine("internal fun decode$name(j: JsonElement): $hostFq = $hostFq().also { it.replay$name(j.jsonArray) }")
      host.appendLine()
    }
  }

  fun generate(): ScopeOutput {
    val guest = linkedMapOf<String, StringBuilder>()
    val host = StringBuilder()
    // A scope is emitted after the scope it extends, and Path-like builders first (others take them as parameters).
    val ordered = scopes.sortedBy { if (it.kind == ScopeKind.BUILDER) 0 else 1 + index.allSupertypes(it.type).count { s -> s in scopeTypes } }
    for (s in ordered) emitScope(s, guest, host)

    val guestFiles = guest.entries.associate { (pkg, body) ->
      (pkg.replace('.', '/') + "/$GENERATED_RECORDING") to (header(false) + "package $pkg\n\n" + body)
    }
    val hostFile = StringBuilder(header(true))
    hostFile.appendLine("package ${cfg.hostPackage}")
    hostFile.appendLine()
    val imports = ("JsonElement JsonObject boolean double float int jsonArray jsonObject jsonPrimitive long".split(' ').map { "kotlinx.serialization.json.$it" } + hostImports).toSortedSet()
    imports.forEach { hostFile.appendLine("import $it") }
    hostFile.appendLine()
    hostFile.append(host)
    val hostPath = cfg.hostPackage.replace('.', '/') + "/$GENERATED_SCOPE_REPLAY"

    require(marked.isEmpty()) { "screens name these types in a recorded scope's calls: list them in values.json's widgetAliases, or in its screenTypes with the reason: $marked" }
    val scopesLock = lockScopes.toSortedMap()
    val lock = calls.lock.copy(
      level = if (appended) maxOf(calls.lock.level, newLevel) else calls.lock.level,
      nextTag = nextTag,
      scopes = scopesLock,
    )
    return ScopeOutput(guestFiles, mapOf(hostPath to hostFile.toString()), lock, rejected, recordedCount, stubCount, lateProblems)
  }

  private fun header(host: Boolean) = """
    |// Code generated by keliver-compose-generator (MS4-22, G3: recorded scopes, shared values lock). DO NOT EDIT.
    |${if (host) "" else "@file:OptIn(dev.keliver.calls.runtime.InternalCallApi::class)\n"}@file:Suppress("ktlint", "RedundantVisibilityModifier", "UNUSED_PARAMETER", "DEPRECATION", "DEPRECATION_ERROR", "UNCHECKED_CAST", "OPT_IN_USAGE", "OPT_IN_USAGE_ERROR"${if (host) ", \"UNUSED_VARIABLE\", \"NAME_SHADOWING\"" else ", \"NAME_SHADOWING\""})
    |
  """.trimMargin()
}
