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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * MS4-34 (docs/MS4_PLAN.md): `llms.txt` and the agent guide, written from the catalog.
 *
 * The input is the checked-in editor metadata of each group (MS4-10: every widget and modifier an author
 * may write, with its parameters' kinds, defaults as text, slots, KDoc and opt-ins; an app group writes
 * the same format, MS4-11) and, for what is NOT supported, each group's config (its curated stub messages).
 * Nothing here reads Compose, so the generation is a pure function of checked-in files: deterministic
 * (sorted, no timestamps) and cheap enough for `check`.
 *
 * Outputs, relative to the output root: `llms.txt` (the llmstxt.org shape: title, summary, linked
 * sections), `docs/AGENT_GUIDE.md` (how to write a screen, the groups, the worked screen) and one
 * reference page per group under `docs/agent/`.
 */

/** One group of the catalog the guide documents. */
class LlmsGroup(
  /** The group's name, also its page's file name (`docs/agent/<name>.md`). */
  val name: String,
  val title: String,
  val summary: String,
  /** `widgets` (an editor metadata file), `icons` (an allowlist) or `values` (the call records). */
  val kind: String,
  /** An optional group is a separate dependency; the opt-in text names it. Core and values are not optional. */
  val optional: Boolean,
  /** The Maven artifacts to depend on (guest side), `dev.keliver:<name>`. */
  val artifacts: List<String>,
  /** The editor metadata (widgets and modifiers, or values). Null for icons. */
  val editor: JsonObject?,
  /** The group's generator config, for the stub messages. Null when the group has none. */
  val config: JsonObject?,
  /** The icons' names (an icons group). */
  val icons: List<String>,
  /** The public declarations of the hand-written value mirrors (a `mirrors` group). */
  val mirrors: List<MirrorDecl> = emptyList(),
  /** The modifiers and functions a screen calls that are written by hand, so the editor metadata has none of them (`Modifier.draggable`). */
  val handWritten: List<HandWritten> = emptyList(),
  /** State types documented though no parameter names one (`FocusManager`, which `LocalFocusManager.current` gives). */
  val stateTypes: List<String> = emptyList(),
  /** Mirrors whose properties are listed by name (`Typography`, `ColorScheme`). */
  val propertiesOf: Set<String> = emptySet(),
  /** What a state's members do not say by their types (the pickers' `…Millis` are UTC), by type name. */
  val stateNotes: Map<String, String> = emptyMap(),
  /** A hand-written paragraph of the group's page (where a picture may come from). */
  val note: String = "",
  /** A hand-written sentence after a value mirror's line, by type name. */
  val mirrorNotes: Map<String, String> = emptyMap(),
)

/** One public top-level declaration of the value mirrors: `Color` in `dev.keliver.compose.ui.graphics`. */
class MirrorDecl(val pkg: String, val kind: String, val name: String)

/** Everything one generation reads, already loaded. */
class LlmsInput(
  val title: String,
  val summary: String,
  val groups: List<LlmsGroup>,
  /** The worked screen's Kotlin source (a compiled file, so it cannot rot unnoticed). */
  val workedScreen: String,
  /** Extra imports of the worked screen that are values and not found in the mirrors (the mirrors' own are checked too). */
  val workedScreenValueImports: Set<String> = emptySet(),
  /**
   * Where a link to a document that lives only in the repository points: absolute, pinned to a release tag, so it does
   * not 404 in an adopter's app that carries a copy of these files. Empty: the links stay relative.
   */
  val repoDocsBase: String = "",
  /** An app of plain composable screens with navigation and data (compiled, like [workedScreen]); empty: the guide has none. */
  val appExample: String = "",
  /** The test of [appExample], the guide's "Test a screen" example. */
  val appTestExample: String = "",
  /** The opt-in that keeps covered screens composed (compiled); empty: the guide names no code for it. */
  val retentionExample: String = "",
  /** The guest libraries' public declarations (llms.json's `stateSources`): the state objects and the mirrors' constants. */
  val guestApi: GuestApi = GuestApi.empty,
)

private val json = Json { ignoreUnknownKeys = true }

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.textAt(key: String): String? = str(key)

internal fun JsonObject.objectsAt(key: String): List<JsonObject> = objs(key)

private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())

private fun JsonObject.objs(key: String): List<JsonObject> = arr(key).map { it.jsonObject }

/**
 * Loads `llms.json`: the title, the summary, the groups (each naming its editor metadata and config,
 * relative to this file) and the worked screen. The worked screen is read from between the markers
 * `// region keliver-agent-guide-screen` and `// endregion` of the file `workedScreen` names.
 */
fun loadLlmsInput(configFile: File): LlmsInput {
  val dir = configFile.absoluteFile.parentFile
  val o = json.parseToJsonElement(configFile.readText()).jsonObject
  fun file(path: String) = File(dir, path).normalize()
  val groups = o.objs("groups").map { g ->
    val kind = g.str("kind") ?: "widgets"
    val editorFile = g.str("editor")?.let(::file)
    val configPath = g.str("config")?.let(::file)
    val iconsFile = g.str("iconsConfig")?.let(::file)
    val sourceRoots = g.arr("sources").map { file(it.jsonPrimitive.content) }
    val defaultsRoots = g.arr("defaultsSources").map { file(it.jsonPrimitive.content) }
    require(editorFile == null || editorFile.isFile) { "${configFile.name}: ${g.str("name")}: editor metadata $editorFile does not exist" }
    require((sourceRoots + defaultsRoots).all { it.exists() }) {
      "${configFile.name}: ${g.str("name")}: a source root does not exist: ${sourceRoots + defaultsRoots}"
    }
    LlmsGroup(
      name = g.getValue("name").jsonPrimitive.content,
      title = g.getValue("title").jsonPrimitive.content,
      summary = g.getValue("summary").jsonPrimitive.content,
      kind = kind,
      optional = g.bool("optional"),
      artifacts = g.arr("artifacts").map { it.jsonPrimitive.content },
      editor = editorFile?.let { json.parseToJsonElement(it.readText()).jsonObject },
      config = configPath?.takeIf { it.isFile }?.let { json.parseToJsonElement(it.readText()).jsonObject },
      icons = iconsFile?.let { f -> json.parseToJsonElement(f.readText()).jsonObject.arr("icons").map { it.jsonPrimitive.content } } ?: emptyList(),
      mirrors = sourceRoots.flatMap { scanMirrors(it) } + defaultsRoots.flatMap { scanMirrors(it, defaultsOnly = true) },
      handWritten = g.arr("handWrittenSources").flatMap { scanHandWritten(file(it.jsonPrimitive.content)) },
      stateTypes = g.arr("stateTypes").map { it.jsonPrimitive.content },
      propertiesOf = g.arr("propertiesOf").map { it.jsonPrimitive.content }.toSet(),
      stateNotes = g["stateNotes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
      note = g.str("note").orEmpty(),
      mirrorNotes = g["mirrorNotes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    )
  }
  val stateRoots = o.arr("stateSources").map { file(it.jsonPrimitive.content) }
  require(stateRoots.all { it.isDirectory }) { "${configFile.name}: a state source root does not exist: $stateRoots" }
  val screenSource = file(o.getValue("workedScreen").jsonPrimitive.content).readText()
  return LlmsInput(
    title = o.getValue("title").jsonPrimitive.content,
    summary = o.getValue("summary").jsonPrimitive.content,
    groups = groups,
    workedScreen = workedScreenRegion(screenSource),
    workedScreenValueImports = o.arr("workedScreenValueImports").map { it.jsonPrimitive.content }.toSet(),
    repoDocsBase = o.str("repoDocsBase").orEmpty().trimEnd('/'),
    appExample = o.str("appExample")?.let { workedScreenRegion(file(it).readText()) }.orEmpty(),
    appTestExample = o.str("appTestExample")?.let { workedScreenRegion(file(it).readText(), isTest = true) }.orEmpty(),
    retentionExample = o.str("appRetentionExample")?.let { workedScreenRegion(file(it).readText()) }.orEmpty(),
    guestApi = readGuestApi(stateRoots),
  )
}

private val declaration = Regex(
  "^(?:@\\w+(?:\\([^)]*\\))?\\s+)*public\\s+(?:(?:value|data|sealed|enum|annotation|abstract|open|inline|operator|infix|const|suspend|fun)\\s+)*?" +
    "(class|interface|object|typealias|fun(?!\\s+interface\\b)|val|var)\\s+(?:<[^>]*>\\s*)?([A-Za-z_][\\w.]*)",
)

/**
 * The annotation that marks a declaration as the generated API's own (not for a screen). Only the marker itself counts:
 * `@OptIn(KeliverGeneratedApi::class)` on a public mirror (`IntOffset`, `PaddingValues`) uses the marker and stays listed.
 */
internal val internalMarker = Regex("@(?:RedwoodCodegenApi|KeliverGeneratedApi|KeliverErrorStub|dev\\.keliver\\.compose\\.KeliverErrorStub)\\b")

/** Packages of the value mirrors that are wire plumbing, not something a screen writes. */
private val plumbingPackages = setOf("wire", "remote", "perframe")

/**
 * The public top-level declarations of the hand-written mirrors (`Color`, `Int.dp`, `Arrangement`, `MaterialTheme`, ...),
 * by package: what a screen imports besides the widgets. Read from the sources, so the page cannot drift from them. Wire
 * plumbing (the `wire`, `remote` and `perframe` packages, codecs, the generated-API entry points) is left out.
 *
 * Wire tag tables are plumbing too, by a rule on the name: an object ending in `Members` (a table of wire tags:
 * `TopAppBarScrollBehaviorMembers`, `TextFieldStateMembers`). A screen writes none. Generated error stubs
 * (`@KeliverErrorStub`: a call fails with a message) are hidden like the other generated-API markers.
 *
 * [defaultsOnly] reads a root of GENERATED sources (the core guest library, where `TopAppBarDefaults` lives since #433): there
 * only an `object` named `*Defaults` is listed, not the widget functions and types around it.
 */
internal fun scanMirrors(root: File, defaultsOnly: Boolean = false): List<MirrorDecl> {
  val out = sortedMapOf<String, MirrorDecl>()
  // A source root is a directory, or one file (a mirror that lives beside generated code, like `InlineTextContent`).
  val files = if (root.isFile) listOf(root) else root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.sortedBy { it.path }.toList()
  for (f in files) {
    var pkg = ""
    var hidden = false
    for (line in f.readLines()) {
      when {
        line.startsWith("package ") -> pkg = line.removePrefix("package ").trim()
        line.startsWith("@") && !line.contains("public ") -> {
          // An annotation on its own line applies to the next declaration.
          if (internalMarker.containsMatchIn(line)) hidden = true
        }
        line.isNotEmpty() && !line[0].isWhitespace() -> {
          val m = declaration.find(line)
          if (m != null && pkg.isNotEmpty() && !hidden && !internalMarker.containsMatchIn(line)) {
            val (kind, name) = m.destructured
            val leaf = pkg.substringAfterLast('.')
            val plumbing = leaf in plumbingPackages || pkg == "dev.keliver.compose" || name.endsWith("Codec") || name.endsWith("Refs") ||
              name.endsWith("Reference") || name.endsWith("Members") || name.startsWith("Generated") ||
              // The wire's own: `ScrollStateWire`, `StyleWireCheck`, `HapticCodes`.
              name.endsWith("Wire") || name.substringBeforeLast('.').endsWith("Wire") || name.endsWith("WireCheck") || name.endsWith("Codes")
            val wanted = !defaultsOnly || (kind == "object" && name.endsWith("Defaults"))
            if (!plumbing && wanted) out["$pkg|$kind|$name"] = MirrorDecl(pkg, kind, name)
          }
          if (!line.startsWith("@")) hidden = false
        }
      }
    }
  }
  return out.values.toList()
}

private const val REGION_START = "// region keliver-agent-guide-screen"
private const val REGION_END = "// endregion"

/** The text between the region markers, trimmed. [isTest] keeps the `kotlin.test` imports. */
fun workedScreenRegion(source: String, isTest: Boolean = false): String {
  val start = source.indexOf(REGION_START)
  require(start >= 0) { "the worked screen's file has no `$REGION_START` marker" }
  val from = source.indexOf('\n', start) + 1
  val end = source.indexOf(REGION_END, from)
  require(end >= 0) { "the worked screen's file has no `$REGION_END` marker after the start marker" }
  // The test's own imports sit in the same import block (ktlint keeps one sorted block) but are not the screen's.
  return source.substring(from, end).lines().filter { isTest || !it.startsWith("import kotlin.test.") }.joinToString("\n").trim('\n')
}

/** What one `--llms` run found. */
class LlmsRun(val problems: List<String>, val summary: String)

/** The file name → text of every file the guide writes (paths relative to the output root, `/`-separated). */
fun llmsFiles(input: LlmsInput, baseUrl: String? = null): Map<String, String> {
  val files = sortedMapOf<String, String>()
  val states = stateSections(input)
  for (g in input.groups) files["docs/agent/${g.name}.md"] = groupPage(g, input, states = states[g.name].orEmpty())
  files["docs/AGENT_GUIDE.md"] = agentGuide(input)
  files["llms.txt"] = llmsTxt(input, baseUrl?.trimEnd('/'))
  validateWorkedScreen(input)
  // One trailing newline in every file, whatever the last section appended.
  return files.mapValuesTo(sortedMapOf()) { (_, text) -> text.trimEnd() + "\n" }
}

/**
 * `--llms <llms.json> --out-root <repository root> [--check]`: writes (or checks) `llms.txt`, the guide
 * and its group pages. A check fails on a missing or different file, and on a page under `docs/agent/`
 * that no group writes any more.
 */
fun runLlms(configFile: File, outRoot: File, check: Boolean, baseUrl: String? = null): LlmsRun {
  val files = llmsFiles(loadLlmsInput(configFile), baseUrl)
  val expected = files.mapKeys { (path, _) -> File(outRoot, path) }
  val agentDir = File(outRoot, "docs/agent")
  val stale = agentDir.listFiles { f -> f.isFile && f.name.endsWith(".md") }.orEmpty().filter { it !in expected }.sortedBy { it.name }
  val problems = mutableListOf<String>()
  if (check) {
    for ((file, text) in expected) {
      when {
        !file.isFile -> problems += "${file.relativeTo(outRoot)} is missing"
        file.readText() != text -> problems += "${file.relativeTo(outRoot)} differs from a fresh generation"
      }
    }
    for (f in stale) problems += "${f.relativeTo(outRoot)} is not written by any group (stale)"
  } else {
    for ((file, text) in expected) {
      file.parentFile.mkdirs()
      if (!file.isFile || file.readText() != text) file.writeText(text)
    }
    stale.forEach { it.delete() }
  }
  return LlmsRun(problems, "checkComposeApi: up to date (llms.txt and ${files.size - 1} guide files)")
}

/** `--llms` entry point: the exit code. */
fun llmsMain(args: Array<String>): Int {
  fun arg(name: String) = args.getOrNull(args.indexOf(name) + 1) ?: error("missing $name")
  val check = "--check" in args
  // `--base-url <url>`: the links of llms.txt that point into the repository (`docs/...`) are written under this URL, for a
  // served copy. The checked-in file has none: it stays relative, so it renders on GitHub and travels with the code.
  val baseUrl = if ("--base-url" in args) arg("--base-url") else null
  val run = runLlms(File(arg("--llms")), File(arg("--out-root")), check, baseUrl)
  if (run.problems.isNotEmpty()) {
    System.err.println(
      "checkComposeApi failed (llms.txt and the agent guide are generated: run :keliver-compose-generator:generateComposeApiLlms):\n  " +
        run.problems.joinToString("\n  "),
    )
    return 1
  }
  if (check) println(run.summary)
  return 0
}

/**
 * An app group's agent page (MS4-34 slice 2a): the page `docs/agent/<group>.md` of the app's own components, rendered from
 * the group's editor metadata (the file `dev.keliver.app-components` writes), in the same format as Keliver's own pages.
 * Returns the problems (empty when written, or when `check` and the file is fresh).
 */
fun runAppAgentPage(group: String, title: String, summary: String, editorFile: File, out: File, check: Boolean): List<String> {
  require(editorFile.isFile) { "$group: the editor metadata $editorFile does not exist (run generateKeliverAppComponents first)" }
  val editor = json.parseToJsonElement(editorFile.readText()).jsonObject
  val g = LlmsGroup(group, title, summary, "widgets", false, emptyList(), editor, null, emptyList())
  val text = groupPage(g, LlmsInput(title, summary, listOf(g), ""), "generateKeliverAppComponents from the app's component metadata").trimEnd() + "\n"
  return when {
    !check -> {
      out.absoluteFile.parentFile.mkdirs()
      if (!out.isFile || out.readText() != text) out.writeText(text)
      emptyList()
    }
    !out.isFile -> listOf("${out.name} is missing")
    out.readText() != text -> listOf("${out.name} differs from a fresh generation")
    else -> emptyList()
  }
}

/** `--app-agent-page --group g --title t --summary s --editor <file> --out <file> [--check]`: the exit code. */
fun appAgentPageMain(args: Array<String>): Int {
  fun arg(name: String): String {
    val at = args.indexOf(name)
    require(at >= 0 && at + 1 < args.size) { "missing $name" }
    return args[at + 1]
  }
  val check = "--check" in args
  val problems = runAppAgentPage(arg("--group"), arg("--title"), arg("--summary"), File(arg("--editor")), File(arg("--out")), check)
  if (problems.isNotEmpty()) {
    val task = if (check) "checkKeliverAppComponents" else "generateKeliverAppComponents"
    System.err.println("$task failed (the app's agent page is generated: run generateKeliverAppComponents):\n  " + problems.joinToString("\n  "))
    return 1
  }
  return 0
}

// -------------------------------------------------------------------------------------------------
// Rendering

private fun simple(fq: String) = fq.substringAfterLast('.')

/** KDoc to one plain sentence: links and code spans unwrapped, whitespace collapsed, the first sentence. */
internal fun summarize(doc: String?, max: Int = 170): String? {
  if (doc.isNullOrBlank()) return null
  // A KDoc that opens with a linked title (`[Material Design button](url) Buttons help…`) reads without it.
  var t = doc.trimStart().replace(Regex("^\\[[^\\]]+\\]\\([^)]*\\)\\s+(?=[A-Z])"), "")
  t = t.replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1").replace(Regex("\\[([^\\]]+)\\]"), "$1")
  t = t.replace(Regex("\\s+"), " ").trim()
  val cut = Regex("(?<=[.!?])\\s+(?=[A-Z])").find(t)
  if (cut != null) t = t.substring(0, cut.range.first)
  if (t.length > max) t = t.substring(0, max - 1).trimEnd() + "…"
  return t.takeIf { it.isNotEmpty() }
}

/** The scope a lazy layout's content block receives, from the layout's package (the metadata carries the kind only). */
private fun lazyScope(entry: JsonObject): String {
  val guest = entry.getValue("guest").jsonPrimitive.content
  return when {
    ".lazy.staggeredgrid." in guest -> "LazyStaggeredGridScope"
    ".lazy.grid." in guest -> "LazyGridScope"
    else -> "LazyListScope"
  }
}

/**
 * A slot's type as the guest stub declares it. `slotArg` (padding, inline, placer) is a slot whose lambda takes an argument
 * (or, for inline content, is a map): without it a `Scaffold` page would say `() -> Unit` where the stub wants
 * `(PaddingValues) -> Unit`.
 */
private fun slotType(p: JsonObject): String = when (p.str("slotArg")) {
  "padding" -> "@Composable (PaddingValues) -> Unit"
  "inline" -> "Map<String, InlineTextContent>"
  "placer" -> "@Composable (innerTextField: @Composable () -> Unit) -> Unit"
  "state" -> "@Composable (${simple(p.str("slotArgType") ?: "Any")}) -> Unit"
  else -> "@Composable " + (p.str("scope")?.let { "${simple(it)}." } ?: "") + "() -> Unit"
}

/** Types whose generic arguments the metadata drops, spelled in full. */
private val genericTypes = mapOf(
  "ClosedFloatingPointRange" to "ClosedFloatingPointRange<Float>",
  "Function0" to "() -> …",
)

private val packagePrefix = Regex("""\b(?:[a-z_][A-Za-z0-9_]*\.)+(?=[A-Z])""")

private const val MAX_DEFAULT = 120

/**
 * An event's callback type as Compose declares it: `(newValue: String) -> Unit`, in parentheses with `?` when it is nullable.
 * Metadata written before slice 2b has no `eventArgs`: it prints `event lambda`, as it did.
 */
private fun eventType(p: JsonObject): String {
  val args = p["eventArgs"] as? JsonArray ?: return "event lambda"
  val list = args.joinToString(", ") { a ->
    val o = a.jsonObject
    val type = o.str("type")?.replace(packagePrefix, "") ?: "?"
    o.str("name")?.let { "$it: $type" } ?: type
  }
  val base = "($list) -> Unit"
  return if (p.bool("nullable")) "($base)?" else base
}

private fun typeLabel(p: JsonObject, entry: JsonObject): String = when (val kind = p.str("kind")) {
  "modifier" -> "Modifier"
  "slot" -> slotType(p)
  "lazy-content" -> "${lazyScope(entry)}.() -> Unit"
  "event" -> eventType(p)
  "unsupported" -> "unsupported"
  // A parameter the generated overload leaves out and a hand-written one takes, as that one declares it.
  "written" -> p.str("type")!!
  else -> {
    val simpleType = p.str("type")?.let(::simple) ?: kind ?: "?"
    val base = genericTypes[simpleType] ?: simpleType
    if (p.bool("nullable")) (if ("->" in base) "($base)?" else "$base?") else base
  }
}

private fun defaultLabel(p: JsonObject, entry: JsonObject): String {
  // Without its packages a default is mostly short enough to show whole; the page says what a cut one means.
  val d = p.str("default")?.replace(Regex("\\s+"), " ")?.replace(packagePrefix, "")
  return when {
    p.str("kind") == "written" -> " (optional)"
    // Stubs declare `modifier: Modifier = Modifier`, except the overloads whose only parameter is the modifier
    // (`Box(modifier)`, `Spacer(modifier)`): Compose makes it required there, and so do the stubs.
    p.str("kind") == "modifier" -> if (entry.objs("params").size == 1) "" else " = Modifier"
    // An optional slot is `(@Composable …)? = null` in Compose: say so once, not a `null` default on a non-null type.
    p.str("kind") == "slot" && (p.bool("optional") || d == "null") -> " (optional)"
    d != null -> " = " + if (d.length > MAX_DEFAULT) d.take(MAX_DEFAULT - 1) + "…" else d
    else -> ""
  }
}

/**
 * A generated widget's `unsupported` parameter that a hand-written overload of the same name takes (`SnackbarHost`'s
 * `snackbar`) is that overload's: the two are one line, and the second result is the hand-written ones it replaces.
 */
internal fun completeFromHandWritten(widgets: List<JsonObject>, handWritten: List<HandWritten>): Pair<List<JsonObject>, Set<HandWritten>> {
  val merged = mutableSetOf<HandWritten>()
  val out = widgets.map { w ->
    val params = w.objs("params")
    val names = params.map { it.str("name") }.toSet()
    val written = handWritten.firstOrNull { h ->
      h.name == w.str("name") && h.pkg == guestPackage(w) && h.parameters.keys.all { it in names } &&
        params.any { it.str("kind") == "unsupported" && it.str("name") in h.parameters }
    } ?: return@map w
    merged += written
    val completed = params.map { p ->
      val type = written.parameters[p.str("name")]
      if (p.str("kind") != "unsupported" || type == null) {
        p
      } else {
        JsonObject(mapOf("name" to p.getValue("name"), "kind" to JsonPrimitive("written"), "type" to JsonPrimitive(type)))
      }
    }
    JsonObject(w + ("params" to JsonArray(completed)))
  }
  return out to merged
}

private fun signature(entry: JsonObject, modifier: Boolean): String {
  val name = entry.getValue("name").jsonPrimitive.content
  val params = entry.objs("params").joinToString(", ") { p ->
    val unsupported = if (p.str("kind") == "unsupported") " (leave it out)" else ""
    "${p.getValue("name").jsonPrimitive.content}: ${typeLabel(p, entry)}${defaultLabel(p, entry)}$unsupported"
  }
  val receiver = entry.str("receiverScope")?.let { "${simple(it)}." } ?: ""
  return if (modifier) "Modifier.$name($params)" else "$receiver$name($params)"
}

/** The package a guest declaration is imported from: its fully qualified name without the owner and the name. */
private fun guestPackage(entry: JsonObject): String {
  val parts = entry.getValue("guest").jsonPrimitive.content.split('.')
  // An owner (a scope's member, an object's member) starts with an upper-case letter and ends the package;
  // a top-level function (`...layout.padding`) has none, and its last segment is its own name.
  val owner = parts.indexOfFirst { it.isNotEmpty() && it[0].isUpperCase() }
  val isFunction = owner < 0
  return (if (isFunction) parts.dropLast(1) else parts.take(owner)).joinToString(".")
}

private fun entryLine(entry: JsonObject, modifier: Boolean): String {
  val optIn = entry.arr("optIn").map { simple(it.jsonPrimitive.content) }
  val doc = summarize(entry.str("doc"))
  return buildString {
    append("- `").append(signature(entry, modifier)).append('`')
    // A scoped modifier is a member of its scope (RowScope.weight): it resolves only inside that scope.
    if (modifier) entry.str("scope")?.let { append(" (in `").append(simple(it)).append("`)") }
    if (doc != null) append(" — ").append(doc)
    if (optIn.isNotEmpty()) append(" **Opt in:** `@OptIn(").append(optIn.joinToString(", ") { "$it::class" }).append(")`.")
  }
}

private fun sortedEntries(entries: List<JsonObject>, modifier: Boolean): List<JsonObject> =
  entries.sortedWith(
    compareBy<JsonObject> { guestPackage(it) }.thenBy { it.getValue("name").jsonPrimitive.content }.thenBy { signature(it, modifier) },
  )

private fun StringBuilder.entriesSection(heading: String, entries: List<JsonObject>, modifier: Boolean, itemsOf: List<HandWritten> = emptyList()) {
  if (entries.isEmpty()) return
  append("## ").append(heading).append("\n\n")
  for ((pkg, inPackage) in sortedEntries(entries, modifier).groupBy { guestPackage(it) }) {
    append("### `import ").append(pkg).append(".*`\n\n")
    inPackage.forEach { append(entryLine(it, modifier)).append('\n') }
    // A list's `items` is a hand-written function of its own package: say its import where the list is.
    val items = itemsOf.filter { it.pkg == pkg }.map { it.name.substringAfterLast('.') }.filter { it == "items" || it == "itemsIndexed" }.distinct().sorted()
    if (items.isNotEmpty()) append(items.joinToString(" and ", prefix = "- ") { "`$it`" }).append(" of these lists: `import ").append(pkg).append(".items` (the list's own, not another list's).\n")
    append('\n')
  }
}

private fun count(entries: List<JsonObject>) = entries.map { it.getValue("name").jsonPrimitive.content }.toSet().size

private fun groupPage(
  g: LlmsGroup,
  input: LlmsInput,
  generatedBy: String = ":keliver-compose-generator:generateComposeApiLlms from the catalog",
  states: String = "",
): String = buildString {
  append("# ").append(g.title).append("\n\n")
  append("<!-- Generated by $generatedBy. Do not edit. -->\n\n")
  append(g.summary).append("\n\n")
  if (g.note.isNotEmpty()) append(g.note).append("\n\n")
  append(optInSection(g))
  when (g.kind) {
    "icons" -> iconsBody(g)
    "values" -> valuesBody(g, input)
    "mirrors" -> mirrorsBody(g, input)
    else -> widgetsBody(g, input, states)
  }
}

private fun optInSection(g: LlmsGroup): String = buildString {
  append("**Depend on:** ")
  append(if (g.artifacts.isEmpty()) "(built into the app's own build)" else g.artifacts.joinToString(", ") { "`$it`" })
  append(if (g.optional) ". Optional: a host built without it cannot show a screen that uses it.\n\n" else ". Always present.\n\n")
}

private fun StringBuilder.widgetsBody(g: LlmsGroup, input: LlmsInput, states: String) {
  val editor = g.editor ?: error("${g.name}: a widgets group needs its editor metadata")
  val widgets = editor.objs("widgets")
  val modifiers = editor.objs("modifiers")
  append("Widgets: ${count(widgets)} (overloads: ${widgets.size}). Modifiers: ${count(modifiers)} (overloads: ${modifiers.size}). ")
  append("Write them exactly as in Compose; the parameter order and names are Compose's. ")
  append("A parameter shown as `unsupported` must be left out; an event is shown as its callback type, `onValueChange: (String) -> Unit` (a nullable one `onCheckedChange: ((Boolean) -> Unit)?`): the guest receives each call with those arguments, and an argument Compose names is shown with its name;")
  append("`() -> …` is a lambda the host evaluates every frame, returning what Compose's does (`progress` a `Float`, `contentWindowInsets` a `WindowInsets`, `offset` an `IntOffset`); ")
  append("a slot shown `(optional)` may be omitted; a default ending in `…` is cut here, so leave the argument out to get it. ")
  append("The value types (`Color`, `Dp`, `Arrangement`, `Alignment`, `TextStyle`, …) and their imports are on the *Value mirrors* page; `Modifier` has no import beyond `dev.keliver.compose.ui.Modifier`.\n\n")
  askedAheadSection(g)
  val (completed, merged) = completeFromHandWritten(widgets, g.handWritten)
  entriesSection("Widgets", completed, modifier = false, itemsOf = g.handWritten)
  entriesSection("Modifiers", modifiers, modifier = true)
  handWrittenSection(g.handWritten - merged)
  append(states)
  factoriesSection(editor)
  unsupportedSection(g, catalogNames(input))
}

/** The arguments the guest asks before the host needs the answer (the config's `askedAheadArguments`, design §58). */
private fun StringBuilder.askedAheadSection(g: LlmsGroup) {
  val asked = g.config?.arr("askedAheadArguments").orEmpty().map { it.jsonPrimitive.content }
  if (asked.isEmpty()) return
  val names = asked.map { it.substringAfter('#') }.distinct().joinToString(" and ") { "`$it`" }
  append("**$names of ").append(asked.joinToString(" and ") { "`${it.substringBefore('#').substringAfterLast('.')}`" }).append(" is asked ahead:** ")
  append("it runs for every value when the state is made, and again whenever its answer may have changed, not when the user acts. ")
  append("Let it only read and write Compose state. ")
  append("Do other work (a view model call, a `StateFlow`, `launch`, a request) in `onDismissRequest` or in `LaunchedEffect(state.currentValue)`.\n\n")
}

/** The simple name of every widget and modifier any group has: a stub with one of these names is about other overloads. */
private fun catalogNames(input: LlmsInput): Set<String> =
  input.groups.flatMap { g -> g.editor?.let { it.objs("widgets") + it.objs("modifiers") }.orEmpty() }.map { it.getValue("name").jsonPrimitive.content }.toSet() +
    input.groups.flatMap { g -> g.handWritten.map { it.name } }

private fun StringBuilder.factoriesSection(editor: JsonObject) {
  val factories = editor.objs("factories")
  if (factories.isEmpty()) return
  append("## Default factories\n\n")
  append("Call these as in Compose (`ButtonDefaults.buttonColors(containerColor = …)`); each returns a value the widget takes. ")
  val required = factories.any { f -> f.objs("params").any { !it.bool("optional") } }
  append(if (required) "A parameter may be left out unless it is marked (required).\n\n" else "Every parameter may be left out.\n\n")
  for (f in factories.sortedBy { it.getValue("owner").jsonPrimitive.content + "." + it.getValue("name").jsonPrimitive.content }) {
    val params = f.objs("params").joinToString(", ") { p ->
      "${p.getValue("name").jsonPrimitive.content}: ${simple(p.getValue("type").jsonPrimitive.content)}" + (if (p.bool("nullable")) "?" else "") +
        (if (p.bool("optional")) "" else " (required)")
    }
    append("- `${simple(f.getValue("owner").jsonPrimitive.content)}.${f.getValue("name").jsonPrimitive.content}($params)`\n")
  }
  append('\n')
}

private fun shortName(fq: String): String {
  val parts = fq.split('.')
  val firstOwner = parts.indexOfFirst { it.isNotEmpty() && it[0].isUpperCase() }
  // No owner or class in the name (a lower-case function, or a whole package `x.node.*`): keep the package path.
  return if (firstOwner >= 0) {
    parts.drop(firstOwner).joinToString(".")
  } else if (parts.last() == "*") {
    fq.removePrefix("androidx.compose.")
  } else {
    parts.last()
  }
}

private fun StringBuilder.unsupportedSection(g: LlmsGroup, catalog: Set<String>) {
  val config = g.config ?: return

  // [overloads]: the config says the guest has the name and only some of its overloads are stubs (`RoundedCornerShape(8f)`).
  class Item(val names: List<String>, val message: String, val kind: String, val overloads: Boolean = false)
  val items = mutableListOf<Item>()
  for (s in config.objs("stubMessages")) {
    items += Item(s.arr("match").map { shortName(it.jsonPrimitive.content) }, s.getValue("message").jsonPrimitive.content, s.str("kind") ?: "curated", s.bool("overloads"))
  }
  for (s in config.objs("extraStubs")) items += Item(listOf(shortName(s.getValue("name").jsonPrimitive.content)), s.getValue("message").jsonPrimitive.content, "never")
  for (s in config.objs("errors")) {
    items += Item(listOf(shortName(s.getValue("spec").jsonPrimitive.content.substringBefore('('))), s.getValue("message").jsonPrimitive.content, "never")
  }
  val typeMessages = (config["typeMessages"] as? JsonObject)?.entries.orEmpty().sortedBy { it.key }
  if (items.isEmpty() && typeMessages.isEmpty()) return
  append("## Not supported\n\n")
  append("These names exist in the guest so that using one fails to compile with a message; they are not silently missing. ")
  append("`never` cannot run in a guest by design, `notYet` is planned, `curated` has a short replacement.\n\n")
  for (kind in listOf("never", "notYet", "curated")) {
    val ofKind = items.filter { it.kind == kind }
    if (ofKind.isEmpty()) continue
    append("### ").append(kind).append("\n\n")
    // A stub for one overload of a name the group also generates (Slider's SliderState overload) is not "Slider is not
    // supported": it says so. Identical lines (two configs naming the same stub) are written once.
    val lines = ofKind.sortedWith(compareBy({ it.names.firstOrNull() ?: "" }, { it.message })).map { i ->
      val names = i.names.distinct().sorted().joinToString(", ") { if (i.overloads || it in catalog) "other overloads of `$it`" else "`$it`" }
      "- $names: ${i.message.replace(Regex("\\s+"), " ")}\n"
    }
    lines.distinct().forEach { append(it) }
    append('\n')
  }
  if (typeMessages.isNotEmpty()) {
    append("### Parameter types that do not cross\n\n")
    append("A parameter of one of these types is left out (or refused) with this message:\n\n")
    for ((type, message) in typeMessages) append("- `${simple(type)}`: ${message.jsonPrimitive.content.replace(Regex("\\s+"), " ")}\n")
    append('\n')
  }
}

private fun StringBuilder.iconsBody(g: LlmsGroup) {
  append("${g.icons.size} icons, each a property of `Icons` as in Compose: `Icon(Icons.Filled.Home, contentDescription = null)`. ")
  append("Import the one you use: `import dev.keliver.compose.material.icons.Icons` and ")
  append("`import dev.keliver.compose.material.icons.filled.Home` (`...icons.automirrored.filled.ArrowBack` for an `AutoMirrored` one). ")
  append("An icon not in this list is not in the app's host: put its `ImageVector.Builder` file in the app, as in Compose, with its imports changed ")
  append("(`androidx.compose.ui.graphics.vector.path` is `dev.keliver.compose.ui.graphics.vector.path`; `androidx.compose.ui.geometry.Offset` and the Compose runtime keep theirs), ")
  append("or ask for it to be added to the allowlist. ")
  append("Keep the built icon, as Compose's icon files do (`by lazy`, or `remember` in a composable): one built again at every recomposition writes its paths' text again each time. ")
  append("An icon of the app's own is drawn on the device and in the compiled preview; the editor's canvas shows why it does not draw it.\n\n")
  append("## Icons\n\n")
  for (n in g.icons.sorted()) append("- `Icons.$n`\n")
  append('\n')
}

/**
 * Every name a group's config declares unsupported (stub messages, extra stubs, type messages), as matchers over fully
 * qualified Compose names (`*` is any run of characters; a name also covers what is nested in it). Stubbed functions are not
 * here: one may share a type's name ([valuesBody]).
 */
private fun unsupportedMatchers(input: LlmsInput): List<Regex> =
  input.groups.mapNotNull { it.config }.flatMap { c ->
    c.objs("stubMessages").filterNot { it.bool("overloads") }.flatMap { s -> s.arr("match").map { it.jsonPrimitive.content } } +
      c.objs("extraStubs").filter { it["kind"]?.jsonPrimitive?.content != "fun" }.map { it.getValue("name").jsonPrimitive.content } +
      (c["typeMessages"] as? JsonObject)?.keys.orEmpty()
  }.distinct().map { glob -> Regex(glob.split('*').joinToString(".*") { Regex.escape(it) } + "(\\..*)?") }

private fun StringBuilder.valuesBody(g: LlmsGroup, input: LlmsInput) {
  // A record without an `import` is Keliver's own copy of a type (it has the marker): the screen writes the one on the mirrors page.
  // So is a recorded type of another package than the mirror of its name (`TileMode`): `BlurEffect` takes the mirror.
  val mirrors = input.groups.flatMap { it.mirrors }.map { it.pkg + "." + it.name }.toSet()
  fun isMirrored(fq: String, import: String): Boolean =
    ("dev.keliver.compose." + fq.removePrefix("androidx.compose.")).let { it != import && it in mirrors }
  val all = (g.editor?.get("types") as? JsonObject)?.entries.orEmpty()
    .filter { (fq, v) -> v.jsonObject.str("import")?.let { !isMirrored(fq, it) } ?: false }.sortedBy { it.key }
  // A type that Compose has but a group's config declares unsupported (`Indication`, `Flex*`) is not offered here, or this page
  // would say a screen may construct what the core page says does not compile.
  val unsupported = unsupportedMatchers(input)
  // A stubbed function with a type's name makes the type unsupported only when nothing else makes one: `Font(resId)` is all of `Font`,
  // but a `HorizontalAlignmentLine(merger)` of one's own leaves `FirstBaseline` and `LastBaseline`.
  val stubbedFunctions = input.groups.mapNotNull { it.config }.flatMap { it.objs("extraStubs") }
    .filter { it["kind"]?.jsonPrimitive?.content == "fun" }.map { it.getValue("name").jsonPrimitive.content }.toSet()
  fun onlyStubbed(fq: String, type: JsonObject) =
    fq in stubbedFunctions && type.objs("producers").all { it.getValue("key").jsonPrimitive.content.substringBefore('(') == fq }
  val types = all.filter { (fq, v) -> unsupported.none { it.matches(fq) } && !onlyStubbed(fq, v.jsonObject) }
  append("${types.size} Compose value types a screen may construct and pass to a widget or modifier. They are recorded in the guest and replayed on the host, so they work with Compose's own spelling. ")
  if (all.size != types.size) append("${all.size - types.size} more exist in the catalog's data but are declared unsupported (see each group's *Not supported* section), so they are not listed. ")
  append("The everyday values (`Color`, `dp`, `Arrangement`, `Alignment`, `TextStyle`, `MaterialTheme`, …) are on the *Value mirrors* page.\n\n")
  append("## Values\n\n")
  for ((fq, v) in types) {
    val o = v.jsonObject
    val owner = simple(fq)
    append("### `").append(owner).append("`\n\n")
    append("`import ").append(o.getValue("import").jsonPrimitive.content).append("`\n\n")
    val producers = o.objs("producers").map { p ->
      val key = p.getValue("key").jsonPrimitive.content
      val member = key.substringAfter('#').substringBefore('(')
      val params = p.objs("params").joinToString(", ") { a ->
        (if (a.bool("vararg")) "vararg " else "") + "${a.getValue("name").jsonPrimitive.content}: ${a.getValue("type").jsonPrimitive.content.replace("Function0", "() -> …")}" + if (a.bool("optional")) " = …" else ""
      }
      when (p.getValue("call").jsonPrimitive.content) {
        "ctor" -> "$owner($params)"
        "member" -> "<$owner>.$member($params)"
        // A top-level function or property has no owner in its key (`androidx.compose.animation.slideInHorizontally(a:A,b:B)`).
        "package_prop" -> key.substringAfterLast('.')
        else -> if ('#' !in key) {
          "${key.substringBefore('(').substringAfterLast('.')}($params)"
        } else {
          "${simple(key.substringBefore('#').removeSuffix(".Companion"))}.$member" + if ("(" in key) "($params)" else ""
        }
      }
    }
    for (line in producers.sorted()) append("- `").append(line).append("`\n")
    append('\n')
  }
}

private fun kindLabel(kind: String) = when (kind) {
  "fun" -> "function"
  "val", "var" -> "property"
  else -> kind
}

private fun StringBuilder.mirrorsBody(g: LlmsGroup, input: LlmsInput) {
  append("The values a screen writes besides widgets and modifiers: `Color`, `dp` and `sp`, `Arrangement`, `Alignment`, `TextStyle`, `FontWeight`, `MaterialTheme`, shapes, icons' `ImageVector`, and the `*Defaults` objects. ")
  append("They have Compose's own spelling and members (`Arrangement.spacedBy(8.dp)`, `Color(0xFF6750A4)`, `MaterialTheme.colorScheme.primary`, `TextStyle(fontSize = 14.sp)`); ")
  append("only the import differs: Compose's `androidx.compose.…` is `dev.keliver.compose.…` (`androidx.compose.runtime.*`, which holds `remember`, `mutableStateOf` and `@Composable`, is unchanged). ")
  append("This page is read from the sources of `keliver-compose-values`, so everything it lists can be imported (the wire's own types are left out). ")
  append("After a type's kind come the names written after it (`Role.Switch`, `GridCells.Fixed(…)`); for `Typography`, `ColorScheme` and `Shapes`, its properties. ")
  append("*Make:* is how one is constructed (long parameter lists, as `TextStyle`'s, are not repeated here). *Members:* is what an interface has.\n\n")
  append("## Imports\n\n")
  for ((pkg, inPackage) in g.mirrors.groupBy { it.pkg }.toSortedMap()) {
    append("### `import ").append(pkg).append(".*`\n\n")
    for ((leaf, decls) in inPackage.groupBy { it.name.substringAfterLast('.') }.toSortedMap()) {
      val kinds = decls.map { d ->
        if ('.' in d.name) "extension ${kindLabel(d.kind)} on `${d.name.substringBeforeLast('.')}`" else kindLabel(d.kind)
      }.distinct().sorted()
      append("- `").append(leaf).append("` — ").append(kinds.joinToString("; "))
      constantsOf(input.guestApi, pkg, leaf, g.propertiesOf)?.let { append(": ").append(it) }
      if (leaf !in g.propertiesOf && decls.any { '.' !in it.name }) formsOf(input.guestApi, pkg, leaf)?.let { append(". ").append(it) }
      g.mirrorNotes[leaf]?.let { append(". ").append(it) }
      append('\n')
    }
    append('\n')
  }
  val unlisted = g.mirrorNotes.keys - g.mirrors.map { it.name.substringAfterLast('.') }.toSet()
  require(unlisted.isEmpty()) { "${g.name}: llms.json's `mirrorNotes` names types its page does not list: $unlisted" }
}

private fun optionalGroups(input: LlmsInput) = input.groups.filter { it.optional }

/** A link to a document that exists only in the repository: absolute and pinned when the config names a base, else relative. */
/** The 0.5.0 notes for a new adopter: a repository-only document, linked from the guide and `llms.txt`. */
private const val ADOPTER_NOTES = "docs/ADOPTER_NOTES_0.5.0.md"
private const val QUICKSTART = "docs/QUICKSTART_0.5.md"
private const val MOVING = "docs/MOVING_A_COMPOSE_SCREEN.md"

internal fun repoDoc(input: LlmsInput, path: String, relative: String = path): String =
  if (input.repoDocsBase.isNotEmpty()) "${input.repoDocsBase}/$path" else relative

private fun agentGuide(input: LlmsInput): String = buildString {
  append("# ").append(input.title).append(": agent guide\n\n")
  append("<!-- Generated by :keliver-compose-generator:generateComposeApiLlms from the catalog. Do not edit. -->\n\n")
  append(input.summary).append("\n\n")
  append("## How a screen is written\n\n")
  append("A host is edge to edge, so, as in any Compose app, keep each screen clear of the system bars and the keyboard: ")
  append("`Modifier.safeDrawingPadding()` on its root, or in a `Scaffold` ")
  append("`Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()`.\n\n")
  append("A screen is Compose code in Kotlin, written exactly as for Android: the same names, the same parameters, the same order. ")
  append("It compiles to a signed bundle that runs in a guest and is drawn natively on Android and iOS. ")
  append("The only differences from Compose on Android are what the guest cannot do (see each page's *Not supported* section: ")
  append("every such name exists and fails to compile with a message that says what to use instead).\n\n")
  shapeSection()
  append("More on that shape and on host services: sections 2 and 3 of [SCREEN_ARCHITECTURE.md](${repoDoc(input, "docs/SCREEN_ARCHITECTURE.md", "SCREEN_ARCHITECTURE.md")}); ")
  append("its UI examples use the older widget grammar (`Margin`, `Constraint`, `Modifier.flex`), which this API replaces: take the UI from the examples below and the catalog pages, not from there.\n\n")
  append("New to Keliver 0.5.0: [the notes for a new adopter](${repoDoc(input, ADOPTER_NOTES, ADOPTER_NOTES.removePrefix("docs/"))}) say what a first app needs and where Google's samples serve as examples.\n\n")
  append("### A second screen, your data, a screen you already have\n\n")
  append("- For a second screen add `dev.keliver:keliver-nav` and use `KeliverNavHost(rememberKeliverNavController(start)) { route -> … }`. ")
  append("It pops on back while there is more than one entry, as `NavHost` does; a `BackHandler` inside a screen wins. ")
  append("Put it in `HomeRoot()` (`logic/HomePresenter.kt`), which the device's entry calls (`device/Main.kt`; `keliver-new-device-target.sh` writes it, so a new app has none yet). ")
  append("A few screens with no history can instead be a `rememberSaveable` value switched by `when`, with `BackHandler` (`dev.keliver.activity.compose`) to return: ")
  append("no transitions, no kept screens.\n")
  append("- ")
  append("On iOS, on a 0.5 host a swipe from the leading edge runs the newest enabled handler; 0.4 hosts have none. Give a pushed screen a back button too.\n")
  append("- `nav.pop()` goes back one screen, as `popBackStack()` does. ")
  append("There is no `popUpTo`: call `nav.replaceAll(Route.Home)` after a sign-in, and `nav.popUntil { it == Route.Home }` to go back to a screen (then `nav.navigate(…)` to open another from there).\n")
  append("- A tap on a read-only `TextField` is the field's own, so a `clickable` on it never runs: put it on a `Box(Modifier.matchParentSize())` laid over the field in an outer `Box`.\n")
  append("- For your API see *Data over HTTP* below. For `viewModel()`, Hilt and `collectAsStateWithLifecycle` see *Instead of a ViewModel*.\n")
  append("- To move a Compose screen, change `androidx.compose.` to `dev.keliver.compose.` in its imports, except `androidx.compose.runtime.*` ")
  append("and `androidx.compose.ui.geometry.*` (Coil's `coil3.…` is `dev.keliver.coil3.…`), then follow each compiler message ([moving a Compose screen](${repoDoc(input, MOVING, MOVING.removePrefix("docs/"))})).\n")
  append("- Scaffold every host with `--overlays --pickers` unless you are sure: without them no later bundle can use `AlertDialog`, `DropdownMenu`, sheets or date pickers until you ship a store update.\n\n")
  appSections(input)
  append("### A worked screen for the visual editor\n\n")
  append("This file is compiled by the build (`AgentGuideScreenTest` in `keliver-compose-core-composeui`), so the imports and calls are real.\n\n")
  append("```kotlin\n").append(input.workedScreen).append("\n```\n\n")
  append("## The catalog\n\n")
  append("Each group has a page listing every widget and modifier with its parameters (type, default, slot), a one-sentence summary, ")
  append("the import to use and any `@OptIn` it needs. Groups marked *separate dependency* are optional dependencies (a host built without one cannot show a screen that uses it).\n\n")
  for (g in input.groups) {
    append("- [").append(g.title).append("](agent/").append(g.name).append(".md)")
    append(if (g.optional) " (separate dependency)" else "").append(": ").append(g.summary).append('\n')
  }
  append("\n## Rules an author must keep\n\n")
  append("- Use only names from these pages. A name that exists in Compose but is not listed fails to compile with a message; follow it.\n")
  append("- Parameters marked `unsupported` are left out. A parameter typed as a callback (`onValueChange: (String) -> Unit`) is an event; the guest receives each call with those arguments.\n")
  append("- Modifier order matters, as in Compose.\n")
  append("- `items` comes from the list's own package, as in Compose: `dev.keliver.compose.foundation.lazy.items` for `LazyColumn` and `LazyRow`, ")
  append("`…foundation.lazy.grid.items` for `LazyVerticalGrid` and `LazyHorizontalGrid`, `…foundation.lazy.staggeredgrid.items` for the staggered grids.\n")
  append("- State a widget takes (`SheetState`, `SnackbarHostState`, `DatePickerState`, …) is listed with its members under *State objects* on the widget's page. ")
  append("A date picker's `selectedDateMillis` is UTC milliseconds at the day's midnight, as in Compose.\n")
  append("- Where a widget lists an opt-in, add `@OptIn(<that annotation>::class)` to the function (or the file).\n")
  append("- Import values (`Color`, `dp`, `Arrangement`, `Alignment`, `MaterialTheme`, `TextStyle`, `FontWeight`, …) from `dev.keliver.compose.…`, listed on the Value mirrors page; `remember`, `mutableStateOf`, `LaunchedEffect` and `@Composable` stay `androidx.compose.runtime`, and `Offset`, `Size` and `Rect` stay `androidx.compose.ui.geometry`.\n")
  append("- Groups marked separate dependency (${optionalGroups(input).joinToString { it.name }}) need their artifact in the guest module and in the host.\n")
  append("- This guide and the pages under `docs/agent/` are generated from the catalog: a name here is a name that compiles. The libraries' own version is the one the catalog was generated at.\n")
}

private fun llmsTxt(input: LlmsInput, baseUrl: String?): String = buildString {
  // Links into docs/ that these files carry (the guide and the pages) are relative; a served copy prefixes them.
  fun own(path: String) = if (baseUrl != null) "$baseUrl/$path" else path
  append("# ").append(input.title).append("\n\n")
  append("> ").append(input.summary).append("\n\n")
  append("Generated from the catalog by `:keliver-compose-generator:generateComposeApiLlms`; do not edit. ")
  append("Paths are relative to the repository root; documents that live only in the repository are linked absolutely.\n\n")
  append("## Start here\n\n")
  append("- [Agent guide](${own("docs/AGENT_GUIDE.md")}): how a screen is written (compiled examples), data over HTTP, what replaces a ViewModel and what state survives, tests, and the rules\n")
  append("- [0.5 quick start](${repoDoc(input, QUICKSTART)}): a new app, a second screen, your API, your hosts\n")
  append("- [Moving a Compose screen](${repoDoc(input, MOVING)}): imports, `viewModel()` and Hilt, navigation and back, icons\n")
  append("- [Notes for a new adopter (0.5.0)](${repoDoc(input, ADOPTER_NOTES)}): what this release is, what a first app needs, Google's samples as examples\n\n")
  append("## Widgets, modifiers and values\n\n")
  for (g in input.groups.filter { !it.optional }) {
    append("- [").append(g.title).append("](").append(own("docs/agent/${g.name}.md")).append("): ").append(g.summary).append('\n')
  }
  // Not llmstxt.org's "Optional" section (which means "skip when short of context"): these are separate dependencies.
  val optional = optionalGroups(input)
  if (optional.isNotEmpty()) {
    append("\n## Separate dependencies\n\n")
    for (g in optional) {
      append("- [").append(g.title).append("](").append(own("docs/agent/${g.name}.md")).append("): ").append(g.summary).append('\n')
    }
  }
  append("\n## Reference\n\n")
  append("- [The generated packages](${repoDoc(input, "docs/GENERATED_PACKAGES.md")}): what each generated package family is and where it comes from\n")
  append("- [Design of the generated API](${repoDoc(input, "docs/COMPOSE_GENERATOR_DESIGN.md")}): how the catalog is made from Compose\n")
  append("- [Known bugs](${repoDoc(input, "docs/KNOWN_BUGS.md")})\n")
}

/**
 * The worked screen and the example app must use only names the catalog has: an import under `dev.keliver.compose` is either
 * a widget or modifier of some group (by its guest name) or one of the declared value imports. A rename
 * or removal in the catalog then fails the generation (and so the check) instead of leaving a stale example.
 */
private fun validateWorkedScreen(input: LlmsInput) {
  val known = input.groups.flatMap { g -> g.editor?.let { it.objs("widgets") + it.objs("modifiers") }.orEmpty() }
    .map { it.getValue("guest").jsonPrimitive.content }.toSet() + input.groups.flatMap { it.icons }.map { "dev.keliver.compose.material.icons.filled.${it.substringAfterLast('.')}" }
  // The mirrors' own declarations (`Arrangement`, `Modifier`, the extension `dp`) are imported by their leaf name.
  val mirrors = input.groups.flatMap { it.mirrors }.map { "${it.pkg}.${it.name.substringAfterLast('.')}" }.toSet()
  val handWritten = input.groups.flatMap { it.handWritten }.map { "${it.pkg}.${it.name.substringAfterLast('.')}" }.toSet()
  val states = input.groups.flatMap { takenStates(it) }.mapNotNull { input.guestApi.types[it] }.map { "${it.pkg}.${it.name}" }.toSet()
  val unknown = Regex("^import (dev\\.keliver\\.compose\\.\\S+)$", RegexOption.MULTILINE).findAll(input.workedScreen + "\n" + input.appExample).map { it.groupValues[1] }
    .filter { it !in known && it !in mirrors && it !in handWritten && it !in input.workedScreenValueImports && it !in states }.toList()
  require(unknown.isEmpty()) { "a worked example imports names neither the catalog nor the value mirrors have: $unknown" }
}
