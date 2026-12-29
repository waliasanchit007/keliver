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

import java.io.File
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmType
import kotlin.metadata.KmValueParameter
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.isVar
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.visibility

/**
 * MS4-43 (G2): remote objects, docs/COMPOSE_GENERIC_MECHANISMS.md section 1.2. A host-owned state
 * class (`PagerState`) gets, from its metadata and sources alone:
 *
 * - **a guest proxy** (the guest module, `dev.keliver.compose.<package>`, `GeneratedRemote.kt`): the
 *   class itself, whose fields are read from the host's last report (a field is *observed* from its
 *   first read), whose commands are sent to the host (a `suspend` one returns when the host's call
 *   returned, with its result; a plain `Unit` one is not awaited), and the class's `remember*`
 *   factory, which creates the proxy;
 * - **a host dispatcher** (the host module, `GeneratedRemote.kt`): reads a field and runs a command
 *   on the real state by tag, the host's own `remember*` factory call (so the real state restores
 *   itself from the host's saved state: the `Saver` is Compose's, and the process-death restore is
 *   `rememberSaveable`'s), and one registry over every remote object of the group;
 * - **the wire shape in the group's lock** (`remotes`): the class's tag (`RemoteObjectWire.type`)
 *   and each member's tag and starting level, append-only as widgets are. A member that cannot cross
 *   has no tag.
 *
 * What does not cross is an error stub with a message saying why: members that return a value
 * synchronously, take a lambda, or have a type that does not cross (this PR: Kotlin primitives and
 * `String`; the call records of G1 widen it).
 *
 * The emitter does not touch the widget emitter (`Emit.kt`). The binding to a widget is the
 * runtime's: a widget property of type `RemoteObjectWire`, an event of type `RemoteReport`.
 */
class RemoteObjectEmitter(
  private val index: GenericIndex,
  private val src: SourceReader,
  private val config: Config,
  private val lock: LockBuilder,
  /** The guest's source roots, where the `handWrittenFactories` are. */
  private val guestRoots: List<File> = emptyList(),
) {
  /** The arguments the guest's hand-written [name] of [pkg] takes; null when it is not there (a run into an empty folder). */
  private fun handWrittenArguments(pkg: String, name: String): Set<String>? {
    val declaration = Regex("""^public fun $name\(""", RegexOption.MULTILINE)
    return guestRoots.asSequence().flatMap { root -> root.walk().filter { it.isFile && it.extension == "kt" && !it.name.startsWith("Generated") } }
      .map { it.readText() }.filter { "\npackage $pkg\n" in "\n$it" }
      .firstNotNullOfOrNull { text -> declaration.find(text)?.let { parameterList(text.substring(it.range.first)) } }
      ?.let { list -> splitParameters(list).map { it.substringBefore(':').trim() }.toSet() }
  }

  /** A class's members, as classified. */
  class Member(val key: String, val kind: Kind, val name: String, val detail: String) {
    /**
     * SETTER: a `var`'s setter, which crosses as a command that is not awaited (the field is [OBSERVED] by the same name).
     * FIELD_FUNCTION: a no-argument `Float` function the config lists as a per-frame field (`requireOffset()`, design §37.1):
     * a field in disguise, read from the host's last report like an [OBSERVED] field.
     * HAND: a member whose two ends the config writes ([Config.handWrittenMembers]).
     */
    enum class Kind { OBSERVED, AWAITED, UNAWAITED, SETTER, STUB, FIELD_FUNCTION, HAND }
  }

  /** `handWrittenMembers` by class, then by member key. */
  private val writtenMembers: Map<String, Map<String, HandWrittenMember>> =
    config.handWrittenMembers.groupBy { it.owner }.mapValues { (_, ms) -> ms.associateBy { it.key } }

  /** A hand-written member's text with the lock's tags in it. */
  private fun withTags(text: String, own: Member, members: List<Member>, tag: (Member) -> Int): String =
    Regex("""\{tag(?::([^}]*))?}""").replace(text) { m ->
      val key = m.groupValues[1].ifEmpty { own.key }
      tag(members.firstOrNull { it.key == key } ?: error("handWrittenMembers: `$text` names no member `$key`")).toString()
    }

  /** A per-frame member's domain and usual range (config `perFrameFields`, design §37.1). */
  class PerFrameRange(val lo: Float, val hi: Float, val usualLo: Float, val usualHi: Float) {
    /** As the lock records it: `<lo>..<hi>;<usual lo>..<usual hi>`. */
    override fun toString(): String = "$lo..$hi;$usualLo..$usualHi"
  }

  private class JsonField(val type: String, val decode: String, val encode: String)

  /** `jsonFields` by `<class fq>.<property>`. */
  private val jsonFields: Map<String, JsonField> = config.jsonFields.associate { spec ->
    val parts = spec.split('|').also { require(it.size == 4) { "jsonFields: `$spec` is not `<fq>.<property>|<type>|<decode>|<encode>`" } }
    parts[0] to JsonField(parts[1], parts[2], parts[3])
  }

  /** `perFrameFields` by class, then by member key (a field's name, or `name()`). */
  private val perFrame: Map<String, Map<String, PerFrameRange>> = config.perFrameFields.map { spec ->
    val (head, ranges) = spec.split('=', limit = 2).also { require(it.size == 2) { "perFrameFields: `$spec` has no `=<lo>..<hi>;<usual>`" } }
    val fq = head.substringBefore('#')
    val member = head.substringAfter('#', "").ifEmpty { error("perFrameFields: `$spec` names no member (`<class>#<member>`)") }
    val parts = ranges.split(';').map { r ->
      val (a, b) = r.split("..").also { require(it.size == 2) { "perFrameFields: `$spec`: `$r` is not `<lo>..<hi>`" } }
      a.trim().toFloat() to b.trim().toFloat()
    }
    require(parts.size == 2) { "perFrameFields: `$spec` needs a domain and a usual range" }
    val range = PerFrameRange(parts[0].first, parts[0].second, parts[1].first, parts[1].second)
    require(range.lo < range.hi && range.usualLo < range.usualHi && range.usualLo >= range.lo && range.usualHi <= range.hi) {
      "perFrameFields: `$spec`: the usual range must lie inside the domain"
    }
    Triple(fq, member, range)
  }.groupBy({ it.first }, { it.second to it.third }).mapValues { (_, v) -> v.toMap() }

  class ClassReport(val fq: String, val tag: Int, val members: List<Member>, val factory: String) {
    val observed get() = members.filter { it.kind == Member.Kind.OBSERVED }
    val awaited get() = members.filter { it.kind == Member.Kind.AWAITED }
    val unawaited get() = members.filter { it.kind == Member.Kind.UNAWAITED || it.kind == Member.Kind.SETTER }
    val setters get() = members.filter { it.kind == Member.Kind.SETTER }
    val stubs get() = members.filter { it.kind == Member.Kind.STUB }
  }

  class Result(val guest: Map<String, String>, val host: Map<String, String>, val classes: List<ClassReport>)

  private class Prim(val accessor: String, val zero: String, val read: String)

  private val prims = mapOf(
    "kotlin.Int" to Prim("int", "0", "intOrNull"),
    "kotlin.Float" to Prim("float", "0f", "floatOrNull"),
    "kotlin.Long" to Prim("long", "0L", "longOrNull"),
    "kotlin.Double" to Prim("double", "0.0", "doubleOrNull"),
    "kotlin.Boolean" to Prim("boolean", "false", "booleanOrNull"),
    "kotlin.String" to Prim("content", "\"\"", "contentOrNull"),
  )

  /**
   * The host's reader of a `Float` or `Double` from the guest (a command's argument, a factory's `init`): kotlinx's own takes `NaN`
   * and `1e999`, which Compose's `coerceIn` keeps and a state then rounds while it lays out. `WireNumbers` refuses what is not finite:
   * a command's argument throws (the command fails, reported), an `init` value is missing (the factory's default).
   */
  private fun finiteReader(t: KmType): String? = when (fqOf(t)) {
    "kotlin.Float" -> "dev.keliver.compose.wire.WireNumbers.finiteFloat"
    "kotlin.Double" -> "dev.keliver.compose.wire.WireNumbers.finiteDouble"
    else -> null
  }

  private fun fqOf(t: KmType): String? = (t.classifier as? KmClassifier.Class)?.name?.replace('/', '.')

  /**
   * MS4-39: a public enum (`DrawerValue`, `SheetValue`, `SnackbarResult`) crosses as its entry's name. The guest
   * gets a same-named enum of the same entries ([emitEnums]); the host reads the name back from its entries. A new
   * entry on the host that an old guest lacks reads as the first entry; a new guest entry sent as a command to an
   * older host is ignored and reported as a failed command.
   */
  private fun enumOf(t: KmType): KmClass? {
    if (t.arguments.isNotEmpty()) return null
    val fq = fqOf(t) ?: return null
    val k = index.classes[fq] ?: return null
    return k.takeIf { it.kind == ClassKind.ENUM_CLASS && it.visibility == Visibility.PUBLIC && it.kmEnumEntries.isNotEmpty() }
  }

  /**
   * A type a non-null field crosses as that is neither a primitive nor an enum. Each text takes the expression it converts; the two
   * decoders give null for a form they cannot read (the guest then reads [zero], the host fails the command).
   */
  private class ValueForm(
    val guestType: String,
    val zero: String,
    val encodeGuest: (String) -> String,
    val decodeGuest: (String) -> String,
    val encodeHost: (String) -> String,
    val decodeHost: (String) -> String,
  )

  private val valueForms = mapOf(
    "kotlin.ranges.IntRange" to ValueForm(
      guestType = "kotlin.ranges.IntRange",
      zero = "kotlin.ranges.IntRange.EMPTY",
      encodeGuest = { "dev.keliver.compose.remote.RemoteValues.encode($it)" },
      decodeGuest = { "dev.keliver.compose.remote.RemoteValues.intRange($it)" },
      encodeHost = { "dev.keliver.compose.remote.RemoteValues.encode($it)" },
      decodeHost = { "dev.keliver.compose.remote.RemoteValues.intRange($it)" },
    ),
    // A value class of named constants, not an enum: it crosses as its `toString()`, the constant's name.
    "androidx.compose.material3.DisplayMode" to ValueForm(
      guestType = "dev.keliver.compose.material3.DisplayMode",
      zero = "dev.keliver.compose.material3.DisplayMode.Picker",
      encodeGuest = { "kotlinx.serialization.json.JsonPrimitive($it.toString())" },
      decodeGuest = { "dev.keliver.compose.material3.DisplayMode.named(($it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull)" },
      encodeHost = { "kotlinx.serialization.json.JsonPrimitive($it.toString())" },
      decodeHost = {
        "listOf(androidx.compose.material3.DisplayMode.Picker, androidx.compose.material3.DisplayMode.Input)" +
          ".firstOrNull { m -> m.toString() == ($it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }"
      },
    ),
  )

  private fun formOf(t: KmType): ValueForm? = valueForms[fqOf(t)]?.takeIf { !t.isNullable && t.arguments.isEmpty() }

  private fun crosses(t: KmType): Boolean = (fqOf(t) in prims && t.arguments.isEmpty()) || enumOf(t) != null || formOf(t) != null

  /** The enums the guest declares (fq to entries), filled as the guest's text names them. */
  private val usedEnums = linkedMapOf<String, List<String>>()

  /** An enum's guest type: same simple name, in the guest package of its Compose package. */
  private fun guestEnum(t: KmType): String {
    val fq = fqOf(t)!!
    usedEnums.putIfAbsent(fq, enumOf(t)!!.kmEnumEntries.map { it.name })
    return guestPackage(packageOf(fq)) + "." + simple(fq)
  }

  /** A type's text in a member's canonical signature. */
  private fun typeKey(t: KmType): String {
    val base = when (val c = t.classifier) {
      is KmClassifier.Class -> c.name.replace('/', '.')
      is KmClassifier.TypeAlias -> c.name.replace('/', '.')
      is KmClassifier.TypeParameter -> "T"
    }
    val args = if (t.arguments.isEmpty()) "" else t.arguments.joinToString(",", "<", ">") { a -> a.type?.let(::typeKey) ?: "*" }
    return base + args + (if (t.isNullable) "?" else "")
  }

  private fun simple(fq: String) = fq.substringAfterLast('.')

  /** A type as a message writes it: simple names, arguments kept (`Function1<Float, Unit>?`, never `Unit>?`). */
  private fun shortType(t: KmType): String {
    val base = when (val c = t.classifier) {
      is KmClassifier.Class -> simple(c.name.replace('/', '.'))
      is KmClassifier.TypeAlias -> simple(c.name.replace('/', '.'))
      is KmClassifier.TypeParameter -> "T"
    }
    val args = if (t.arguments.isEmpty()) "" else t.arguments.joinToString(", ", "<", ">") { a -> a.type?.let(::shortType) ?: "*" }
    return base + args + (if (t.isNullable) "?" else "")
  }

  /** The guest's package of a Compose package (`androidx.compose.foundation.pager` → `dev.keliver.compose.foundation.pager`). */
  private fun guestPackage(pkg: String) = "dev.keliver.compose." + pkg.removePrefix("androidx.compose.")

  private fun isComposable(f: KmFunction) = f.signature?.descriptor?.contains("Landroidx/compose/runtime/Composer;") == true

  /** The member text of the wire key: `name(p:Type,…)` for a command. */
  private fun commandKey(f: KmFunction) = f.name + "(" + f.valueParameters.joinToString(",") { it.name + ":" + typeKey(it.type) } + ")"

  /** A setter's lock key: the field's name and `=`. */
  private fun setterKey(name: String) = "$name="

  private val literal = Regex("""-?\d+(\.\d+)?[fFL]?|-?Float\.MAX_VALUE|true|false|null|"[^"\\]*"""")

  /** The state's source-declared default of [p], when it is a literal the guest can copy. */
  private class Params(
    val sent: List<KmValueParameter>,
    val defaults: Map<String, String>,
    val dropped: List<String>,
    val unsupported: String?,
    /** `enumDefaultCommands`: sent by the guest with a copied default, and optional on the host (an older bundle omits it). */
    val optional: List<String> = emptyList(),
    /** `optionalArguments`: nullable for the guest, sent when it is not null; with Compose's default as its source writes it. */
    val nullable: Map<String, String> = emptyMap(),
  )

  /** The `optionalArguments` a function of this group has, so an entry that names nothing is refused. */
  private val namedArguments = mutableSetOf<String>()

  /** `AnimationSpec<Float>`: crosses as the values' wire form, only as a command's `optionalArguments` entry. */
  private fun isFloatSpec(t: KmType) = typeKey(t) == "androidx.compose.animation.core.AnimationSpec<kotlin.Float>"

  private fun paramsOf(pkg: String, owner: String?, name: String, ps: List<KmValueParameter>, allowSupplier: Boolean): Params {
    val found = src.defaultsOf(pkg, owner, name, ps.map { it.name }, ps.map { it.type.toRef() })
    val defaults = found?.first.orEmpty()
    val sent = mutableListOf<KmValueParameter>()
    val copied = linkedMapOf<String, String>()
    val dropped = mutableListOf<String>()
    // MS4-18 remainder (§32): a factory the config lists (`enumDefaultFactories`) also sends an enum argument whose default is an
    // entry of it (`initialValue = SwipeToDismissBoxValue.Settled`): the default is copied, the guest's enum has the entry.
    val enumDefaults = owner == null && "$pkg.$name" in config.enumDefaultFactories
    val commandEnumDefaults = owner != null && "$pkg.$owner.$name" in config.enumDefaultCommands
    val optional = mutableListOf<String>()
    val nullable = linkedMapOf<String, String>()
    for (p in ps) {
      val argument = listOfNotNull(pkg, owner, name).joinToString(".") + "#${p.name}"
      if (argument in config.optionalArguments) {
        namedArguments += argument
        val crossesHere = crosses(p.type) || (owner != null && config.base == null && isFloatSpec(p.type))
        require(p.declaresDefaultValue && !p.type.isNullable && crossesHere) {
          "optionalArguments: $argument has no default, or its type does not cross: ${shortType(p.type)}"
        }
        sent += p
        nullable[p.name] = defaults[p.name] ?: error("optionalArguments: the default of $argument is not in Compose's sources")
        if (owner != null) optional += p.name
        continue
      }
      // An entry Compose's source imports by its name (`initialValue: SheetValue = PartiallyExpanded`) is copied with its enum's.
      val text = defaults[p.name]?.let { raw ->
        if (enumDefaults && enumOf(p.type)?.kmEnumEntries?.any { it.name == raw } == true) "${simple(fqOf(p.type)!!)}.$raw" else raw
      }
      val crossing = crosses(p.type) || (allowSupplier && isSupplier(p.type))
      val enumEntry = enumDefaults && text != null && enumOf(p.type)?.let { k -> k.kmEnumEntries.any { text == "${simple(fqOf(p.type)!!)}.${it.name}" } } == true
      if (commandEnumDefaults && crossing && text != null && enumOf(p.type) != null && p.declaresDefaultValue) {
        sent += p
        copied[p.name] = text
        optional += p.name
        continue
      }
      if (owner == null && "$pkg.$name#${p.name}" in config.askedAheadArguments) {
        require(isQuestion(p.type) && text != null && Regex("""\{\s*true\s*}""").matches(text)) {
          "askedAheadArguments: $pkg.$name#${p.name} is not an `(Enum) -> Boolean` with the default `{ true }`: ${shortType(p.type)} = $text"
        }
        sent += p
        copied[p.name] = "{ true }"
        continue
      }
      when {
        crossing && (text == null || literal.matches(text) || enumEntry) -> {
          sent += p
          if (text != null) copied[p.name] = text
        }
        p.declaresDefaultValue -> dropped += p.name
        else -> {
          val why = if (fqOf(p.type)?.startsWith("kotlin.Function") == true) "a lambda argument (`${p.name}`)" else "an argument type (`${p.name}`: ${shortType(p.type)})"
          return Params(emptyList(), emptyMap(), emptyList(), why)
        }
      }
    }
    return Params(sent, copied, dropped, null, optional, nullable)
  }

  /** `() -> T` for a crossing T: the guest samples it (the factory's `pageCount`). */
  private fun isSupplier(t: KmType): Boolean =
    fqOf(t) == "kotlin.Function0" && t.arguments.singleOrNull()?.type?.let(::crosses) == true

  /** `(E) -> Boolean` of an enum: the guest asks it ahead, once per entry (config `askedAheadArguments`, design §58). */
  private fun isQuestion(t: KmType): Boolean =
    fqOf(t) == "kotlin.Function1" && !t.isNullable && t.arguments.size == 2 && t.arguments[0].type?.let(::enumOf) != null &&
      t.arguments[1].type?.let(::fqOf) == "kotlin.Boolean"

  private fun askedEnum(t: KmType): KmType = t.arguments[0].type!!

  private fun guestTypeOf(t: KmType): String =
    formOf(t)?.guestType ?: ((if (enumOf(t) != null) guestEnum(t) else fqOf(t)!!) + if (t.isNullable) "?" else "")

  private fun encodeGuest(t: KmType, v: String): String {
    formOf(t)?.let { return it.encodeGuest(v) }
    val value = if (enumOf(t) != null) "$v${if (t.isNullable) "?" else ""}.name" else v
    return if (t.isNullable) "if ($v == null) kotlinx.serialization.json.JsonNull else kotlinx.serialization.json.JsonPrimitive($value)" else "kotlinx.serialization.json.JsonPrimitive($value)"
  }

  /** An enum read back by name; a name this guest does not know (a newer host's entry) is the first entry. */
  private fun enumByName(t: KmType, name: String): String = "${guestEnum(t)}.entries.firstOrNull { it.name == $name }"

  /**
   * Compose's default entry of each enum type the current factory takes with a default (`initialValue =
   * SwipeToDismissBoxValue.Settled`), by [typeKey]: what a state's enum field reads before the host's first
   * report. Without one the first entry stands in (right for `Closed`, `Hidden`, but not `Settled`).
   */
  private var enumInitial: Map<String, String> = emptyMap()

  private fun decodeGuest(t: KmType, j: String, initial: Boolean = false, zero: String? = null): String {
    formOf(t)?.let { return "${it.decodeGuest(j)} ?: ${it.zero}" }
    if (enumOf(t) != null) {
      val read = "$j?.jsonPrimitive?.contentOrNull?.let { n -> ${enumByName(t, "n")} }"
      val first = enumInitial[typeKey(t)].takeIf { initial }?.let { "${guestEnum(t)}.$it" } ?: "${guestEnum(t)}.entries.first()"
      return if (t.isNullable) read else "$read ?: $first"
    }
    val p = prims.getValue(fqOf(t)!!)
    val read = "$j?.jsonPrimitive?.${p.read}"
    return if (t.isNullable) read else "$read ?: ${zero ?: p.zero}"
  }

  private fun decodeHost(t: KmType, j: String): String {
    formOf(t)?.let { return "${it.decodeHost(j)} ?: run { reportFailure(\"unknown ${shortType(t)} \${$j}\"); return null }" }
    if (enumOf(t) != null) {
      val fq = fqOf(t)!!
      val read = if (t.isNullable) {
        "$j.takeUnless { it is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.content?.let { n -> $fq.entries.firstOrNull { it.name == n } ?: run { reportFailure(\"unknown enum entry '\$n' for $fq\"); return null } }"
      } else {
        "$j.jsonPrimitive.content.let { n -> $fq.entries.firstOrNull { it.name == n } ?: run { reportFailure(\"unknown enum entry '\$n' for $fq\"); return null } }"
      }
      return read
    }
    finiteReader(t)?.let { r -> return if (t.isNullable) "${r}OrNull($j)" else "$r($j, \"a command's number\")" }
    val p = prims.getValue(fqOf(t)!!)
    return if (t.isNullable)"$j.takeUnless { it is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.${p.read}" else "$j.jsonPrimitive.${p.accessor}"
  }

  private fun encodeHost(t: KmType, v: String): String {
    formOf(t)?.let { return it.encodeHost(v) }
    val e = enumOf(t) != null
    return when {
      t.isNullable -> "$v?.let { kotlinx.serialization.json.JsonPrimitive(it${if (e) ".name" else ""}) } ?: kotlinx.serialization.json.JsonNull"
      else -> "kotlinx.serialization.json.JsonPrimitive($v${if (e) ".name" else ""})"
    }
  }

  /** The factory a remote object is created by: its `remember*` composable function. */
  private fun factoryOf(fq: String, name: String?): KmFunction {
    val pkg = packageOf(fq)
    val fname = name ?: "remember${simple(fq)}"
    val all = index.packageFunctions[pkg].orEmpty().filter { it.fn.name == fname && isComposable(it.fn) && !index.isHidden(it.facade, it.fn) }
    val usable = all.filter { pf -> paramsOf(pkg, null, fname, pf.fn.valueParameters, true).unsupported == null }
    require(usable.isNotEmpty()) {
      val why = all.mapNotNull { paramsOf(pkg, null, fname, it.fn.valueParameters, true).unsupported }.distinct()
      "$fq: no composable `$fname` in $pkg whose parameters cross (found ${all.size}${if (why.isEmpty()) "" else ": it takes " + why.joinToString("; ")}). Name the factory in ${config.group}.json: `$fq#<function>`"
    }
    // Several overloads: the one that sends the most parameters, then the one with the most (a
    // deprecated older one has fewer); a tie is the config author's to settle.
    fun sent(pf: GenericIndex.PackageFunction) = paramsOf(pkg, null, fname, pf.fn.valueParameters, true).sent.size
    val best = usable.sortedWith(compareByDescending<GenericIndex.PackageFunction> { sent(it) }.thenByDescending { it.fn.valueParameters.size })
    require(best.size == 1 || sent(best[0]) != sent(best[1]) || best[0].fn.valueParameters.size != best[1].fn.valueParameters.size) {
      "$fq: several `$fname` overloads cross equally: ${best.map { pf -> pf.fn.valueParameters.joinToString(",") { it.name } }}. Say which in ${config.group}.json"
    }
    return best.first().fn
  }

  /** [fq]'s public members and its Compose supertypes', classified (what [generate] would write, without a factory). */
  fun membersOf(fq: String): List<Member> = classify(fq)

  /** Classifies the public members of [fq] and its Compose supertypes. */
  private fun classify(fq: String): List<Member> {
    val chain = listOf(fq) + index.allSupertypes(fq).filter { it.startsWith("androidx.") }
    val out = mutableListOf<Member>()
    val seen = mutableSetOf<String>()
    val sn = simple(fq)
    for (owner in chain) {
      val k = index.classes[owner] ?: continue
      val jvm = index.jvmName(owner)
      for (p in k.properties.filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType == null }) {
        if (!seen.add("p:" + p.name)) continue
        val json = jsonFields["$fq.${p.name}"]
        if (json != null) {
          out += Member(p.name, Member.Kind.OBSERVED, p.name, "${p.name}: ${json.type}")
        } else if (crosses(p.returnType)) {
          out += Member(p.name, Member.Kind.OBSERVED, p.name, "${p.name}: ${typeKey(p.returnType)}")
          // A settable primitive is a `var` on the guest: the new value reads back at once, and crosses as a command that is not awaited.
          if (p.isVar && (p.setter?.visibility ?: Visibility.PUBLIC) == Visibility.PUBLIC) {
            out += Member(setterKey(p.name), Member.Kind.SETTER, p.name, "${p.name} = ${typeKey(p.returnType)}")
          }
        } else {
          out += Member(p.name, Member.Kind.STUB, p.name, "`$sn.${p.name}` (${shortType(p.returnType)}) is a type that does not cross to the guest")
        }
      }
      for (f in k.functions.filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType == null && !index.isHidden(jvm, it) }) {
        val key = commandKey(f)
        if (!seen.add("f:$key")) continue
        val unit = fqOf(f.returnType) == "kotlin.Unit"
        val ps = paramsOf(packageOf(owner), owner.removePrefix(packageOf(owner) + "."), f.name, f.valueParameters, false)
        val name = f.name
        val fieldFunction = f.valueParameters.isEmpty() && !f.isSuspend && fqOf(f.returnType) == "kotlin.Float" && !f.returnType.isNullable &&
          "${f.name}()" in perFrame[fq].orEmpty()
        out += when {
          fieldFunction -> Member("${f.name}()", Member.Kind.FIELD_FUNCTION, name, "${f.name}(): kotlin.Float")
          ps.unsupported != null -> Member(key, Member.Kind.STUB, name, "`$sn.$name` takes ${ps.unsupported}, which does not cross to the guest")
          !f.isSuspend && !unit -> Member(key, Member.Kind.STUB, name, "`$sn.$name` returns a value synchronously: the host's answer cannot be waited for in composition")
          f.isSuspend && !unit && !crosses(f.returnType) -> Member(key, Member.Kind.STUB, name, "`$sn.$name` returns ${shortType(f.returnType)}, a type that does not cross to the guest")
          f.isSuspend -> Member(key, Member.Kind.AWAITED, name, key)
          else -> Member(key, Member.Kind.UNAWAITED, name, key)
        }
      }
    }
    // A hand-written member takes the place of the stub it is, or is one the class itself does not have (a field's value's own function).
    for (h in writtenMembers[fq].orEmpty().values) {
      val at = out.indexOfFirst { it.key == h.key }
      if (h.guestOnly) {
        require(at >= 0 && (out[at].kind == Member.Kind.AWAITED || out[at].kind == Member.Kind.UNAWAITED)) { "handWrittenMembers: $fq.${h.key} has a guest's text only, and is no command that crosses" }
        continue
      }
      require(at < 0 || out[at].kind == Member.Kind.STUB) { "handWrittenMembers: $fq.${h.key} crosses without it" }
      val member = Member(h.key, Member.Kind.HAND, h.key.substringBefore('('), "${h.key}: ${h.type}")
      if (at < 0) out += member else out[at] = member
    }
    return out
  }

  /** The functions behind [classify]'s command members, by key. */
  private fun commandsOf(fq: String): Map<String, Pair<String, KmFunction>> {
    val chain = listOf(fq) + index.allSupertypes(fq).filter { it.startsWith("androidx.") }
    val out = linkedMapOf<String, Pair<String, KmFunction>>()
    for (owner in chain) {
      val k = index.classes[owner] ?: continue
      for (f in k.functions.filter { it.visibility == Visibility.PUBLIC && it.receiverParameterType == null }) out.putIfAbsent(commandKey(f), owner to f)
    }
    return out
  }

  private fun propertyType(fq: String, name: String): KmType {
    val chain = listOf(fq) + index.allSupertypes(fq).filter { it.startsWith("androidx.") }
    for (owner in chain) index.classes[owner]?.properties?.firstOrNull { it.name == name }?.let { return it.returnType }
    error("$fq.$name")
  }

  /**
   * What the wire carries, as the lock records it (MS4-43, M3): each field's type, each command's result,
   * each setter's value type, and each argument of the factory (`@init.<name>`; a lambda the guest samples
   * is `()->T`). A Compose upgrade that changes any of them changes the wire, and fails `checkAppendOnly`.
   */
  private fun wireTypes(fq: String, crossing: List<Member>, factory: KmFunction?, more: List<MoreFactory>): Map<String, String> {
    val commands = commandsOf(fq)
    val out = linkedMapOf<String, String>()
    for (m in crossing) {
      out[m.key] = when (m.kind) {
        Member.Kind.OBSERVED, Member.Kind.SETTER -> jsonFields["$fq.${m.name}"]?.type ?: typeKey(propertyType(fq, m.name))
        Member.Kind.HAND -> writtenMembers.getValue(fq).getValue(m.key).type
        else -> typeKey(commands.getValue(m.key).second.returnType)
      }
    }
    val pkg = packageOf(fq)
    for (p in (if (fq in config.handWrittenFactories) factory!!.valueParameters else factoryParams(pkg, factory).sent) + more.flatMap { it.params.sent }) {
      val type = when {
        isSupplier(p.type) -> "()->" + typeKey(p.type.arguments.single().type!!)
        isQuestion(p.type) -> "(${typeKey(askedEnum(p.type))})->kotlin.Boolean"
        else -> typeKey(p.type)
      }
      val before = out.put("@init.${p.name}", type)
      require(before == null || before == type) { "$fq: two factories give `${p.name}` different types: $before and $type" }
    }
    // MS4-51b slice 2a: a per-frame member's domain and usual range are wire (the probe ladders over them).
    for ((member, range) in perFrame[fq].orEmpty()) out["@perFrame.$member"] = range.toString()
    return out
  }

  /**
   * The defaults the host's creator uses for the factory's arguments a bundle does not have ([wireTypes]' `@init.<name>` keys). A
   * hand-written factory's are Compose's own, as its source writes them.
   */
  private fun initDefaults(fq: String, factory: KmFunction?, more: List<MoreFactory>): Map<String, String> {
    val defaults = if (fq in config.handWrittenFactories) {
      val ps = factory!!.valueParameters
      val found = src.defaultsOf(packageOf(fq), null, factory.name, ps.map { it.name }, ps.map { it.type.toRef() })
        ?: error("handWrittenFactories: ${factory.name} of $fq is not in Compose's sources, so its defaults cannot be recorded")
      buildMap { for ((name, text) in found.first) if (text != null) put(name, text) }
    } else {
      factoryParams(packageOf(fq), factory).let { it.defaults + it.nullable }
    }
    val out = linkedMapOf<String, String>()
    for ((name, text) in defaults.entries.toList() + more.flatMap { it.params.defaults.entries }) {
      val before = out.put("@init.$name", text)
      require(before == null || before == text) { "$fq: two factories give `$name` different defaults: $before and $text" }
    }
    return out
  }

  /** A second `remember*` function of a class (config `moreFactories`, design §58). */
  private class MoreFactory(
    val function: KmFunction,
    val params: Params,
    /** The arguments a saved state restores, each from the field that holds it. */
    val restore: Map<String, String>,
    /** Boolean fields that follow from an enum field: the field, the enum field and the entry it is not. */
    val follows: List<Triple<String, String, String>>,
    /** The argument only this function has, always sent: the host calls this function where the wire has it. */
    val mark: String,
  )

  private fun moreFactories(fq: String, factory: KmFunction?): List<MoreFactory> =
    config.moreFactories.filter { it.substringBefore('|').substringBefore('#') == fq }.map { entry ->
      val parts = entry.split('|')
      val f = factoryOf(fq, parts[0].substringAfter('#'))
      val params = factoryParams(packageOf(fq), f)
      val known = factoryParams(packageOf(fq), factory).sent.map { it.name }
      MoreFactory(
        function = f,
        params = params,
        restore = parts.getOrElse(1) { "" }.split(',').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=') },
        follows = parts.getOrElse(2) { "" }.split(',').filter { it.isNotEmpty() }.map {
          Triple(it.substringBefore('='), it.substringAfter('=').substringBefore("!="), it.substringAfter("!="))
        },
        mark = params.sent.firstOrNull { it.name !in known && !isSupplier(it.type) && !isQuestion(it.type) }?.name
          ?: error("moreFactories: ${f.name} has no argument of its own the host could tell it by"),
      )
    }

  /** `<command key>#<argument>` to its type, for each optional argument of a command that crosses. */
  private fun optionalArguments(fq: String, crossing: List<Member>): Map<String, String> {
    val commands = commandsOf(fq)
    val out = linkedMapOf<String, String>()
    for (m in crossing) {
      if (m.kind == Member.Kind.OBSERVED || m.kind == Member.Kind.SETTER || m.kind == Member.Kind.HAND) continue
      val (owner, f) = commands[m.key] ?: continue
      val ps = paramsOf(packageOf(owner), owner.removePrefix(packageOf(owner) + "."), f.name, f.valueParameters, false)
      for (p in ps.sent) if (p.name in ps.optional) out["${m.key}#${p.name}"] = typeKey(p.type)
    }
    return out
  }

  /** A factory's arguments as sent; the constructor route (`fq#<init>`, [factory] null) has none. */
  private fun factoryParams(pkg: String, factory: KmFunction?): Params =
    if (factory == null) Params(emptyList(), emptyMap(), emptyList(), null) else paramsOf(pkg, null, factory.name, factory.valueParameters, true)

  /**
   * `<specs>`: each `fq` or `fq#factoryFunction`. `fq#<init>` (MS4-39: `SnackbarHostState`, which Compose
   * makes with `remember { SnackbarHostState() }` and has no `remember*` function) is the public no-argument
   * constructor: the guest's proxy has it too, so a screen writes Compose's own line, and there is no factory
   * function Compose does not have.
   */
  fun generate(specs: List<String>): Result {
    usedEnums.clear()
    namedArguments.clear()
    val dropped = mutableListOf<String>()
    fun leavesOut(function: String, all: List<KmValueParameter>, names: List<String>) {
      dropped += names.map { "$function#$it" }
      // By position the kept one would take the value meant for the dropped one: it compiles, and means something else.
      for (name in names) {
        val after = all.dropWhile { it.name != name }
        val type = typeKey(after.first().type).removeSuffix("?")
        val moved = after.firstOrNull { it.name !in names && typeKey(it.type).removeSuffix("?") == type }
        require(moved == null) {
          "$function: `$name` is dropped and `${moved?.name}` after it has its type, so a call by position would mean something else: send `$name`"
        }
      }
    }
    val guest = linkedMapOf<String, StringBuilder>()
    val host = StringBuilder()
    val classes = mutableListOf<ClassReport>()
    val hostBodies = mutableListOf<String>()
    val registry = mutableListOf<String>()
    val creatorBranches = mutableListOf<String>()
    val simpleNames = mutableSetOf<String>()
    val listed = specs.map { it.substringBefore('|').substringBefore('#') }.toSet()
    require(listed.containsAll(perFrame.keys)) { "perFrameFields: not remote objects of this group: ${perFrame.keys - listed}" }
    for (spec in specs) {
      val head = spec.substringBefore('|')
      val fq = head.substringBefore('#')
      val factoryName = head.substringAfter('#', "").ifEmpty { null }
      // `|initialPage=currentPage,…`: the factory arguments the saved state restores, each from the field that holds it.
      val restore = spec.substringAfter('|', "").split(',').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=') }
      val k: KmClass = index.classes[fq] ?: error("$spec: $fq is not on the classpath")
      require(k.visibility == Visibility.PUBLIC) { "$fq is not public" }
      require(simpleNames.add(simple(fq))) { "two remote objects named ${simple(fq)}: the host's dispatcher names are their simple names" }
      val members = classify(fq)
      for (member in perFrame[fq].orEmpty().keys) {
        val ok = members.any { m ->
          m.key == member && (m.kind == Member.Kind.FIELD_FUNCTION || (m.kind == Member.Kind.OBSERVED && typeKey(propertyType(fq, m.name)) == "kotlin.Float"))
        }
        require(ok) { "perFrameFields: $fq has no Float field or no-argument Float function `$member`" }
      }
      val crossing = members.filter { it.kind != Member.Kind.STUB }
      val ctor = factoryName == "<init>"
      val factory = if (ctor) null else factoryOf(fq, factoryName)
      require(!ctor || restore.isEmpty()) { "$spec: a constructor-made state has no factory arguments to restore" }
      val byHand = fq in config.handWrittenFactories
      require(!byHand || (!ctor && restore.isEmpty())) { "$spec: a hand-written factory restores its arguments itself, and has a `remember*` function" }
      // An optional argument of a command (`enumDefaultCommands`) is a new key an older host reads by name and ignores, so it
      // has a lock entry of its own, `<command>#<argument>`, which raises the group's level (design §45.8). No code is made of it.
      val argumentKeys = optionalArguments(fq, crossing)
      val more = moreFactories(fq, factory)
      if (factory != null) {
        val all = factory.valueParameters
        val names = if (byHand) {
          handWrittenArguments(guestPackage(packageOf(fq)), factory.name)?.let { has -> all.map { it.name } - has }.orEmpty()
        } else {
          factoryParams(packageOf(fq), factory).dropped
        }
        leavesOut("${packageOf(fq)}.${factory.name}", all, names)
      }
      for (f in more) leavesOut("${packageOf(fq)}.${f.function.name}", f.function.valueParameters, f.params.dropped)
      for (m in crossing.filter { it.kind == Member.Kind.AWAITED || it.kind == Member.Kind.UNAWAITED }) {
        val (owner, f) = commandsOf(fq).getValue(m.key)
        val ps = paramsOf(packageOf(owner), owner.removePrefix(packageOf(owner) + "."), f.name, f.valueParameters, false)
        leavesOut("$owner.${f.name}", f.valueParameters, ps.dropped)
      }
      val types = wireTypes(fq, crossing, factory, more) + argumentKeys
      val entry = lock.remote(fq, crossing.map { it.key } + argumentKeys.keys, types, initDefaults(fq, factory, more), leavesOut = byHand)
      val tag = { m: Member -> entry.params.getValue(m.key) }
      val factoryFunction = factory?.name ?: simple(fq)
      classes += ClassReport(fq, entry.tag, members, factoryFunction)

      val pkg = packageOf(fq)
      val sn = simple(fq)
      val commands = commandsOf(fq)
      val g = guest.getOrPut(guestPackage(pkg)) { StringBuilder() }
      // The factory's own enum defaults: the value an enum field has before the host's first report.
      enumInitial = if (factory == null) {
        emptyMap()
      } else {
        val raw = src.defaultsOf(pkg, null, factory.name, factory.valueParameters.map { it.name }, factory.valueParameters.map { it.type.toRef() })?.first.orEmpty()
        factory.valueParameters.mapNotNull { p ->
          val k = enumOf(p.type) ?: return@mapNotNull null
          val entryName = raw[p.name]?.substringAfterLast('.')?.takeIf { n -> k.kmEnumEntries.any { it.name == n } } ?: return@mapNotNull null
          typeKey(p.type).removeSuffix("?") to entryName
        }.toMap()
      }
      guestClass(g, fq, sn, entry.tag, members, tag, factoryFunction, ctor)
      fun restoreTags(restore: Map<String, String>, factory: KmFunction?) = restore.mapValues { (param, field) ->
        val m = members.firstOrNull { it.kind == Member.Kind.OBSERVED && it.name == field } ?: error("$spec: restore `$param=$field`: $sn has no observed field `$field`")
        val p = factory!!.valueParameters.firstOrNull { it.name == param && crosses(it.type) } ?: error("$spec: restore `$param=$field`: ${factory.name} has no crossing parameter `$param`")
        require(typeKey(p.type) == typeKey(propertyType(fq, field))) { "$spec: restore `$param=$field`: the types differ (${typeKey(p.type)} and ${typeKey(propertyType(fq, field))})" }
        tag(m)
      }
      // MS4-51b slice 2a: each per-frame member's metadata, recorded on the guest's object (design §37.1).
      val perFrameLines = perFrame[fq].orEmpty().map { (member, r) ->
        val m = members.first { it.key == member }
        "r.perFrame(${tag(m)}, dev.keliver.compose.remote.PerFrameField(\"$sn.$member\", ${r.lo}f, ${r.hi}f, ${r.usualLo}f, ${r.usualHi}f))"
      } + members.filter { it.kind == Member.Kind.OBSERVED && it.name == "isScrollInProgress" }.map { m ->
        // Nothing shows the state any more: the host state that was scrolling is gone, and will not say that it stopped.
        "r.whenGone(${tag(m)}) { kotlinx.serialization.json.JsonPrimitive(false) }"
      }
      // A JSON field (a grid's `layoutInfo`) is sent settled, so that a first read in a handler has it.
      val jsonTags = members.filter { jsonFields.containsKey("$fq.${it.name}") }.map { tag(it) }
      require(jsonTags.isEmpty() || (!ctor && config.base == null)) { "$spec: jsonFields need a factory and core's runtime" }
      // A state whose layout the host reports (a grid, a pager) sends every field settled, so a first read outside composition is right.
      val settledTags = if (jsonTags.isEmpty()) jsonTags else members.filter { it.kind == Member.Kind.OBSERVED }.map { tag(it) }
      if (byHand) {
        require(perFrameLines.isEmpty() && jsonTags.isEmpty()) { "$spec: a hand-written factory has no per-frame or JSON fields yet" }
        guestTags(g, sn, entry.tag, factoryFunction, members, tag)
      } else if (ctor) {
        require(perFrameLines.isEmpty()) { "$spec: a constructor-made state has no per-frame fields yet" }
      } else {
        guestFactory(g, fq, sn, entry.tag, factoryFunction, factoryParams(pkg, factory), restoreTags(restore, factory), initialSeeds(fq, members, tag, factoryParams(pkg, factory), factory), perFrameLines, settledTags)
        for (f in more) {
          fun field(name: String) = tag(members.first { it.kind == Member.Kind.OBSERVED && it.name == name })
          // After the seeds: what the enum field starts with, restored or given.
          val follows = f.follows.map { (name, from, entryName) -> "r.seed(${field(name)}, kotlinx.serialization.json.JsonPrimitive(r.peek(${field(from)})?.jsonPrimitive?.contentOrNull != \"$entryName\"))" }
          guestFactory(g, fq, sn, entry.tag, f.function.name, f.params, restoreTags(f.restore, f.function), initialSeeds(fq, members, tag, f.params, f.function), perFrameLines, settledTags, follows)
        }
      }
      hostBodies += hostDispatcher(fq, sn, members, tag, commands)
      creatorBranches += "    ${entry.tag} -> ${creatorName(sn)}(wire, report)\n"
      registry += hostFactory(fq, sn, entry.tag, factoryFunction, factoryParams(pkg, factory), ctor, pkg, byHand, jsonTags, more)
    }
    // An argument the guest's factory or command does not have is a screen that does not compile: the config says why, or the generation fails.
    val unnamed = dropped.filter { config.droppedArguments[it].isNullOrBlank() }
    require(unnamed.isEmpty()) { "the guest's functions would lack $unnamed: send each (`optionalArguments`), or give the reason in `droppedArguments`" }
    val unknown = config.optionalArguments.filter { it !in namedArguments } + (config.droppedArguments.keys - dropped.toSet())
    require(unknown.isEmpty()) { "optionalArguments, droppedArguments: no generated function has or leaves out: $unknown" }
    // The enums the proxies name (a state's value, a command's result, a factory's argument), written once each, last: a
    // command's own members above name them in guest text, and the stub emitter skips names this file declares.
    for ((enumFq, entries) in usedEnums.toMap()) {
      val g = guest.getOrPut(guestPackage(packageOf(enumFq))) { StringBuilder() }
      g.append("/** The guest's copy of the host's `$enumFq`: it crosses as the entry's name. An entry a newer host adds is read as the first one. */\n")
      g.append("public enum class ${simple(enumFq)} {\n").append(entries.joinToString("") { "  $it,\n" }).append("}\n\n")
    }
    val guestFiles = guest.entries.associate { (pkg, body) ->
      (pkg.replace('.', '/') + "/GeneratedRemote${config.guestFileSuffix}.kt") to (guestHeader() + "package $pkg\n\n" + guestImports + "\n" + body)
    }
    val hostPkg = config.schemaPackage + ".composeui"
    host.append(hostHeader()).append("package $hostPkg\n\n").append(hostImports).append("\n")
    hostBodies.forEach { host.append(it).append("\n") }
    host.append("/** The group's remote objects by class tag (`RemoteObjectWire.type`): creates the real state and runs the guest's commands on it. */\n")
    // A based group's registry is public behind @RedwoodCodegenApi (SIZE_OPTIONS step 3): core's tests of the remote
    // objects that moved out of it drive them through the group's own registry, as its renderers do.
    host.append(if (config.base != null) "@dev.keliver.RedwoodCodegenApi\npublic object GeneratedRemoteObjects {\n" else "internal object GeneratedRemoteObjects {\n")
    host.append("  /**\n   * The real state for [wire], or null for a class this host does not know (a newer guest). No main source calls it since\n")
    host.append("   * type-directed creators (below); it is the by-tag registry the test host (RemoteFakeHost) and any generic wire consumer use.\n   */\n")
    host.append("  @Composable\n  ${vis}fun host(wire: RemoteObjectWire, report: (RemoteReport) -> Unit): Any? = when (wire.type) {\n")
    creatorBranches.forEach { host.append(it) }
    host.append("    else -> null\n  }\n\n")
    host.append("  // One creator per state class (type-directed, SIZE_OPTIONS step 2): a renderer whose parameter has a static class\n")
    host.append("  // calls that class's creator, so an app links only the state classes its widgets can take. A wire of another class\n")
    host.append("  // gives null here: the renderer reports it once and draws nothing (`reportStateOfAnotherClass`).\n")
    registry.forEach { host.append(it) }
    host.append("}\n")
    val hostFiles = if (specs.isEmpty()) emptyMap() else mapOf(hostPkg.replace('.', '/') + "/GeneratedRemote.kt" to host.toString())
    return Result(if (specs.isEmpty()) emptyMap() else guestFiles, hostFiles, classes)
  }

  private fun guestHeader() = header(config.group) +
    "@file:Suppress(\"ktlint\", \"RedundantVisibilityModifier\", \"UNUSED_PARAMETER\", \"DEPRECATION_ERROR\")\n" +
    "@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)\n"

  private val guestImports = listOf(
    "androidx.compose.runtime.Composable",
    "androidx.compose.runtime.Stable",
    "androidx.compose.runtime.getValue",
    "androidx.compose.runtime.remember",
    "androidx.compose.runtime.rememberUpdatedState",
    "androidx.compose.runtime.saveable.rememberSaveable",
    "dev.keliver.compose.remote.RemoteObject",
    "dev.keliver.compose.remote.RemoteObjectWire",
    "dev.keliver.compose.remote.RemoteReport",
    "dev.keliver.compose.remote.RemoteRestore",
    "kotlinx.serialization.json.booleanOrNull",
    "kotlinx.serialization.json.contentOrNull",
    "kotlinx.serialization.json.doubleOrNull",
    "kotlinx.serialization.json.floatOrNull",
    "kotlinx.serialization.json.intOrNull",
    "kotlinx.serialization.json.jsonPrimitive",
    "kotlinx.serialization.json.longOrNull",
  ).joinToString("") { "import $it\n" }

  private fun guestClass(g: StringBuilder, fq: String, sn: String, typeTag: Int, members: List<Member>, tag: (Member) -> Int, factoryName: String, ctor: Boolean) {
    val made = when {
      ctor -> "by `remember { $sn() }`, as in Compose"
      fq in config.handWrittenFactories -> "by `$factoryName`"
      else -> "by the factory below"
    }
    g.append("/**\n * The guest's proxy of the host's `$fq`: a field is read from the host's last report (and observed from its\n * first read), a command is sent to the host. Created $made. Class tag $typeTag.\n */\n")
    g.append("@Stable\npublic class $sn(public val remote: RemoteObject) {\n")
    if (ctor) {
      // Compose's public constructor: the state it names is made on the host when the widget that takes it is composed. A command
      // sent before that waits for the widget, as Compose's `showSnackbar` waits for a SnackbarHost.
      g.append("  /** As Compose's constructor. The host makes its state where the widget that takes this one is; a command sent before that waits for it. */\n")
      g.append("  public constructor() : this(RemoteObject(RemoteObject.nextId(), $typeTag, \"$sn\", waitsForWidget = true))\n\n")
    } else {
      // MS4-07: `$sn()` in a guest cannot work (the state lives on the host): a compile error that names the factory.
      g.append("  @Deprecated(\"Keliver: `$sn()` cannot be constructed in a guest: the state lives on the host. Use `$factoryName()` (a composable that creates it).\", level = DeprecationLevel.ERROR)\n")
      g.append("  public constructor() : this(error(\"not remote\"))\n\n")
    }
    g.append("  /** The property the state's widget sends. */\n  public val wire: RemoteObjectWire get() = remote.wire\n\n")
    g.append("  /** The widget's event: the host's report. */\n  public fun onHostReport(report: RemoteReport) {\n    remote.onHostReport(report)\n  }\n")
    val commands = commandsOf(fq)
    val stubNames = mutableSetOf<String>()
    for (m in members) {
      val written = if (m.kind == Member.Kind.HAND) writtenMembers.getValue(fq).getValue(m.key).guest ?: continue else null
      g.append("\n")
      when (m.kind) {
        Member.Kind.HAND -> g.append(withTags(written!!, m, members, tag).prependIndent("  ").replace("\n  \n", "\n\n")).append("\n")
        Member.Kind.OBSERVED -> {
          val json = jsonFields["$fq.${m.name}"]
          if (json != null) {
            g.append("  /** The host's `${m.name}`, as last reported (observed from the first read; decoded once per report). */\n")
            g.append("  public val ${m.name}: ${json.type.substringAfterLast('.')} get() = remote.decode(${tag(m)}, ::${json.decode})\n")
            continue
          }
          val t = propertyType(fq, m.name)
          val setter = members.firstOrNull { it.kind == Member.Kind.SETTER && it.name == m.name }
          if (m.key in perFrame[fq].orEmpty()) {
            g.append("  /**\n   * The host's `${m.name}`, as last reported (observed from the first read; at most once a frame). Inside a per-frame lambda\n")
            g.append("   * (`progress = { … }`, `Modifier.offset { … }`) the host evaluates it each frame from its own state, and it is not observed.\n   */\n")
          } else {
            g.append("  /** The host's `${m.name}`, as last reported (observed from the first read; at most once a frame). */\n")
          }
          if (setter == null) {
            val computed = BEFORE_THE_FIRST_REPORT["$fq.${m.name}"]?.let { withTags(it, m, members, tag) }
            if (computed != null) g.append("  // Until the first report, Compose's own formula over the fields the guest has (peeked: they are not observed for it).\n")
            g.append("  public val ${m.name}: ${guestTypeOf(t)} get() = ${decodeGuest(t, "remote.read(${tag(m)})", initial = true, zero = computed)}\n")
          } else {
            // A settable field: reads back the new value at once; the host's field is set by a command that is not awaited.
            g.append("  public var ${m.name}: ${guestTypeOf(t)}\n    get() = ${decodeGuest(t, "remote.read(${tag(m)})", initial = true)}\n")
            g.append("    set(value) {\n      remote.assign(${tag(m)}, ${encodeGuest(t, "value")}, ${tag(setter)}, kotlinx.serialization.json.buildJsonObject {\n        put(\"value\", ${encodeGuest(t, "value")})\n      })\n    }\n")
          }
        }
        Member.Kind.SETTER -> {}
        Member.Kind.FIELD_FUNCTION -> {
          // MS4-51b slice 2a (design §37.1): a field in disguise. Inside a per-frame lambda it is the probe's input; elsewhere
          // the host's last report, observed from the first read. Before any report it throws, as Compose does before the
          // anchors exist.
          g.append("  /**\n   * The host's `${m.key}`, as last reported (observed from the first read; at most once a frame). Inside a per-frame lambda\n")
          g.append("   * (`Modifier.offset { … }`) the host evaluates it each frame from its own state. Throws, as Compose does, before the host has a value.\n   */\n")
          g.append("  public fun ${m.name}(): kotlin.Float = remote.read(${tag(m)})?.jsonPrimitive?.floatOrNull ?: throw IllegalStateException(")
          g.append("\"Keliver: `$sn.${m.key}` was read before the host reported a value (Compose throws before it has one, too).\")\n")
        }
        Member.Kind.AWAITED, Member.Kind.UNAWAITED -> {
          val (owner, f) = commands.getValue(m.key)
          val ps = paramsOf(packageOf(owner), owner.removePrefix(packageOf(owner) + "."), f.name, f.valueParameters, false)
          val params = ps.sent.joinToString(", ") { p ->
            val t = if (isFloatSpec(p.type)) "dev.keliver.compose.animation.core.AnimationSpec<kotlin.Float>" else guestTypeOf(p.type)
            if (p.name in ps.nullable) "${p.name}: $t? = null" else "${p.name}: $t" + (ps.defaults[p.name]?.let { " = $it" } ?: "")
          }
          val awaited = m.kind == Member.Kind.AWAITED
          val result = if (awaited && fqOf(f.returnType) != "kotlin.Unit") f.returnType else null
          val body = ps.sent.joinToString("\n") { p ->
            if (p.name in ps.nullable) {
              val encoded = if (isFloatSpec(p.type)) "dev.keliver.compose.remote.RemoteValues.encode(it)" else encodeGuest(p.type, "it")
              "      ${p.name}?.let { put(\"${p.name}\", $encoded) }"
            } else {
              "      put(\"${p.name}\", ${encodeGuest(p.type, p.name)})"
            }
          }
          val leftOut = ps.nullable.keys.joinToString("") { " Without `$it` (null), Compose's own default." }
          val byHand = writtenMembers[fq]?.get(m.key)?.guest
          if (byHand != null) {
            // The enums its result and arguments name are declared here all the same.
            result?.let { guestTypeOf(it) }
            g.append(withTags(byHand, m, members, tag).prependIndent("  ")).append("\n")
            continue
          }
          g.append("  /** `${m.key}` on the host's state; ${if (awaited) "returns when the host's call returns" else "sent, not awaited"}.${if (ps.dropped.isNotEmpty()) " Left to Compose's defaults: ${ps.dropped.joinToString { "$it (${config.droppedArguments["$owner.${f.name}#$it"]})" }}." else ""}$leftOut */\n")
          g.append("  public ${if (awaited) "suspend " else ""}fun ${f.name}($params)${result?.let { ": ${guestTypeOf(it)}" } ?: ""} ")
          val send = "remote.${if (awaited) "call" else "send"}(${tag(m)}, kotlinx.serialization.json.buildJsonObject {\n$body\n    })"
          if (result != null) g.append("= ${decodeGuest(result, "($send)")}\n") else g.append("{\n    $send\n  }\n")
        }
        Member.Kind.STUB -> if (stubNames.add(m.name)) {
          val isProperty = m.key == m.name
          g.append("  @Deprecated(\"Keliver: ${m.detail}.\", level = DeprecationLevel.ERROR)\n")
          // A call with a trailing lambda (`state.scroll { … }`) finds the stub too, so it shows the Keliver message.
          g.append(if (isProperty) "  public val ${m.name}: Nothing get() = error(\"not remote\")\n" else "  public fun ${m.name}(vararg args: Any?, block: Any? = null): Nothing = error(\"not remote\")\n")
        }
      }
    }
    g.append("}\n\n")
  }

  /** The lock's tags of a class whose factory is written by hand, for that factory (config `handWrittenFactories`). */
  private fun guestTags(g: StringBuilder, sn: String, typeTag: Int, factoryName: String, members: List<Member>, tag: (Member) -> Int) {
    g.append("/** The lock's tags of `$sn`: the class's own, and its fields'. `$factoryName` is written by hand and uses them. */\n")
    g.append("internal object ${sn}Tags {\n  const val TYPE: Int = $typeTag\n")
    for (m in members.filter { it.kind == Member.Kind.OBSERVED }) g.append("  const val ${m.name}: Int = ${tag(m)}\n")
    g.append("}\n\n")
  }

  private fun guestFactory(
    g: StringBuilder,
    fq: String,
    sn: String,
    typeTag: Int,
    factoryName: String,
    ps: Params,
    restore: Map<String, Int>,
    seeds: Map<Int, String> = emptyMap(),
    perFrameLines: List<String> = emptyList(),
    settledTags: List<Int> = emptyList(),
    follows: List<String> = emptyList(),
  ) {
    val params = ps.sent.joinToString(", ") { p ->
      val t = when {
        isSupplier(p.type) -> "() -> ${guestTypeOf(p.type.arguments.single().type!!)}"
        isQuestion(p.type) -> "(${guestTypeOf(askedEnum(p.type))}) -> kotlin.Boolean"
        else -> guestTypeOf(p.type)
      }
      if (p.name in ps.nullable) "${p.name}: $t? = null" else "${p.name}: $t" + (ps.defaults[p.name]?.let { " = $it" } ?: "")
    }
    val questions = ps.sent.filter { isQuestion(it.type) }
    g.append("/**\n * Creates the proxy of a host `$sn`, made on the host by `$factoryName` with these arguments.")
    if (questions.isEmpty() || ps.sent.any { isSupplier(it.type) }) g.append(" A lambda is sampled: its value is sent\n * whenever it changes.")
    for (q in questions) {
      g.append("\n * `${q.name}` is asked AHEAD, for every value, when the state is made and again whenever the answer may have changed, not when the\n")
      g.append(" * user acts: let it only read and write Compose state. Do other work (a view model call, a `StateFlow`, `launch`, a request) in the\n")
      g.append(" * widget's own callback (`onDismissRequest`) or in `LaunchedEffect(state.currentValue)`.")
    }
    if (restore.isNotEmpty()) {
      g.append("\n * Process death: the host's state dies with the process, so this saves (as the guest's own saved state) the newest values the host\n * reported of ${restore.keys.joinToString { "`$it`" }}'s fields (once the state has been still: a scroll reports nothing per frame unless the\n * screen reads the field), and passes them back as those arguments after a restore. The fields read those values before the host's first report.")
    }
    for (p in ps.sent.filter { it.name in ps.nullable }) {
      g.append("\n * `${p.name}` left out (null) is not sent: the host uses Compose's own default (`${ps.nullable.getValue(p.name)}`), which the guest does not know.")
      if (p.name in restore) g.append("\n * The field it sets then reads `${prims[fqOf(p.type)]?.zero ?: "the first entry"}` until the host's first report, whatever that default is.")
    }
    for (name in ps.dropped) g.append("\n * Without Compose's `$name`: ${config.droppedArguments["${packageOf(fq)}.$factoryName#$name"]}.")
    g.append("\n */\n@Composable\npublic fun $factoryName($params): $sn {\n")
    require(follows.isEmpty() || restore.isNotEmpty()) { "moreFactories: $factoryName: a field that follows another needs a restored argument" }
    require(questions.size <= 1) { "$factoryName: a report names the entry it asked about, not the question: one asked-ahead argument" }
    val lines = perFrameLines + questions.map { "r.onAsked = ${it.name}Ahead::onAsked" }
    for (p in ps.sent.filter { isSupplier(it.type) } + questions) g.append("  val ${p.name}Latest by rememberUpdatedState(${p.name})\n")
    // A prepared navigation entry is one composition for item after item: the next item's state is a new one, as in Compose (§45.9).
    g.append("  val visit = dev.keliver.compose.foundation.LocalContentVisit.current\n")
    for (p in questions) {
      g.append("  val ${p.name}Ahead = remember(visit) { dev.keliver.compose.remote.AskedAhead(${guestEnum(askedEnum(p.type))}.entries) { ${p.name}Latest } }\n")
    }
    val startsHidden = hiddenStart(ps)
    if (restore.isNotEmpty()) g.append("  val restore = rememberSaveable(visit, saver = RemoteRestore.Saver) { RemoteRestore() }\n")
    g.append("  val remote = remember(visit) {\n    RemoteObject(RemoteObject.nextId(), $typeTag, \"$sn\", listOf(${(restore.values + settledTags).distinct().joinToString(", ")})) {\n      kotlinx.serialization.json.buildJsonObject {\n")
    for (p in ps.sent) {
      if (p in questions) {
        g.append("        ${p.name}Ahead.toWire()?.let { put(\"${p.name}\", it) }\n")
        continue
      }
      val v = when {
        isSupplier(p.type) -> "${p.name}Latest()"
        // A sheet the app starts hidden can be hidden, wherever it is now: the host makes a new state when this changes.
        p.name == "skipHiddenState" && startsHidden != null -> "(${p.name} && ${startsHidden.name}.name != \"Hidden\")"
        else -> p.name
      }
      val t = if (isSupplier(p.type)) p.type.arguments.single().type!! else p.type
      if (p.name in ps.nullable) {
        val given = "${p.name}?.let { ${encodeGuest(t, "it")} }"
        val value = if (p.name in restore) "(peek(${restore.getValue(p.name)}) ?: $given)?" else "$given?"
        g.append("        $value.let { put(\"${p.name}\", it) }\n")
        continue
      }
      val value = encodeGuest(t, v)
      // A restorable argument carries the position the guest last knew, so a host that re-creates the state starts there.
      g.append(if (p.name in restore) "        put(\"${p.name}\", peek(${restore.getValue(p.name)}) ?: $value)\n" else "        put(\"${p.name}\", $value)\n")
    }
    g.append("      }\n    }")
    // A field seeded from an `initial*` argument that is itself restored reads the restored value, as the restored field does
    // (else a DrawerState's targetValue would read the argument while its currentValue read the saved one).
    val onlySeeds = seeds.filterKeys { it !in restore.values }.mapValues { (_, param) ->
      val prm = ps.sent.first { it.name == param }
      val value = encodeGuest(prm.type, param)
      if (param in restore) "restore.saved?.get(\"$param\") ?: $value" else value
    }
    if (restore.isEmpty() && (onlySeeds.isNotEmpty() || lines.isNotEmpty())) {
      g.append(".also { r ->\n")
      for ((tag, value) in onlySeeds) g.append("      r.seed($tag, $value)\n")
      for (line in lines) g.append("      $line\n")
      g.append("    }")
    }
    if (restore.isNotEmpty()) {
      g.append(".also { r ->\n")
      for ((tag, value) in onlySeeds) g.append("      r.seed($tag, $value)\n")
      for (line in lines) g.append("      $line\n")
      for ((p, tag) in restore) {
        val prm = ps.sent.first { it.name == p }
        if (p in ps.nullable) {
          g.append("      (restore.saved?.get(\"$p\") ?: $p?.let { ${encodeGuest(prm.type, "it")} })?.let { r.seed($tag, it) }\n")
        } else {
          g.append("      r.seed($tag, restore.saved?.get(\"$p\") ?: ${encodeGuest(prm.type, p)})\n")
        }
      }
      for (line in follows) g.append("      $line\n")
      g.append("      restore.saved = null\n")
      g.append("      restore.live = {\n        kotlinx.serialization.json.buildJsonObject {\n")
      for ((p, tag) in restore) g.append("          r.peek($tag)?.let { put(\"$p\", it) }\n")
      g.append("        }\n      }\n    }")
    }
    g.append("\n  }\n  return remember(remote) { $sn(remote) }\n}\n\n")
  }

  /**
   * The enum fields a factory's `initial*` argument of the same type sets (`rememberDrawerState(initialValue)`
   * sets `currentValue`): their tags with the guest's wire value, so the field reads the argument, not the
   * enum's first entry, before the host's first report.
   */
  private fun initialSeeds(fq: String, members: List<Member>, tag: (Member) -> Int, ps: Params, factory: KmFunction?): Map<Int, String> {
    if (factory == null) return emptyMap()
    val seeds = linkedMapOf<Int, String>()
    for (m in members.filter { it.kind == Member.Kind.OBSERVED }) {
      val t = propertyType(fq, m.name)
      if (enumOf(t) == null || t.isNullable) continue
      val p = ps.sent.firstOrNull { it.name.startsWith("initial") && !it.type.isNullable && typeKey(it.type) == typeKey(t) } ?: continue
      seeds[tag(m)] = p.name
    }
    return seeds
  }

  private val hostImports = listOfNotNull(
    // A based group (SIZE_OPTIONS step 3) runs its states on its base's host runtime, public behind @RedwoodCodegenApi.
    config.base?.let { "$it.composeui.RemoteDispatcher" },
    config.base?.let { "$it.composeui.hostedRemoteState" },
    "androidx.compose.runtime.Composable",
    "dev.keliver.compose.remote.RemoteObjectWire",
    "dev.keliver.compose.remote.RemoteReport",
    "kotlinx.serialization.json.JsonElement",
    "kotlinx.serialization.json.JsonNull",
    "kotlinx.serialization.json.JsonObject",
    "kotlinx.serialization.json.JsonPrimitive",
    "kotlinx.serialization.json.booleanOrNull",
    "kotlinx.serialization.json.boolean",
    "kotlinx.serialization.json.contentOrNull",
    "kotlinx.serialization.json.double",
    "kotlinx.serialization.json.doubleOrNull",
    "kotlinx.serialization.json.float",
    "kotlinx.serialization.json.floatOrNull",
    "kotlinx.serialization.json.int",
    "kotlinx.serialization.json.intOrNull",
    "kotlinx.serialization.json.jsonPrimitive",
    "kotlinx.serialization.json.long",
    "kotlinx.serialization.json.longOrNull",
  ).joinToString("") { "import $it\n" }

  private fun hostHeader() = header(config.group) +
    "@file:Suppress(\"ktlint\", \"RedundantVisibilityModifier\", \"UNUSED_PARAMETER\", \"DEPRECATION\", \"UNCHECKED_CAST\")\n" +
    "@file:OptIn(dev.keliver.RedwoodCodegenApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)\n"

  private fun hostDispatcher(fq: String, sn: String, members: List<Member>, tag: (Member) -> Int, commands: Map<String, Pair<String, KmFunction>>): String = buildString {
    append("/** Host dispatcher for `$fq`: reads a field and runs a command on the real state, by tag. */\n")
    append("internal object ${sn}Remote : RemoteDispatcher<$fq> {\n")
    // A tag this host does not know (a newer guest's) is null: the field is ignored, the command answered with a failure.
    append("  override fun read(state: $fq, member: Int): JsonElement? = when (member) {\n")
    for (m in members.filter { it.kind == Member.Kind.OBSERVED }) {
      val json = jsonFields["$fq.${m.name}"]
      append("    ${tag(m)} -> ${if (json != null) "${json.encode}(state.${m.name})" else encodeHost(propertyType(fq, m.name), "state.${m.name}")}\n")
    }
    // A field in disguise throws before Compose has a value (`requireOffset()` before the anchors): nothing to report yet.
    for (m in members.filter { it.kind == Member.Kind.FIELD_FUNCTION }) {
      append("    ${tag(m)} -> try {\n      kotlinx.serialization.json.JsonPrimitive(state.${m.name}())\n    } catch (e: IllegalStateException) {\n      null\n    }\n")
    }
    val written = members.filter { it.kind == Member.Kind.HAND }.map { it to writtenMembers.getValue(fq).getValue(it.key) }
    for ((m, h) in written) h.read?.let { append("    ${tag(m)} -> ${withTags(it, m, members, tag)}\n") }
    append("    else -> null\n  }\n\n")
    // §45.9: a JSON field is encoded only when it is sent; while the state moves, its Compose object says that it changed.
    val jsonMembers = members.filter { it.kind == Member.Kind.OBSERVED && jsonFields.containsKey("$fq.${it.name}") }
    if (jsonMembers.isNotEmpty()) {
      append("  override fun changeKey(state: $fq, member: Int): Any? = when (member) {\n")
      for (m in jsonMembers) append("    ${tag(m)} -> state.${m.name}\n")
      append("    else -> read(state, member)\n  }\n\n")
    }
    // MS4-51b slice 2a (design §37.1): the per-frame members, typed, for a form the host evaluates each frame (no JSON; the
    // Float is boxed on the JVM by the function types it passes through). NaN where Compose has no value yet; the form then
    // draws its fallback. Only a class with such members registers in the root's registry (`hasPerFrameMembers`).
    val perFrameMembers = perFrame[fq].orEmpty().keys.map { k -> members.first { it.key == k } }
    if (perFrameMembers.isNotEmpty()) {
      append("  override val hasPerFrameMembers: Boolean get() = true\n\n")
      append("  override fun readFloat(state: $fq, member: Int): Float = when (member) {\n")
      for (m in perFrameMembers) {
        if (m.kind == Member.Kind.FIELD_FUNCTION) {
          append("    ${tag(m)} -> try {\n      state.${m.name}()\n    } catch (e: IllegalStateException) {\n      Float.NaN\n    }\n")
        } else {
          append("    ${tag(m)} -> state.${m.name}\n")
        }
      }
      append("    else -> Float.NaN\n  }\n\n")
    }
    val enumArguments = members.any { m ->
      when (m.kind) {
        Member.Kind.SETTER -> propertyType(fq, m.name).let { enumOf(it) != null || formOf(it) != null }
        Member.Kind.AWAITED, Member.Kind.UNAWAITED -> {
          val (owner, f) = commands.getValue(m.key)
          paramsOf(packageOf(owner), owner.removePrefix(packageOf(owner) + "."), f.name, f.valueParameters, false).sent.any { enumOf(it.type) != null || formOf(it.type) != null }
        }
        else -> false
      }
    }
    val branchIndent = if (enumArguments) "      " else "    "
    append(
      if (enumArguments) {
        "  override suspend fun invoke(state: $fq, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? {\n    return when (member) {\n"
      } else {
        "  override suspend fun invoke(state: $fq, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = when (member) {\n"
      },
    )
    for (m in members.filter { it.kind == Member.Kind.SETTER }) {
      val t = propertyType(fq, m.name)
      val decoded = decodeHost(t, "args.getValue(\"value\")")
      val value = HOST_SETTER_LIMITS["$fq.${m.name}"]?.let { "($decoded)$it" } ?: decoded
      append("${branchIndent}${tag(m)} -> {\n$branchIndent  state.${m.name} = $value\n$branchIndent  JsonNull\n$branchIndent}\n")
    }
    for (m in members.filter { it.kind == Member.Kind.AWAITED || it.kind == Member.Kind.UNAWAITED }) {
      val (owner, f) = commands.getValue(m.key)
      val ps = paramsOf(packageOf(owner), owner.removePrefix(packageOf(owner) + "."), f.name, f.valueParameters, false)
      fun callWith(sent: List<KmValueParameter>, optionalValue: Map<String, String>) =
        "state.${f.name}(" + sent.joinToString(", ") { p -> "${p.name} = ${optionalValue[p.name] ?: decodeHost(p.type, "args.getValue(\"${p.name}\")")}" } + ")"
      // An optional argument (`enumDefaultCommands`, `optionalArguments`) the guest left out or an older bundle did not send: the call is made without it, so Compose's default
      // stands. One such argument per command; a name the host does not know is reported and fails the command like any other.
      val call = if (ps.optional.isEmpty()) {
        callWith(ps.sent, emptyMap())
      } else {
        require(ps.optional.size == 1) { "${m.key}: more than one optional argument" }
        val o = ps.sent.first { it.name == ps.optional.single() }
        val decoded = if (isFloatSpec(o.type)) "dev.keliver.compose.core.composeui.floatSpecOrNull(it)" else decodeHost(o.type, "it")
        val read = "args[\"${o.name}\"]?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.let { $decoded }"
        "run {\n$branchIndent    val ${o.name}Sent = $read\n$branchIndent    if (${o.name}Sent == null) ${callWith(ps.sent.filter { it !== o }, emptyMap())} else ${callWith(ps.sent, mapOf(o.name to "${o.name}Sent"))}\n$branchIndent  }"
      }
      val unit = fqOf(f.returnType) == "kotlin.Unit"
      append("${branchIndent}${tag(m)} -> ${if (unit) "{\n$branchIndent  $call\n$branchIndent  JsonNull\n$branchIndent}" else encodeHost(f.returnType, call)}\n")
    }
    for ((m, h) in written) h.invoke?.let { append("$branchIndent${tag(m)} -> ${withTags(it, m, members, tag)}\n") }
    if (enumArguments) {
      append("      else -> null\n    }\n  }\n}\n")
    } else {
      append("    else -> null\n  }\n}\n")
    }
  }

  /** A factory argument read from the guest's `init`, never throwing: a missing or mistyped one is the factory's default. */
  private fun decodeInit(t: KmType, j: String, default: String?, orNull: Boolean = t.isNullable): String {
    require(formOf(t) == null) { "a factory argument of type ${shortType(t)}: list its class in handWrittenFactories" }
    if (enumOf(t) != null) {
      // Host side: the Compose enum itself, by name, else its first entry (an argument the guest did not send).
      val fq = fqOf(t)!!
      val read = "($j as? JsonPrimitive)?.contentOrNull?.let { n -> $fq.entries.firstOrNull { it.name == n } }"
      // PR #408 H1: a copied default (`SwipeToDismissBoxValue.Settled`, `enumDefaultFactories`) is the fallback for a missing or unknown
      // name (an older guest sends none), not the first entry (`StartToEnd`: the box would start dismissed).
      val fallback = default?.takeIf { it.substringBeforeLast('.') == simple(fq) }?.let { "$fq.${it.substringAfterLast('.')}" } ?: "$fq.entries.first()"
      return if (orNull) read else "$read ?: $fallback"
    }
    val p = prims.getValue(fqOf(t)!!)
    val read = finiteReader(t)?.let { r -> "${r}OrNull($j)" } ?: "($j as? JsonPrimitive)?.${p.read}"
    return if (orNull) read else "$read ?: ${default?.takeIf { it != "null" } ?: p.zero}"
  }

  /** The creator's name inside `GeneratedRemoteObjects`: `host` + the class's simple name (unique: see [generate]); Emit.hostLocal builds the same name. */
  private fun creatorName(sn: String) = "host$sn"

  /** The visibility keyword of the registry's members: explicit in a public (based group's) registry. */
  private val vis get() = if (config.base != null) "public " else ""

  /**
   * A state factory's argument kept in the range Compose accepts (it throws while composing, and a released host cannot be
   * patched). By parameter name: these are Compose's own. The date pickers' factories are hand-written and keep their own dates.
   */
  private fun inRange(name: String, value: String): String = when (name) {
    "steps" -> "dev.keliver.compose.core.composeui.limitedSteps($value)"
    "initialPage", "initialItem", "initialFirstVisibleItemIndex", "initialFirstVisibleItemScrollOffset", "pageCount", "itemCount" ->
      "($value).coerceAtLeast(0)"
    "initialPageOffsetFraction" -> "($value).coerceIn(-0.5f, 0.5f)"
    // As the setter's (`HOST_SETTER_LIMITS`): Compose throws on the next scroll for a limit above 0.
    "initialHeightOffsetLimit" -> "($value).coerceAtMost(0f)"
    "initialHour" -> "($value).coerceIn(0, 23)"
    "initialMinute" -> "($value).coerceIn(0, 59)"
    // The factory takes no `valueRange` over the wire, so a range slider state's is Compose's default, 0..1.
    "activeRangeStart", "activeRangeEnd" -> "($value).coerceIn(0f, 1f)"
    else -> value
  }

  private fun hostFactory(fq: String, sn: String, typeTag: Int, factoryName: String, ps: Params, ctor: Boolean, pkg: String, byHand: Boolean, jsonTags: List<Int>, more: List<MoreFactory>): String {
    val head = "  /** The real `$fq` for [wire] (class tag $typeTag), or null when [wire] is another class. */\n" +
      "  @Composable\n  ${vis}fun ${creatorName(sn)}(wire: RemoteObjectWire, report: (RemoteReport) -> Unit): $fq? {\n    if (wire.type != $typeTag) return null\n    return "
    // Design §32.1: the runtime makes the state for the first widget that takes the guest's, and gives that one to every other.
    val hosted = hostedCall(fq, sn, jsonTags)
    if (ctor) return head + "$hosted {\n      androidx.compose.runtime.remember { $fq() }\n    }\n  }\n\n"
    // `init` reads the guest's newest arguments, whichever widget brought them: what a state follows later (`selectableDates`).
    if (byHand) return head + "$hosted { init ->\n      rememberHost$sn(wire, init)\n    }\n  }\n\n"
    // A lambda reads the guest's newest `init` (`pageCount`), whichever widget brought it; the rest is where the state starts.
    val init = if ((more.map { it.params } + ps).any { f -> f.sent.any { isSupplier(it.type) } }) " init ->" else ""
    if (ps.nullable.isNotEmpty() || more.any { it.params.nullable.isNotEmpty() }) {
      val o = ps.sent.singleOrNull { it.name in ps.nullable }
      require(o != null && more.isEmpty() && inRange(o.name, "") == "") { "optionalArguments: $factoryName: one argument, not kept in a range, and no moreFactories" }
      // Decided once: after the host's first report the guest's `init` has the argument, and the other call would be a second state.
      return head + "$hosted {$init\n      val ${o.name}Sent = androidx.compose.runtime.remember { ${decodeInit(o.type, "wire.init[\"${o.name}\"]", null, orNull = true)} }\n" +
        "      if (${o.name}Sent == null) {\n        $pkg.$factoryName(\n            ${hostArguments(ps, ps.sent - o)}\n        )\n      } else {\n" +
        "        $pkg.$factoryName(\n            ${hostArguments(ps, ps.sent - o)},\n            ${o.name} = ${o.name}Sent\n        )\n      }\n    }\n  }\n\n"
    }
    if (more.isNotEmpty()) {
      // Which of Compose's functions made the guest's state is which arguments it sent; a state keeps the ones it was made with.
      val calls = more.joinToString("") { f ->
        "if (\"${f.mark}\" in wire.init) {\n        $pkg.${f.function.name}(\n            ${hostArguments(f.params)}\n        )\n      } else "
      }
      return head + "$hosted {$init\n      $calls{\n        $pkg.$factoryName(\n            ${hostArguments(ps)}\n        )\n      }\n    }\n  }\n\n"
    }
    return head + "$hosted {$init\n      $pkg.$factoryName(\n            ${hostArguments(ps)}\n      )\n    }\n  }\n\n"
  }

  /** The argument that can start a state `Hidden` (a sheet's `initialValue`). */
  private fun hiddenStart(ps: Params) =
    ps.sent.firstOrNull { it.name == "initialValue" && enumOf(it.type)?.kmEnumEntries?.any { e -> e.name == "Hidden" } == true }

  /** The arguments of the host's call of a factory, each read from the guest's `init`. */
  private fun hostArguments(ps: Params, sent: List<KmValueParameter> = ps.sent): String {
    // A range slider state's end is not before its start.
    val rangeStart = ps.sent.firstOrNull { it.name == "activeRangeStart" }
      ?.let { inRange(it.name, decodeInit(it.type, "wire.init[\"${it.name}\"]", ps.defaults[it.name])) }
    // A sheet that starts hidden can be hidden: Compose refuses the pair while composing (`skipHiddenState`'s default is true).
    val hidden = hiddenStart(ps)
    return sent.joinToString(",\n            ") { p ->
      if (isQuestion(p.type)) {
        // Of the lambda's receiver (`HostedStateScope`): the state outlives the widget that made it, and so do the answers.
        "${p.name} = rememberAskedAhead(\"${p.name}\")"
      } else if (isSupplier(p.type)) {
        val t = p.type.arguments.single().type!!
        "${p.name} = { ${inRange(p.name, decodeInit(t, "init()[\"${p.name}\"]", null))} }"
      } else {
        val kept = inRange(p.name, decodeInit(p.type, "wire.init[\"${p.name}\"]", ps.defaults[p.name]))
        val legal = when {
          p.name == "activeRangeEnd" && rangeStart != null -> "maxOf($kept, $rangeStart)"
          p.name == "skipHiddenState" && hidden != null -> "($kept) && (wire.init[\"${hidden.name}\"] as? JsonPrimitive)?.contentOrNull != \"Hidden\""
          else -> kept
        }
        "${p.name} = $legal"
      }
    }
  }

  /**
   * A state that scrolls says where it starts (`reportStart`): two states that take turns in one place can leave the guest with a
   * late report of the one before, and the first report puts it right. The overload with `reportStart` is core's own.
   */
  private fun hostedCall(fq: String, sn: String, jsonTags: List<Int>): String = when {
    jsonTags.isNotEmpty() -> "hostedRemoteState(wire, ${sn}Remote, report, reportStart = true, compareBy = compareLayout(${jsonTags.single()}))"
    config.base == null && "androidx.compose.foundation.gestures.ScrollableState" in index.allSupertypes(fq) ->
      "hostedRemoteState(wire, ${sn}Remote, report, reportStart = true)"
    else -> "hostedRemoteState(wire, ${sn}Remote, report)"
  }
}

/**
 * A remote state's setter whose value Compose takes and throws on later, where nothing catches it, keyed `<class>.<property>`:
 * the expression appended to the decoded value keeps it in range. `TopAppBarState.heightOffset`'s setter coerces into
 * `heightOffsetLimit..0`, which throws for a limit above 0 (only a faulty guest sends one).
 */
internal val HOST_SETTER_LIMITS: Map<String, String> = mapOf(
  "androidx.compose.material3.TopAppBarState.heightOffsetLimit" to ".coerceAtMost(0f)",
)

private fun peekedFloat(field: String) = "(remote.peek({tag:$field})?.jsonPrimitive?.floatOrNull ?: 0f)"

/**
 * What a property Compose computes from other fields reads before the host's first report of it, by `<class>.<property>`: Compose's
 * formula over what the guest has (seeded, restored or just set). A limit above 0, which the host keeps at 0, counts as 0.
 */
internal val BEFORE_THE_FIRST_REPORT: Map<String, String> = mapOf(
  "androidx.compose.material3.TopAppBarState.collapsedFraction" to
    "${peekedFloat("heightOffsetLimit")}.let { limit -> if (limit < 0f) ${peekedFloat("heightOffset")} / limit else 0f }",
  "androidx.compose.material3.TopAppBarState.overlappedFraction" to
    "${peekedFloat("heightOffsetLimit")}.let { limit -> if (limit < 0f) 1 - (limit - ${peekedFloat("contentOffset")}).coerceIn(limit, 0f) / limit else 0f }",
  "androidx.compose.material3.DrawerState.isOpen" to "(remote.peek({tag:currentValue})?.jsonPrimitive?.contentOrNull == \"Open\")",
  "androidx.compose.material3.DrawerState.isClosed" to "(remote.peek({tag:currentValue})?.jsonPrimitive?.contentOrNull != \"Open\")",
)
