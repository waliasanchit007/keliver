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
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

fun loadConfig(file: File): Config {
  val o = Json.parseToJsonElement(file.readText()).jsonObject
  fun strings(key: String) = o[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
  return Config(
    group = o.getValue("group").jsonPrimitive.content,
    schemaPackage = o.getValue("schemaPackage").jsonPrimitive.content,
    schemaName = o.getValue("schemaName").jsonPrimitive.content,
    dependencies = o["dependencies"]?.jsonArray?.map {
      it.jsonObject.getValue("tag").jsonPrimitive.int to it.jsonObject.getValue("type").jsonPrimitive.content
    }.orEmpty(),
    declarations = strings("declarations"),
    errors = o["errors"]?.jsonArray?.map {
      it.jsonObject.getValue("spec").jsonPrimitive.content to it.jsonObject.getValue("message").jsonPrimitive.content
    }.orEmpty(),
    typeMessages = o["typeMessages"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    icons = strings("icons"),
    extras = strings("extras"),
    animated = strings("animated"),
    extraModifiers = strings("extraModifiers"),
    scrollContainers = strings("scrollContainers"),
    notWindows = strings("notWindows"),
    windows = strings("windows"),
    contentBack = strings("contentBack"),
    base = o["base"]?.jsonPrimitive?.content,
    sharedRuntime = o["sharedRuntime"]?.jsonPrimitive?.boolean ?: false,
    frameRules = o["frameRules"]?.jsonObject?.let(::loadFrameRules),
    drawingLayers = o["drawingLayers"]?.jsonObject?.let(::loadDrawingLayers),
    includePackages = strings("includePackages"),
    factoryOnly = strings("factoryOnly"),
    stubMessages = o["stubMessages"]?.jsonArray?.map {
      val m = it.jsonObject
      StubMessage(
        match = m["match"]?.jsonArray?.map { s -> s.jsonPrimitive.content }.orEmpty(),
        types = m["types"]?.jsonArray?.map { s -> s.jsonPrimitive.content }.orEmpty(),
        message = m.getValue("message").jsonPrimitive.content,
        kind = m["kind"]?.jsonPrimitive?.content ?: "curated",
      ).also { s -> require(s.match.isNotEmpty() || s.types.isNotEmpty()) { "stubMessages: an entry needs match or types: ${s.message}" } }
    }.orEmpty(),
    extraStubs = o["extraStubs"]?.jsonArray?.map {
      val e = it.jsonObject
      ExtraStub(
        name = e.getValue("name").jsonPrimitive.content,
        kind = e["kind"]?.jsonPrimitive?.content ?: "fun",
        params = e["params"]?.jsonArray?.map { s -> s.jsonPrimitive.content }.orEmpty(),
        message = e.getValue("message").jsonPrimitive.content,
      )
    }.orEmpty(),
    remoteObjects = strings("remoteObjects"),
    handWrittenRemoteObjects = strings("handWrittenRemoteObjects"),
    handWrittenFactories = strings("handWrittenFactories"),
    jsonFields = strings("jsonFields"),
    objectSupertypes = strings("objectSupertypes"),
    dropParams = strings("dropParams"),
    hostConstants = o["hostConstants"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    carriedParams = strings("carriedParams"),
    themeTokenDefaults = strings("themeTokenDefaults"),
    defaultOverrides = strings("defaultOverrides"),
    sameDefaults = o["sameDefaults"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    changedDefaults = changedDefaultsOf(o),
    unspecifiedDefaults = strings("unspecifiedDefaults"),
    enumDefaultFactories = strings("enumDefaultFactories"),
    askedAheadArguments = strings("askedAheadArguments"),
    moreFactories = strings("moreFactories"),
    stateHolders = strings("stateHolders"),
    handWrittenMembers = o["handWrittenMembers"]?.jsonArray?.map {
      val e = it.jsonObject
      fun text(name: String) = e[name]?.jsonPrimitive?.content
      HandWrittenMember(e.getValue("class").jsonPrimitive.content, e.getValue("key").jsonPrimitive.content, e.getValue("type").jsonPrimitive.content, text("guest"), text("read"), text("invoke"))
    }.orEmpty(),
    extraConstants = strings("extraConstants"),
    enumDefaultCommands = strings("enumDefaultCommands"),
    optionalArguments = strings("optionalArguments"),
    droppedArguments = o["droppedArguments"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    eventEnums = strings("eventEnums"),
    eventValues = o["eventValues"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    reconcileStringValue = strings("reconcileStringValue"),
    callRecordTypes = strings("callRecordTypes"),
    guestDefaultsOwners = strings("guestDefaultsOwners"),
    ownScopes = strings("ownScopes"),
    perFrameBindings = o["perFrameBindings"]?.jsonPrimitive?.boolean ?: false,
    listFields = o["listFields"]?.jsonPrimitive?.boolean ?: false,
    windowInsets = o["windowInsets"]?.jsonPrimitive?.boolean ?: false,
    interactionSources = o["interactionSources"]?.jsonPrimitive?.boolean ?: false,
    perFrameFields = strings("perFrameFields"),
    moved = o["moved"]?.jsonArray?.map {
      val m = it.jsonObject
      val to = m.getValue("to").jsonPrimitive.content
      when {
        "widget" in m -> MovedDecl("widget", m.getValue("widget").jsonPrimitive.content, to)
        "remote" in m -> MovedDecl("remote object", m.getValue("remote").jsonPrimitive.content, to)
        else -> error("moved: an entry names a widget or a remote object: $m")
      }
    }.orEmpty(),
    factoriesOf = strings("factoriesOf"),
    guestFileSuffix = o["guestFileSuffix"]?.jsonPrimitive?.content.orEmpty(),
    publicConverters = strings("publicConverters"),
    corpus = o["corpus"] != null,
    corpusExempt = o["corpus"]?.jsonObject?.get("exempt")?.jsonArray?.map {
      it.jsonObject.getValue("spec").jsonPrimitive.content to it.jsonObject.getValue("reason").jsonPrimitive.content
    }.orEmpty(),
    guestComputedDefaults = strings("guestComputedDefaults"),
    extraFactories = strings("extraFactories"),
    handWrittenFunctions = strings("handWrittenFunctions"),
    scopeWrappers = o["scopeWrappers"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    corpusCoveredBy = o["corpus"]?.jsonObject?.get("coveredBy")?.jsonArray?.map {
      val e = it.jsonObject
      CorpusCoveredBy(
        e.getValue("spec").jsonPrimitive.content,
        e.getValue("by").jsonPrimitive.content,
        e.getValue("samples").jsonArray.map { s -> s.jsonPrimitive.content },
      )
    }.orEmpty(),
    corpusHandSamples = o["corpus"]?.jsonObject?.get("handSamples")?.jsonArray?.map {
      val e = it.jsonObject
      CorpusHandSample(
        e.getValue("id").jsonPrimitive.content,
        e.getValue("api").jsonPrimitive.content,
        e.getValue("imports").jsonArray.map { s -> s.jsonPrimitive.content },
        e.getValue("body").jsonArray.joinToString("\n  ") { s -> s.jsonPrimitive.content },
        e.getValue("notes").jsonPrimitive.content,
      )
    }.orEmpty(),
  ).also { c ->
    val notDefaults = c.extraFactories.filterNot { Regex("""[\w.]+\.\w+Defaults\.\w+""").matches(it) }
    require(notDefaults.isEmpty()) { "extraFactories: each entry is <package>.<Owner>Defaults.<function>: $notDefaults" }
    // MS4-17b (§31): a guest-computed member is one the generator knows, written by the values owner.
    val unknownComputed = c.guestComputedDefaults.filter { it !in GuestComputedDefaults.known }
    require(unknownComputed.isEmpty()) { "guestComputedDefaults: not known to the generator (GuestComputedDefaults.kt): $unknownComputed" }
    require(c.base == null || c.guestComputedDefaults.isEmpty()) { "${c.group}: guestComputedDefaults is the values owner's (a group without a base)" }
    val unknownCovered = c.corpusCoveredBy.map { it.spec }.filter { it !in c.declarations }
    require(unknownCovered.isEmpty()) { "corpus.coveredBy: not in declarations: $unknownCovered" }
    val coveredAndExempt = c.corpusCoveredBy.map { it.spec }.filter { s -> c.corpusExempt.any { it.first == s } }
    require(coveredAndExempt.isEmpty()) { "corpus: both coveredBy and exempt: $coveredAndExempt" }
    require(c.corpusCoveredBy.all { it.samples.isNotEmpty() }) { "corpus.coveredBy: an entry names no sample" }
    // MS4-17 (L3): keys that name something must name something that exists, or the entry is silently ignored.
    for (e in c.dropParams) {
      val spec = e.substringBeforeLast('#')
      val param = e.substringAfterLast('#')
      // A widget entry names its declaration (with the parameter list); a `*Defaults` factory entry is `pkg.Owner.name`.
      if (spec.endsWith(")")) {
        require(spec in c.declarations) { "dropParams: not in declarations: $e" }
        val names = spec.substringAfter('(').removeSuffix(")").split(',').map { it.substringBefore(':') }
        require(param in names) { "dropParams: '$param' is not a parameter of $spec" }
      }
    }
    for (e in c.carriedParams) {
      val spec = e.substringBeforeLast('#')
      require(spec in c.declarations) { "carriedParams: not in declarations: $e" }
      val names = spec.substringAfter('(').removeSuffix(")").split(',').map { it.substringBefore(':') }
      require(e.substringAfterLast('#') in names) { "carriedParams: '${e.substringAfterLast('#')}' is not a parameter of $spec" }
      require(CARRIER in names) { "carriedParams: $spec has no '$CARRIER' to carry it" }
    }
    val reconcileUnknown = c.reconcileStringValue.filter { it !in c.declarations }
    require(reconcileUnknown.isEmpty()) { "reconcileStringValue: not in declarations: $reconcileUnknown" }
    for (spec in c.reconcileStringValue) {
      require(TypeMap.reconciledParam(spec) != null) { "reconcileStringValue: $spec needs value and onValueChange (or query and onQueryChange)" }
    }
    val unknownHandWritten = c.handWrittenRemoteObjects.filter { it !in KNOWN_HAND_WRITTEN_REMOTE }
    require(unknownHandWritten.isEmpty()) {
      "handWrittenRemoteObjects: no handWrittenRemoteHost branch for $unknownHandWritten (known: $KNOWN_HAND_WRITTEN_REMOTE)"
    }
    val strayFactories = c.handWrittenFactories - c.remoteObjects.map { it.substringBefore('|').substringBefore('#') }.toSet()
    require(strayFactories.isEmpty()) { "handWrittenFactories: not in remoteObjects: $strayFactories" }
    val remoteClasses = c.remoteObjects.map { it.substringBefore('|').substringBefore('#') }.toSet()
    val strayMore = c.moreFactories.filter { it.substringBefore('|').substringBefore('#') !in remoteClasses - c.handWrittenFactories.toSet() }
    require(strayMore.isEmpty()) { "moreFactories: no remote object with a generated factory: $strayMore" }
    for (m in c.handWrittenMembers) {
      require(m.owner in remoteClasses) { "handWrittenMembers: ${m.owner} is not one of remoteObjects" }
      require(m.read == null || m.invoke == null) { "handWrittenMembers: ${m.owner}.${m.key} is either read or invoked" }
      require(!m.guestOnly || m.guest != null) { "handWrittenMembers: ${m.owner}.${m.key} has no text" }
    }
    for (h in c.stateHolders.map(StateHolder::parse)) {
      require(h.crossing.type in remoteClasses) { "stateHolders: ${h.fq}: its first part ${h.crossing.type} is not one of remoteObjects" }
    }
    // MS4-17d: the renderer's replay helper (`replayAs`) is the core runtime's; since MS4-17h (§40) it is public for generated code,
    // so a group with a base may list call-record types (its scoped modifiers and `*Defaults` factories take them).
    require(c.base == null || c.guestDefaultsOwners.isEmpty()) { "${c.group}: guestDefaultsOwners is the values owner's (a group without a base)" }
    // MS4-51b: the host's evaluator (rememberHostPerFrame*) is core's runtime, internal to it.
    require(c.base == null || !c.perFrameBindings) { "${c.group}: a group with a base has no perFrameBindings" }
    require(c.base == null || c.handWrittenRemoteObjects.isEmpty()) {
      "${c.group}: a group with a base has widgets only; it may not have handWrittenRemoteObjects"
    }
    // A based group's remote objects (SIZE_OPTIONS step 3) get their own registry in the group's own host
    // package, on the base's RemoteHost; only the group's own widgets may take them.
    require(c.moved.none { it.to == c.group }) { "${c.group}: moved to itself" }
    // A declaration that moved is no longer this group's: listing it still would give it a fresh tag here and have two groups declare it.
    val stillHere = c.moved.filter { m ->
      if (m.kind == "widget") m.id in c.declarations else c.remoteObjects.any { it.substringBefore('|').substringBefore('#') == m.id }
    }
    require(stillHere.isEmpty()) { "${c.group}: moved but still listed in declarations or remoteObjects: ${stillHere.map { it.id }}" }
    // MS4-18 (design §29): `factoriesOf` names another group's widgets; one of this group's own, or a moved one (whose
    // defaults are already resolved), listed there too is a mistake, and only the values owner (no base) writes factories.
    require(c.base == null || c.factoriesOf.isEmpty()) {
      "${c.group}: factoriesOf is the values owner's (a group without a base); a group with a base names the owner's factories"
    }
    val ownOrMoved = c.factoriesOf.filter { s -> s in c.declarations || c.moved.any { it.kind == "widget" && it.id == s } }
    require(ownOrMoved.isEmpty()) { "${c.group}: factoriesOf lists its own or a moved widget: $ownOrMoved" }
    val twice = c.factoriesOf.groupBy { it }.filter { it.value.size > 1 }.keys
    require(twice.isEmpty()) { "${c.group}: factoriesOf lists a widget twice: $twice" }
    val unknown = c.animated.filter { it !in c.declarations }
    require(unknown.isEmpty()) { "animated: not in declarations: $unknown" }
    val unknownScroll = c.scrollContainers.filter { it !in c.declarations }
    require(unknownScroll.isEmpty()) { "scrollContainers: not in declarations: $unknownScroll" }
    val unknownNotWindows = c.notWindows.filter { it !in c.declarations }
    require(unknownNotWindows.isEmpty()) { "notWindows: not in declarations: $unknownNotWindows" }
    val unknownWindows = c.windows.filter { it !in c.declarations }
    require(unknownWindows.isEmpty()) { "windows: not in declarations: $unknownWindows" }
    require(c.windows.intersect(c.notWindows.toSet()).isEmpty()) { "a declaration is in both windows and notWindows" }
    val unknownContentBack = c.contentBack.filter { it !in c.declarations }
    require(unknownContentBack.isEmpty()) { "contentBack: not in declarations: $unknownContentBack" }
    require(c.windows.intersect(c.contentBack.toSet()).isEmpty()) { "a declaration is in both windows and contentBack" }
    if (c.base != null) {
      // A based group's renderers use its base's runtime; anything that runtime would have to
      // dispatch to this group's own code (modifiers, extras, icons) is not supported yet.
      val own = listOfNotNull(
        "extras".takeIf { c.extras.isNotEmpty() },
        "extraModifiers".takeIf { c.extraModifiers.isNotEmpty() },
        "icons".takeIf { c.icons.isNotEmpty() },
        "animated".takeIf { c.animated.isNotEmpty() },
        "scrollContainers".takeIf { c.scrollContainers.isNotEmpty() },
      )
      require(own.isEmpty()) { "${c.group}: a group with a base (${c.base}) has widgets only; it may not have $own" }
      require(!c.sharedRuntime) { "${c.group}: a group with a base cannot share a runtime of its own" }
    }
  }
}

/**
 * NF5 B4c: the generated renderer reveals a prepared screen from a click only in a group that lists `RevealsPrepared` in its
 * `extraModifiers` (core). A marked widget of any other group (its `Modifier.revealsPrepared(kind)` travels, the host reads it from
 * no one) never reveals, silently. This is the note the generator prints for such a group when its renderer has a click to ask
 * about; null when the group has the hook or has no click.
 */
fun revealHookNote(group: String, extraModifiers: List<String>, host: Map<String, String>): String? {
  if ("RevealsPrepared" in extraModifiers) return null
  val clicks = host.values.sumOf { text -> Regex("""p_onClick as|\.clickable\(""").findAll(text).count() }
  if (clicks == 0) return null
  return "  note: group $group has $clicks click handlers and no reveal hook (RevealsPrepared is not in its extraModifiers): " +
    "a widget of this group marked Modifier.revealsPrepared never reveals"
}

/** Everything one generation writes: relative path under an output root → text. */
class Output(
  val schema: Map<String, String>,
  val guest: Map<String, String>,
  val host: Map<String, String>,
  val values: Map<String, String>,
  val editor: String,
  val lock: Lock,
  /** ED0: the editor canvas's interpreter (portal-compose-render), relative path → text. */
  val editorRender: Map<String, String> = emptyMap(),
  /** MS4-07: the error stubs written into the guest for included packages (counts by class), for the report. */
  val errorStubs: List<ErrorStubs.Stub> = emptyList(),
  /** The generic stubs not written, and why (no guest receiver type; the standard library has the name). */
  val skippedStubs: List<String> = emptyList(),
  /** MS4-43 (G2): the remote objects' guest proxies and host dispatchers (`GeneratedRemote.kt`), and what each class got. */
  val remoteGuest: Map<String, String> = emptyMap(),
  val remoteHost: Map<String, String> = emptyMap(),
  val remoteClasses: List<RemoteObjectEmitter.ClassReport> = emptyList(),
  /** MS4-05a: the same-source corpus (guest and native copies) and the coverage report, when the config asks for one. */
  val corpus: CorpusEmitter.Result? = null,
  /** MS4-45c: the `*Defaults` constants left out because their type does not cross (`Owner.name: reason`). */
  val excludedConstants: List<String> = emptyList(),
  /** rv-417 M2: the swept constants whose Compose `@Deprecated` WARNING the guest carries (`Owner.name: message`). */
  val carriedDeprecations: List<String> = emptyList(),
  /** U67 (open half): a new wire field of an existing entry whose generated property has no default ([newWireFieldsWithoutDefault]). */
  val wireDefaultProblems: List<String> = emptyList(),
)

/** The corpus's file, in the guest and native sample folders (MS4-05a). */
const val CORPUS_FILE = "GeneratedCorpus.kt"

/**
 * The folders of `--sibling-guest` (separated by the path separator). Every one must exist: a missing folder would be skipped
 * by the scan and silently bring back the duplicate stubs the option exists to prevent.
 */
fun siblingRoots(value: String): List<File> = value.split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File).onEach {
  require(it.isDirectory) { "--sibling-guest: $it is not a directory (a group that writes into this guest package must have its guest module)" }
}

/** A group's corpus file: core's is [CORPUS_FILE]; a group that shares core's sample folders has its own (`GeneratedCorpusPickers.kt`, from its `guestFileSuffix`). */
fun corpusFile(config: Config) = "GeneratedCorpus${config.guestFileSuffix}.kt"

private val FACTORY_MADE_CLASS = Regex("""^public class (\w+)\(call: dev\.keliver\.compose\.wire\.DefaultsCall\) : dev\.keliver\.compose\.wire\.DefaultsValue\(call\)""", RegexOption.MULTILINE)

/** The Compose types whose mirrors the base's values (`GeneratedDefaults.kt` under [roots]) make from a factory call (design §29). */
fun baseFactoryMadeTypes(roots: List<File>): Set<String> = roots.flatMap { root ->
  root.walk().filter { it.name == GENERATED_DEFAULTS }.flatMap { f ->
    val pkg = Regex("""^package ([\w.]+)""", RegexOption.MULTILINE).find(f.readText())?.groupValues?.get(1).orEmpty()
    if (!pkg.startsWith("dev.keliver.compose.")) return@flatMap emptySequence()
    val composePkg = "androidx." + pkg.removePrefix("dev.keliver.")
    FACTORY_MADE_CLASS.findAll(f.readText()).map { "$composePkg.${it.groupValues[1]}" }
  }.toList()
}.toSet()

private val ERROR_STUB_CLASS = Regex("""^@dev\.keliver\.compose\.KeliverErrorStub\npublic (?:class|object|interface) (\w+)""", RegexOption.MULTILINE)

private val ERROR_STUB_FUNCTION = Regex("""^@dev\.keliver\.compose\.KeliverErrorStub\npublic fun (\w+)\(""", RegexOption.MULTILINE)

/** The base's error-stub classes under [roots] (mirror package → names): a based group's signature names none of them (design §29). */
fun baseErrorStubClasses(roots: List<File>): Map<String, Set<String>> = errorStubNames(roots, ERROR_STUB_CLASS)

/** The base's error-stub functions, its constructor stubs (`TextFieldColors`, §60) with them: a based group writes none of these again. */
fun baseErrorStubFunctions(roots: List<File>): Map<String, Set<String>> = errorStubNames(roots, ERROR_STUB_FUNCTION)

private fun errorStubNames(roots: List<File>, stub: Regex): Map<String, Set<String>> {
  val out = mutableMapOf<String, MutableSet<String>>()
  for (root in roots) {
    for (f in root.walk().filter { it.isFile && it.name.endsWith(".kt") }) {
      val text = f.readText()
      val pkg = Regex("""^package ([\w.]+)""", RegexOption.MULTILINE).find(text)?.groupValues?.get(1) ?: continue
      stub.findAll(text).forEach { out.getOrPut(pkg) { mutableSetOf() } += it.groupValues[1] }
    }
  }
  return out
}

/**
 * The members each `objectSupertypes` owner gets from its hand-written supertype, read from the supertype's file under [roots]:
 * `TopAppBarDefaults` has `enterAlwaysScrollBehavior`, so it needs no error stub of that name ([DefaultsMirror.describeRest]).
 */
fun supertypeMembers(config: Config, roots: List<File>): Map<String, Set<String>> = config.objectSupertypes.filter { ':' in it }.associate { entry ->
  val (owner, supertype) = entry.split(':', limit = 2)
  val declaration = Regex("""^public (?:interface|abstract class|open class) ${supertype.substringAfterLast('.')}\b[\s\S]*?^\}""", RegexOption.MULTILINE)
  val body = roots.asSequence().flatMap { root -> root.walk().filter { it.isFile && it.extension == "kt" } }
    .firstNotNullOfOrNull { declaration.find(it.readText())?.value }.orEmpty() // none: a run without the guest's sources (a test)
  owner to Regex("""^ {2}public (?:fun|val) (\w+)""", RegexOption.MULTILINE).findAll(body).map { it.groupValues[1] }.toSet()
}

/** The file a group's remote objects are generated into, in its guest and host modules (MS4-43, G2). */
const val REMOTE_FILE = "GeneratedRemote.kt"

/**
 * The classes `handWrittenRemoteHost` (core-composeui's FoundationRemote.kt) has a branch for. A config entry
 * outside this set would make the renderer cast a null to the class and crash the host at render (MS4-17, L3):
 * add the branch and the name together.
 */
val KNOWN_HAND_WRITTEN_REMOTE: Set<String> = setOf(
  "androidx.compose.foundation.text.input.TextFieldState",
  // MS4-47 slice 2 (§41): a scroll behaviour carries its state's wire, so the app bar draws with the behaviour over the guest's state.
  "androidx.compose.material3.TopAppBarScrollBehavior",
)

/** The package of the editor canvas's generated interpreter (ED0, docs/ED0_SPIKE.md). */
const val EDITOR_RENDER_PACKAGE = "dev.keliver.portal.compose.render"

fun generate(
  config: Config,
  oldLock: Lock,
  classpath: List<File>,
  sources: List<File>,
  factoryOwner: Lock? = null,
  /** MS4-07: the guest module's source roots (for names it declares by hand), and the values module's. */
  guestRoots: List<File> = emptyList(),
  /** The guest source roots of the other groups that write into this group's guest packages (`--sibling-guest`). */
  siblingGuestRoots: List<File> = emptyList(),
  valuesRoots: List<File> = emptyList(),
  /** MS4-17d: the call-record mirrors' guest root (keliver-compose-calls), whose `GeneratedCallAliases.kt` name the widget API's call-record types. */
  callsRoots: List<File> = emptyList(),
  /** MS4-18 (design §29): a based group's base guest source roots (`--base-guest`), whose scopes and placeholder types it uses; null to write its own. */
  baseGuestRoots: List<File>? = null,
): Output {
  val api = ApiReader(classpath)
  val src = SourceReader(sources)
  TypeMap.callRecord.clear()
  TypeMap.callRecord += config.callRecordTypes
  // Each call-record type's widget-API name must exist (the values' alias, or a class written by hand), or the stubs would not compile.
  val aliased = scanDeclaredNames(callsRoots, emptySet())
  val unaliased = config.callRecordTypes.filter { it !in ADOPTED_GUEST_TYPES }.filter { fq -> fq.substringAfterLast('.') !in aliased[mirrorPackage(packageOf(fq))].orEmpty() }
  require(unaliased.isEmpty()) { "callRecordTypes: no widgetAliases entry in values.json (GeneratedCallAliases.kt under --calls-guest) for $unaliased" }
  // A widget parameter of a remote object's class is bound to its widget (MS4-43).
  TypeMap.remoteState.clear()
  TypeMap.remoteState += config.remoteObjects.map { it.substringBefore('|').substringBefore('#') }
  TypeMap.eventEnums.clear()
  TypeMap.eventEnums += config.eventEnums
  TypeMap.eventValues.clear()
  TypeMap.eventValues += config.eventValues
  TypeMap.perFrameEnabled = config.perFrameBindings
  TypeMap.windowInsetsEnabled = config.windowInsets
  TypeMap.droppedParams.clear()
  TypeMap.droppedParams += config.dropParams
  TypeMap.hostConstants.clear()
  TypeMap.hostConstants += config.hostConstants
  TypeMap.carriedParams.clear()
  TypeMap.carriedParams += config.carriedParams
  TypeMap.reportsInteraction = "Interaction" in config.extraModifiers || config.interactionSources
  TypeMap.reconciled.clear()
  TypeMap.reconciled += config.reconcileStringValue.associateWith { TypeMap.reconciledParam(it)!! }
  TypeMap.handWrittenRemote.clear()
  TypeMap.handWrittenRemote += config.handWrittenRemoteObjects
  TypeMap.remoteState += config.handWrittenRemoteObjects
  TypeMap.stateHolders.clear()
  TypeMap.stateHolders += config.stateHolders.map(StateHolder::parse).associateBy { it.fq }
  TypeMap.remoteState += TypeMap.stateHolders.keys
  // MS4-18 (design §29): a based group knows its base's factory-made types (`TextFieldColors`, which only core's own
  // widgets resolve), so a factory overload that takes one (`DatePickerDefaults.colors(…, dateTextFieldColors)`) is the
  // same plan, with the same wire, as the owner's, and the group's corpus can sample it.
  if (config.base != null && baseGuestRoots != null) TypeMap.opaque += baseFactoryMadeTypes(baseGuestRoots)
  val decls = config.declarations.map { api.find(it).also(src::complete) }
  val errorDecls = config.errors.map { (spec, message) -> api.find(spec).also(src::complete) to message }
  // MS4-18 remainder (§32): a composable member of an object that the config generates as a widget is no `*Defaults` member to mirror.
  val defaults = DefaultsMirror(
    api,
    src,
    classpath,
    config.typeMessages,
    decls.filter { it.objectOwner != null }.map { "${it.objectOwnerFq}.${it.name}" }.toSet(),
    config.themeTokenDefaults.toSet(),
  )
  decls.forEach(defaults::qualifyOwnerMembers)
  // A widget's `themeTokenDefaults` entries: their design-token defaults become public theme values (§32).
  for (d in decls) defaults.applyThemeTokens(d) { p -> "${d.spec}#${p.name}" }
  // §46: a `WindowInsets` parameter's default is a composable of the host (`TopAppBarDefaults.windowInsets`): the guest's default is the
  // host-default marker (sent as null), the host's own is Compose's text, evaluated in the renderer's composition.
  for (d in decls.filter { config.windowInsets }) {
    for (p in d.params) {
      if (p.type.fq == TypeMap.WINDOW_INSETS && !p.type.nullable && p.hasDefault && p.defaultText != null && p.hostDefaultText == null) {
        // The `*Defaults` member it names (`TopAppBarDefaults.windowInsets`) is a value a screen can write too: registered here,
        // because the scan of the default texts below sees the marker.
        defaults.resolve(p.defaultText!!, d.imports, d.pkg)
        p.hostDefaultText = p.defaultText
        p.defaultText = TypeMap.WINDOW_INSETS_DEFAULT
      } else if (d.kind == DeclKind.WIDGET && TypeMap.isInsetsLambda(p.type) && p.hasDefault && p.defaultText != null && p.hostDefaultText == null) {
        // The host's default is Compose's lambda; `insetsDefault` types it as the composable one the elvis needs.
        defaults.resolve(p.defaultText!!, d.imports, d.pkg)
        p.hostDefaultText = "dev.keliver.compose.core.composeui.insetsDefault(${p.defaultText})"
        p.defaultText = TypeMap.WINDOW_INSETS_LAMBDA_DEFAULT
      }
    }
  }
  // MS4-50 (§35): a default replaced by text the guest can write (an entry that matched nothing is the config's mistake).
  val appliedOverrides = mutableSetOf<String>()
  for (d in decls) {
    for (p in d.params) {
      val entry = config.defaultOverrides.firstOrNull { it.startsWith("${d.spec}#${p.name}=") } ?: continue
      appliedOverrides += entry
      val o = parseDefaultOverride(entry.substringAfter('='))
      p.defaultText = o.guest
      p.hostDefaultText = o.host
      p.hostOmitsDefault = o.hostOmits
      d.imports = d.imports + o.imports.associate { it.substringAfterLast('.') to it }
    }
  }
  require(appliedOverrides.size == config.defaultOverrides.size) { "defaultOverrides: no parameter matches ${config.defaultOverrides - appliedOverrides}" }
  // Every *Defaults member a configured default names (this also registers the factory-made types),
  // then what those factories' own defaults name.
  for (d in decls) for (p in d.params) p.defaultText?.let { defaults.resolve(it, d.imports, d.pkg) }
  for (d in decls) splitHostOnlyDefaults(d, defaults)
  // A widget this group gave to another (`moved`), or another group's widget it writes the factories of (`factoriesOf`,
  // design §29), still has its `*Defaults` factories generated here: the group that owns the values (core) writes every
  // factory's guest stub and host replay, and the other group only names them.
  val othersWidgets = (config.moved.filter { it.kind == "widget" }.map { it.id } + config.factoriesOf).map { api.find(it).also(src::complete) }
  for (d in othersWidgets) for (p in d.params) p.defaultText?.let { defaults.resolve(it, d.imports, d.pkg) }
  // MS4-17b (design §31): factories no default names, the only makers of a required parameter's type (TooltipBox's
  // `positionProvider`), as if a default called them with no arguments.
  for (f in config.extraFactories) {
    val owner = f.substringBeforeLast('.')
    val resolved = defaults.resolve("${owner.substringAfterLast('.')}.${f.substringAfterLast('.')}()", emptyMap(), packageOf(owner))
    require(resolved.singleOrNull() is DefaultsMirror.Member.Factory) { "extraFactories: $f is not a factory callable with no arguments: $resolved" }
  }
  for (c in config.extraConstants) {
    val owner = c.substringBeforeLast('.')
    val resolved = defaults.resolve("${owner.substringAfterLast('.')}.${c.substringAfterLast('.')}", emptyMap(), packageOf(owner))
    require(resolved.singleOrNull() is DefaultsMirror.Member.Reference) { "extraConstants: $c is not a colour or shape the host reads by name: $resolved" }
  }
  repeat(2) {
    for (f in defaults.all.filterIsInstance<DefaultsMirror.Member.Factory>().toList()) {
      for (o in f.overloads) for (p in o.params) p.defaultText?.let { defaults.resolve(it, o.imports, o.pkg) }
    }
  }
  // MS4-45c (design §39): the rest of each mirrored object's public constants (`SwitchDefaults.IconSize`).
  defaults.mirrorConstants()
  // Their factory-made types are taken by the other group's renderers, so those types' converters are public.
  val madeTypes = defaults.all.filterIsInstance<DefaultsMirror.Member.Factory>().flatMap { f -> f.overloads.map { it.returns.fq } }.toSet()
  config.publicConverterTypes = othersWidgets.flatMap { d -> d.params.map { it.type.fq } }.filter { it in madeTypes }.toSet()
  // A hidden overload needs its visible successor configured: say which overloads Compose has now.
  val orphans = decls.filter { it.isHidden && successorOf(it, decls) == null }.map { d ->
    val visible = api.overloadSpecs(d.pkg, d.owner, d.name).filter { spec ->
      runCatching { api.find(spec).also(src::complete) }.getOrNull()?.isHidden == false
    }
    "${d.spec}: hidden in this Compose (${d.deprecationMessage ?: "deprecated, HIDDEN"}). Add its visible successor to " +
      "${config.group}.json (keep this line: old guests still send its tag). Visible overloads now:\n    " + visible.joinToString("\n    ")
  }
  if (orphans.isNotEmpty()) error(orphans.joinToString("\n"))
  // An app's components group (no marker) records no defaults: the app owns both sides (LockEntry.defaults).
  val lock = LockBuilder(oldLock, factoryOwner, config.sameDefaults, recordsDefaults = config.composeGroupMarker, changedDefaults = config.changedDefaults)
  for (m in config.moved) lock.move(m.kind, if (m.kind == "widget") api.find(m.id).key else m.id, m.to)
  val plans = plan(config, decls, lock, defaults) + errorDecls.map { (d, message) -> Plan.ErrorStub(d, classify(d), "Keliver: $message") }
  val factories = planFactories(config, defaults, lock)
  // A `themeTokenDefaults` entry that rewrote nothing names nothing (a typo that would silently leave the parameter to the host).
  val unusedThemeTokens = config.themeTokenDefaults.filter { it !in defaults.appliedThemeTokens }
  require(unusedThemeTokens.isEmpty()) { "themeTokenDefaults: no parameter with a default matches $unusedThemeTokens" }
  if (config.base != null) {
    // The base's applier and converters serve this group's renderers; its modifiers and `*Defaults`
    // factories would need the base to dispatch to this group (Q1's cross-group dispatch), so not yet.
    // MS4-17h (design §40): except the scoped modifiers of a scope the group declares itself (`ownScopes`), which the base's
    // `applyScoped` reaches through the handler the group's factory registers (`ScopedModifiers`).
    val modifiers = plans.filterIsInstance<Plan.Generated>().filter { it.decl.kind != DeclKind.WIDGET }
      .filterNot { it.decl.kind == DeclKind.SCOPED_MODIFIER && "${it.decl.pkg}.${it.decl.owner}" in config.ownScopes }.map { it.decl.spec }
    require(modifiers.isEmpty()) { "${config.group}: a group with a base has widgets only; it declares modifiers $modifiers (the scoped modifiers of its own scopes are the one exception, design §40)" }
    // MS4-17d: the IME-action bindings' host factories (`rememberHostKeyboardActions`) are core's, internal to it.
    val bound = plans.filterIsInstance<Plan.Generated>().flatMap { p -> p.params.filter { it.kind == ParamKind.VALUE && it.param.type.fq in TypeMap.actionBinding }.map { "${p.decl.spec}#${it.param.name}" } }
    require(bound.isEmpty()) { "${config.group}: a group with a base cannot take IME-action bindings (design §30): $bound" }
    // Factories the values owner's lock already has (`--factories-lock`) are only named: their stubs and replay are
    // the owner's (SIZE_OPTIONS step 3: TimeInput's `TimePickerDefaults.colors`). One it does not have would need a group of its own.
    val made = factories.filter { it.error == null && (factoryOwner == null || it.decl.key !in factoryOwner.factories) }
      .map { "${it.decl.owner}.${it.decl.name}" }.distinct()
    require(made.isEmpty()) {
      "${config.group}: a group with a base cannot name *Defaults factories the values owner's lock lacks: $made. List the widget " +
        "in the owner's `factoriesOf` (core.json) and generate the owner first (design §29)"
    }
  }
  FrameRuleEmitter(config, plans.filterIsInstance<Plan.Generated>()).checkExceptions()
  DrawingLayersEmitter(config, plans.filterIsInstance<Plan.Generated>()).check()
  // MS4-07: the generic error stubs read the whole Compose index, and skip names the guest already declares
  // (the hand-written files beside the generated ones, and the values this run writes).
  // MS4-18 slice 2 (rv-395 M1): a group with a base stubs the other overloads of the widgets it declares (ErrorStubs.overloadsOf).
  val wantsStubs = config.includePackages.isNotEmpty() || config.extraStubs.isNotEmpty() || config.base != null
  // Design §53: the rest of each mirrored `*Defaults` object, as described errors, in the group that stubs whole packages.
  if (config.includePackages.isNotEmpty()) {
    val provided = supertypeMembers(config, guestRoots + valuesRoots).mapValues { it.value.toMutableSet() }.toMutableMap()
    // What the guest computes itself (`SegmentedButtonDefaults.itemShape`, with the `baseShape` it needs).
    for (key in config.guestComputedDefaults) {
      GuestComputedDefaults.known.getValue(key).forEach { (name, _) -> provided.getOrPut(key.substringBeforeLast('.')) { mutableSetOf() } += name }
    }
    defaults.describeRest(provided)
  }
  val e = Emitter(config, plans, factories, defaults, api::supertypes, if (wantsStubs) GenericIndex(classpath) else null, api::dslMarker)
  val values = e.values()
  // Remote objects (G2) have their own emitter, which appends its members to the same lock.
  val remote = if (config.remoteObjects.isEmpty()) null else RemoteObjectEmitter(GenericIndex(classpath), src, config, lock, guestRoots).generate(config.remoteObjects)
  // MS4-18 remainder (§32): an event enum is read back by the guest's copy, which a remote object of the group's state fields declares.
  val undeclaredEnums = config.eventEnums.filter { fq -> remote?.guest.orEmpty().values.none { "public enum class ${fq.substringAfterLast('.')} {" in it } }
  require(undeclaredEnums.isEmpty()) { "eventEnums: no remote object of ${config.group} gives the guest a copy of $undeclaredEnums (a state field or command must name it)" }
  if (wantsStubs) {
    // The remote file is this run's output, like the values: read from it, not from a copy on disk that a first run lacks.
    val names = scanDeclaredNames(guestRoots, setOf("Generated.kt", GENERATED_DEFAULTS, REMOTE_FILE)).mapValues { it.value.toMutableSet() }.toMutableMap()
    for ((path, text) in values) if (path.substringAfterLast('/') == GENERATED_DEFAULTS) declaredNames(text, names)
    // MS4-17h (§40): the objects the guest module declares instead of the values module.
    for (o in config.guestDefaultsOwners) names.getOrPut(mirrorPackage(packageOf(o))) { mutableSetOf() }.add(o.substringAfterLast('.'))
    // MS4-17h2: the `*Defaults` objects this run writes for a member widget (`ExposedDropdownMenuDefaults.TrailingIcon`) are declared here too.
    for (p in plans) p.decl.objectOwnerFq?.let { o -> names.getOrPut(mirrorPackage(packageOf(o))) { mutableSetOf() }.add(o.substringAfterLast('.')) }
    for (text in remote?.guest.orEmpty().values) declaredNames(text, names)
    // The values module's other files (hand-written) are on disk beside it.
    for ((pkg, n) in scanDeclaredNames(valuesRoots, setOf(GENERATED_DEFAULTS))) names.getOrPut(pkg) { mutableSetOf() }.addAll(n)
    // The guest modules of the groups that write into this group's guest packages (core and the optional material3
    // groups share `dev.keliver.compose.material3`): what they declare, generated files included, is not stubbed here.
    // Their files are on disk: a group is generated after core, and a name it takes over stays taken.
    val siblingNames = scanDeclaredNames(siblingGuestRoots, emptySet())
    for ((pkg, n) in siblingNames) names.getOrPut(pkg) { mutableSetOf() }.addAll(n)
    // MS4-17d: the widget-API names the values module's aliases declare (`KeyboardOptions`, `ImeAction`).
    for ((pkg, n) in aliased) names.getOrPut(pkg) { mutableSetOf() }.addAll(n)
    e.declaredElsewhere = names
    // MS4-50: the remote objects' factories (their sent parameters are the guest function's own), so no stub twins one.
    e.remoteFactories = remote?.classes.orEmpty().flatMap { c ->
      val pkg = c.fq.substringBeforeLast('.')
      remote?.guest.orEmpty().values.flatMap { text ->
        Regex("""public fun ${c.factory}\(([^)]*)\)""").findAll(text).map { m ->
          "$pkg|${c.factory}|" + Regex("""(\w+): """).findAll(m.groupValues[1]).joinToString(",") { it.groupValues[1] }
        }.toList()
      }
    }.toSet()
    e.siblingNames = siblingNames
  }
  if (baseGuestRoots != null) {
    require(config.base != null) { "${config.group}: --base-guest is for a group with a base" }
    e.baseNames = scanDeclaredNames(baseGuestRoots, emptySet())
    e.baseErrorStubs = baseErrorStubClasses(baseGuestRoots)
    e.baseErrorStubFunctions = baseErrorStubFunctions(baseGuestRoots)
  }
  // MS4-17b (design §31): the slot scopes of the widgets this group writes the factories of are declared in its guest, so
  // the optional group's slots and scope-receiving widgets (`TooltipScope.PlainTooltip`) name them.
  e.guestOnlyScopes = config.factoriesOf.map(api::find).flatMap { d -> d.params.mapNotNull { it.type.receiver?.fq } }.distinct()
  val guest = e.guest()
  val built = lock.build()
  val corpus = if (config.corpus) CorpusEmitter(config, plans, factories, built).emit() else null
  return Output(
    mapOf(e.schema()), guest, mapOf(e.host()), values, e.editor(), built, mapOf(e.editorRender(EDITOR_RENDER_PACKAGE)),
    e.errorStubs, e.skippedStubs,
    remote?.guest.orEmpty(), remote?.host.orEmpty(), remote?.classes.orEmpty(), corpus,
    excludedConstants = defaults.excludedConstants,
    carriedDeprecations = defaults.carriedDeprecations,
    wireDefaultProblems = newWireFieldsWithoutDefault(oldLock, plans) + lock.lateSynthetic + lock.defaultsProblems +
      // Every field that joined the wire after its entry's level, against the recorded locks: only the 9 named ones are accepted.
      wireFieldsWithoutDefaultSince(built, plans).filter { late -> ACCEPTED_LATE_FIELDS.none { it in late } },
  )
}

fun main(argv: Array<String>) {
  val args = argv.toList()
  fun arg(name: String) = args[args.indexOf(name) + 1]
  val check = "--check" in args
  if ("--root" in args) {
    val run = runRoot(File(arg("--root")), File(arg("--lock")), File(arg("--out-schema")), check)
    if (run.problems.isNotEmpty()) {
      val what = if (check) "checkComposeApi failed (run :keliver-compose-generator:generateComposeApi)" else "refusing to write: the root's lock would change other than by appends"
      System.err.println("$what:\n  " + run.problems.joinToString("\n  "))
      exitProcess(1)
    }
    println(run.summary)
    return
  }
  // MS4-11: an app's own components, from the dev.keliver.app-components plugin (AppComponents.kt).
  if ("--app-components" in args) exitProcess(appComponentsMain(args))
  // MS4-34: llms.txt and the agent guide, from the groups' editor metadata (Llms.kt).
  if ("--llms" in args) exitProcess(llmsMain(argv))
  // MS4-34 slice 2a: an app group's agent page, from the dev.keliver.app-components plugin.
  if ("--app-agent-page" in args) exitProcess(appAgentPageMain(argv))
  if ("--editor-dispatcher" in args) return editorDispatcherMain(arg("--editor-dispatcher").split(',').filter { it.isNotEmpty() }, File(arg("--out-editor-render")), check)
  val problems = when {
    "--values" in args -> runValues(args).problems
    "--icons" in args -> runIcons(args)
    else -> runGroup(args)
  }
  if (problems.isNotEmpty()) {
    System.err.println(
      if (check) {
        "checkComposeApi failed (run :keliver-compose-generator:generateComposeApi):\n  " + problems.joinToString("\n  ")
      } else {
        "refusing to write: the lock would change other than by appends:\n  " + problems.joinToString("\n  ")
      },
    )
    exitProcess(1)
  }
}

/**
 * One group's generation (or, with `--check`, its staleness check): writes only that group's own files
 * and returns the problems (empty when done); never exits, so a test can drive it.
 */
fun runGroup(args: List<String>): List<String> {
  fun arg(name: String) = args[args.indexOf(name) + 1]
  val check = "--check" in args
  val config = loadConfig(File(arg("--config"))).also { it.input = if ("--input" in args) arg("--input") else null }
  val lockFile = File(arg("--lock"))
  fun readLock(file: File) = lockJson.decodeFromString(Lock.serializer(), file.readText())
  // A group with no lock yet starts a fresh one at level 1 (MS4-06: the product's locks, Q2). After
  // that, its own lock is the one appended to.
  val oldLock = if (lockFile.exists()) readLock(lockFile) else Lock(config.group)
  require(oldLock.group == config.group) { "$lockFile is group ${oldLock.group}, the config is group ${config.group}" }
  // The group that writes keliver-compose-values owns the factory tags; another group reads them.
  val factoryOwner = if ("--factories-lock" in args) readLock(File(arg("--factories-lock"))) else null
  require(factoryOwner == null || "--out-values" !in args) { "--factories-lock: only the group that owns the factory tags writes keliver-compose-values" }
  val classpath = arg("--classpath").split(File.pathSeparator).map(::File)
  val sources = arg("--sources").split(File.pathSeparator).map(::File)
  val out = generate(
    config,
    oldLock,
    classpath,
    sources,
    factoryOwner,
    guestRoots = listOf(File(arg("--out-guest"))),
    siblingGuestRoots = if ("--sibling-guest" in args) siblingRoots(arg("--sibling-guest")) else emptyList(),
    valuesRoots = if ("--out-values" in args) listOf(File(arg("--out-values"))) else emptyList(),
    callsRoots = if ("--calls-guest" in args) listOf(File(arg("--calls-guest"))) else emptyList(),
    // A based group reads its base's guest (design §29): the build passes it for every such group.
    baseGuestRoots = if (config.base == null) {
      null
    } else {
      require("--base-guest" in args) { "${config.group}: a group with a base needs --base-guest (its base's guest source root)" }
      siblingRoots(arg("--base-guest"))
    },
  )

  // A group's generation and check touch only that group's own files (MS4-41, G0). Each root names
  // the file it holds of this group's: the schema, guest and host roots are the group's own modules
  // (`Generated.kt`); the values root is the owner group's (`GeneratedDefaults.kt`, never written by
  // another group's run); the editor-render root is shared by every group, so a group owns only its
  // `GeneratedEditorRender_<Group>.kt` there (the dispatcher `Generated.kt` is the dispatcher's).
  // A group's remote objects (G2) are `GeneratedRemote.kt` beside `Generated.kt` in its guest and host roots.
  // MS4-23 (design §33.2): core's hand-written extras have a lock of their own, kept here from the schema's API file
  // (`--extras-api`, keliver-api.xml), whose level is the `extras` key; its constants go beside core's ComposeApi.
  val extras = if ("--extras-lock" in args) {
    val extrasLockFile = File(arg("--extras-lock"))
    val oldExtras = if (extrasLockFile.exists()) lockJson.decodeFromString(ExtrasLock.serializer(), extrasLockFile.readText()) else null
    // U67: defaults are read from the schema SOURCES (`--extras-source`, a directory), as keliver-api.xml carries none.
    val (lock, problems) = updateExtrasLock(
      oldExtras,
      readApiExtras(File(arg("--extras-api"))),
      config.extras,
      config.extraModifiers,
      readExtraDefaults(File(arg("--extras-source"))),
      readExtraShapes(File(arg("--extras-source"))),
    )
    Triple(extrasLockFile, lock, problems)
  } else {
    null
  }
  // MS4-23 (design §33): a group the root lists (`--root-config`) gets its ComposeApi constants, at its tag there.
  val composeApi = composeApiFiles(config, out.lock.level, if ("--root-config" in args) File(arg("--root-config")) else null, extras?.second?.level)
  class GroupRoot(val root: File, val files: Map<String, String>, val ownFileNames: Set<String>)
  val roots = listOf(
    GroupRoot(File(arg("--out-schema")), out.schema, setOf("Generated.kt")),
    GroupRoot(File(arg("--out-guest")), out.guest + out.remoteGuest + composeApi.guest, setOf("Generated${config.guestFileSuffix}.kt", "GeneratedRemote${config.guestFileSuffix}.kt")),
    GroupRoot(File(arg("--out-host")), out.host + out.remoteHost + composeApi.host, setOf("Generated.kt", REMOTE_FILE)),
  ) + (if ("--out-values" in args) listOf(GroupRoot(File(arg("--out-values")), out.values, setOf(GENERATED_DEFAULTS))) else emptyList()) +
    (if ("--out-editor-render" in args) listOf(GroupRoot(File(arg("--out-editor-render")), out.editorRender, setOf(editorRenderFile(config.group)))) else emptyList())
  val expected = buildMap {
    for (r in roots) for ((path, text) in r.files) put(File(r.root, path), text)
    put(File(arg("--out-editor")), out.editor)
    // MS4-05a: the corpus's two copies (written beside the hand-written samples) and its coverage report.
    out.corpus?.let { c ->
      if ("--out-samples" in args) {
        put(File(arg("--out-samples"), "guest/${corpusFile(config)}"), c.guest)
        put(File(arg("--out-samples"), "native/${corpusFile(config)}"), c.native)
      }
      if ("--out-corpus-report" in args) put(File(arg("--out-corpus-report")), c.report)
    }
    put(lockFile, lockJson.encodeToString(Lock.serializer(), out.lock) + "\n")
    extras?.let { (file, lock, _) -> put(file, lockJson.encodeToString(ExtrasLock.serializer(), lock) + "\n") }
  }
  // One of this group's own files the generator no longer writes is stale; nothing else is looked at.
  val stale = roots.flatMap { r -> r.root.walk().filter { it.name in r.ownFileNames }.toList() }
    .filter { it !in expected }

  val problems = (checkAppendOnly(oldLock, out.lock) + out.wireDefaultProblems + extras?.third.orEmpty()).toMutableList()
  if (check) {
    for ((file, text) in expected) if (!file.exists() || file.readText() != text) problems += "$file is out of date"
    stale.forEach { problems += "$it is stale" }
    if (problems.isEmpty()) println("checkComposeApi: up to date (group ${config.group}, level ${out.lock.level})")
  } else if (problems.isEmpty()) {
    stale.forEach { it.delete() }
    for ((file, text) in expected) {
      file.parentFile.mkdirs()
      file.writeText(text)
    }
    println("generated group ${config.group}: level ${out.lock.level}, ${out.lock.widgets.size} widgets, ${out.lock.modifiers.size} modifiers")
    revealHookNote(config.group, config.extraModifiers, out.host)?.let { println(it) }
    if (out.excludedConstants.isNotEmpty()) println("  *Defaults constants not mirrored (${out.excludedConstants.size}):\n    " + out.excludedConstants.joinToString("\n    "))
    if (out.carriedDeprecations.isNotEmpty()) println("  *Defaults constants Compose deprecates, carried as warnings (${out.carriedDeprecations.size}):\n    " + out.carriedDeprecations.joinToString("\n    "))
    if (out.errorStubs.isNotEmpty()) println("  error stubs: ${stubCounts(out.errorStubs)}; ${out.skippedStubs.size} skipped (no guest receiver type, or a standard-library name)")
  }
  return problems
}

/** A group's ComposeApi files (MS4-23), relative to its guest and host roots; empty for a group the root does not list. */
class ComposeApiFiles(val guest: Map<String, String>, val host: Map<String, String>)

/**
 * The ComposeApi constants of [config]'s group at [level] (design §33): keyed by the group's tag in [rootConfig] (the
 * product's `root.json`). None without a root config, or when the root does not list the group (the prototype). With
 * [extrasLevel] (core's run, design §33.2) each file also holds the extras lock's `ExtrasApi`.
 */
fun composeApiFiles(config: Config, level: Int, rootConfig: File?, extrasLevel: Int? = null): ComposeApiFiles {
  val tag = rootConfig?.let { ComposeApiEmit.tagIn(it, "${config.schemaPackage}.${config.schemaName}") }
    ?: return ComposeApiFiles(emptyMap(), emptyMap())
  val what = "group ${config.group} (${config.group}.lock.json)"
  val pkg = config.schemaPackage
  val guest = ComposeApiEmit.guest(header(config.group), "${ComposeApiEmit.dir(pkg)}/api/Generated${config.guestFileSuffix}.kt", "$pkg.api", what, "$tag", level)
  val host = ComposeApiEmit.host(header(config.group), "${ComposeApiEmit.dir(pkg)}/composeui/api/Generated.kt", "$pkg.composeui.api", what, "$tag", level)
  return ComposeApiFiles(
    mapOf(guest.first to guest.second + extrasLevel?.let(ComposeApiEmit::guestExtras).orEmpty()),
    mapOf(host.first to host.second + extrasLevel?.let(ComposeApiEmit::hostExtras).orEmpty()),
  )
}

/** What the dispatcher's check reports: its own text, and any group interpreter in the shared root that no listed group writes. */
fun editorDispatcherProblems(groups: List<String>, outRender: File, dispatcher: File, text: String): List<String> {
  val problems = mutableListOf<String>()
  if (!dispatcher.exists() || dispatcher.readText() != text) problems += "$dispatcher is out of date"
  val listed = groups.map(::editorRenderFile).toSet()
  val dir = File(outRender, EDITOR_RENDER_PACKAGE.replace('.', '/'))
  dir.listFiles { f -> f.name.startsWith("GeneratedEditorRender_") && f.name.endsWith(".kt") && f.name !in listed }
    ?.sortedBy { it.name }?.forEach { problems += "$it is stale (no listed group writes it)" }
  return problems
}

private val editorKey = Regex("""^\s+"([^"]+#\d+)" ->""", RegexOption.MULTILINE)

/** Keys (`<guest fq>#<tag>` or `<name>#<tag>`) that more than one listed group's interpreter answers. */
fun editorRenderDuplicateKeys(groups: List<String>, dir: File): List<String> {
  val owners = linkedMapOf<String, MutableList<String>>()
  for (g in groups) {
    val f = File(dir, editorRenderFile(g))
    if (!f.exists()) continue
    for (key in editorKey.findAll(f.readText()).map { it.groupValues[1] }.toSet()) owners.getOrPut(key) { mutableListOf() } += g
  }
  return owners.filter { it.value.size > 1 }.map { "${it.key}: ${it.value.joinToString()}" }
}

/** `--editor-dispatcher <group,group> --out-editor-render <dir> [--check]`: writes (or checks) the editor interpreter's dispatcher. */
fun editorDispatcherMain(groups: List<String>, outRender: File, check: Boolean) {
  val (path, text) = editorDispatcher(groups, EDITOR_RENDER_PACKAGE)
  val file = File(outRender, path)
  val duplicates = editorRenderDuplicateKeys(groups, File(outRender, EDITOR_RENDER_PACKAGE.replace('.', '/')))
  if (duplicates.isNotEmpty()) {
    System.err.println("the editor dispatcher cannot tell these apart (a key two groups both answer; the first would win silently):\n  " + duplicates.joinToString("\n  "))
    exitProcess(1)
  }
  if (check) {
    val problems = editorDispatcherProblems(groups, outRender, file, text)
    if (problems.isNotEmpty()) {
      System.err.println("checkComposeApi failed (run :keliver-compose-generator:generateComposeApiEditorRender):\n  " + problems.joinToString("\n  "))
      exitProcess(1)
    }
    println("checkComposeApi: up to date (editor dispatcher over ${groups.joinToString()})")
  } else {
    file.parentFile.mkdirs()
    file.writeText(text)
    println("generated editor dispatcher over ${groups.joinToString()}")
  }
}

/** A `defaultOverrides` entry's text after the `=`: the guest's default, the optional host's (`;host:`) and the imports (`;import:`). */
data class DefaultOverride(val guest: String, val host: String?, val imports: List<String>, val hostOmits: Boolean = false)

/** The `;host:` text that says the host leaves the argument out of its call when the guest sent none (U86). */
const val HOST_OMITS = "omit"

/** Splits at `;host:` and `;import:` in any order (MS4-17f, design §30.3): the first part is the guest's default. */
fun parseDefaultOverride(text: String): DefaultOverride {
  val parts = text.split(Regex(";(?=host:|import:)"))
  val host = parts.drop(1).firstOrNull { it.startsWith("host:") }?.removePrefix("host:")?.ifEmpty { null }
  return DefaultOverride(
    guest = parts.first(),
    host = host.takeIf { it != HOST_OMITS },
    imports = parts.drop(1).filter { it.startsWith("import:") }.map { it.removePrefix("import:") },
    hostOmits = host == HOST_OMITS,
  )
}
