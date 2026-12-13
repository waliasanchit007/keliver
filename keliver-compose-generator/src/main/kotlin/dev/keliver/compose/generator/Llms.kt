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
import kotlinx.serialization.json.jsonArray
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
)

/** Everything one generation reads, already loaded. */
class LlmsInput(
  val title: String,
  val summary: String,
  val groups: List<LlmsGroup>,
  /** The worked screen's Kotlin source (a compiled file, so it cannot rot unnoticed). */
  val workedScreen: String,
  /** Imports of the worked screen that are values (`Modifier`, `dp`, `Arrangement`), not catalog entries. */
  val workedScreenValueImports: Set<String>,
)

private val json = Json { ignoreUnknownKeys = true }

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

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
    require(editorFile == null || editorFile.isFile) { "${configFile.name}: ${g.str("name")}: editor metadata $editorFile does not exist" }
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
    )
  }
  val screenSource = file(o.getValue("workedScreen").jsonPrimitive.content).readText()
  return LlmsInput(
    title = o.getValue("title").jsonPrimitive.content,
    summary = o.getValue("summary").jsonPrimitive.content,
    groups = groups,
    workedScreen = workedScreenRegion(screenSource),
    workedScreenValueImports = o.arr("workedScreenValueImports").map { it.jsonPrimitive.content }.toSet(),
  )
}

private const val REGION_START = "// region keliver-agent-guide-screen"
private const val REGION_END = "// endregion"

/** The text between the region markers, trimmed. */
fun workedScreenRegion(source: String): String {
  val start = source.indexOf(REGION_START)
  require(start >= 0) { "the worked screen's file has no `$REGION_START` marker" }
  val from = source.indexOf('\n', start) + 1
  val end = source.indexOf(REGION_END, from)
  require(end >= 0) { "the worked screen's file has no `$REGION_END` marker after the start marker" }
  // The test's own imports sit in the same import block (ktlint keeps one sorted block) but are not the screen's.
  return source.substring(from, end).lines().filter { !it.startsWith("import kotlin.test.") }.joinToString("\n").trim('\n')
}

/** What one `--llms` run found. */
class LlmsRun(val problems: List<String>, val summary: String)

/** The file name → text of every file the guide writes (paths relative to the output root, `/`-separated). */
fun llmsFiles(input: LlmsInput): Map<String, String> {
  val files = sortedMapOf<String, String>()
  for (g in input.groups) files["docs/agent/${g.name}.md"] = groupPage(g, input)
  files["docs/AGENT_GUIDE.md"] = agentGuide(input)
  files["llms.txt"] = llmsTxt(input)
  validateWorkedScreen(input)
  // One trailing newline in every file, whatever the last section appended.
  return files.mapValuesTo(sortedMapOf()) { (_, text) -> text.trimEnd() + "\n" }
}

/**
 * `--llms <llms.json> --out-root <repository root> [--check]`: writes (or checks) `llms.txt`, the guide
 * and its group pages. A check fails on a missing or different file, and on a page under `docs/agent/`
 * that no group writes any more.
 */
fun runLlms(configFile: File, outRoot: File, check: Boolean): LlmsRun {
  val files = llmsFiles(loadLlmsInput(configFile))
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
  val run = runLlms(File(arg("--llms")), File(arg("--out-root")), check)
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

// -------------------------------------------------------------------------------------------------
// Rendering

private fun simple(fq: String) = fq.substringAfterLast('.')

/** KDoc to one plain sentence: links and code spans unwrapped, whitespace collapsed, the first sentence. */
internal fun summarize(doc: String?, max: Int = 170): String? {
  if (doc.isNullOrBlank()) return null
  var t = doc.replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1").replace(Regex("\\[([^\\]]+)\\]"), "$1")
  t = t.replace(Regex("\\s+"), " ").trim()
  val cut = Regex("(?<=[.!?])\\s+(?=[A-Z])").find(t)
  if (cut != null) t = t.substring(0, cut.range.first)
  if (t.length > max) t = t.substring(0, max - 1).trimEnd() + "…"
  return t.takeIf { it.isNotEmpty() }
}

private fun typeLabel(p: JsonObject): String = when (val kind = p.str("kind")) {
  "modifier" -> "Modifier"
  "slot" -> "@Composable " + (p.str("scope")?.let { "${simple(it)}." } ?: "") + "() -> Unit"
  "lazy-content" -> "LazyListScope.() -> Unit"
  "event" -> "event lambda"
  "unsupported" -> "unsupported"
  else -> (p.str("type")?.let(::simple) ?: kind ?: "?") + if (p.bool("nullable")) "?" else ""
}

private fun defaultLabel(p: JsonObject): String {
  val d = p.str("default")?.replace(Regex("\\s+"), " ")
  return when {
    p.str("kind") == "modifier" -> ""
    d != null -> " = " + if (d.length > 60) d.take(59) + "…" else d
    p.str("kind") == "slot" && p.bool("optional") -> " (optional)"
    else -> ""
  }
}

private fun signature(entry: JsonObject, modifier: Boolean): String {
  val name = entry.getValue("name").jsonPrimitive.content
  val params = entry.objs("params").joinToString(", ") { p ->
    val unsupported = if (p.str("kind") == "unsupported") " (leave it out)" else ""
    "${p.getValue("name").jsonPrimitive.content}: ${typeLabel(p)}${defaultLabel(p)}$unsupported"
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

private fun StringBuilder.entriesSection(heading: String, entries: List<JsonObject>, modifier: Boolean) {
  if (entries.isEmpty()) return
  append("## ").append(heading).append("\n\n")
  for ((pkg, inPackage) in sortedEntries(entries, modifier).groupBy { guestPackage(it) }) {
    append("### `import ").append(pkg).append(".*`\n\n")
    inPackage.forEach { append(entryLine(it, modifier)).append('\n') }
    append('\n')
  }
}

private fun count(entries: List<JsonObject>) = entries.map { it.getValue("name").jsonPrimitive.content }.toSet().size

private fun groupPage(g: LlmsGroup, input: LlmsInput): String = buildString {
  append("# ").append(g.title).append("\n\n")
  append("<!-- Generated by :keliver-compose-generator:generateComposeApiLlms from the catalog. Do not edit. -->\n\n")
  append(g.summary).append("\n\n")
  append(optInSection(g))
  when (g.kind) {
    "icons" -> iconsBody(g)
    "values" -> valuesBody(g)
    else -> widgetsBody(g)
  }
}

private fun optInSection(g: LlmsGroup): String = buildString {
  append("**Depend on:** ")
  append(if (g.artifacts.isEmpty()) "(built into the app's own build)" else g.artifacts.joinToString(", ") { "`$it`" })
  append(if (g.optional) ". Optional: a host built without it cannot show a screen that uses it.\n\n" else ". Always present.\n\n")
}

private fun StringBuilder.widgetsBody(g: LlmsGroup) {
  val editor = g.editor ?: error("${g.name}: a widgets group needs its editor metadata")
  val widgets = editor.objs("widgets")
  val modifiers = editor.objs("modifiers")
  append("Widgets: ${count(widgets)} (overloads: ${widgets.size}). Modifiers: ${count(modifiers)} (overloads: ${modifiers.size}). ")
  append("Write them exactly as in Compose; the parameter order and names are Compose's. ")
  append("A parameter shown as `unsupported` must be left out; `event lambda` is a callback the guest receives.\n\n")
  entriesSection("Widgets", widgets, modifier = false)
  entriesSection("Modifiers", modifiers, modifier = true)
  factoriesSection(editor)
  unsupportedSection(g)
}

private fun StringBuilder.factoriesSection(editor: JsonObject) {
  val factories = editor.objs("factories")
  if (factories.isEmpty()) return
  append("## Default factories\n\n")
  append("Call these as in Compose (`ButtonDefaults.buttonColors(containerColor = …)`); each returns a value the widget takes.\n\n")
  for (f in factories.sortedBy { it.getValue("owner").jsonPrimitive.content + "." + it.getValue("name").jsonPrimitive.content }) {
    val params = f.objs("params").joinToString(", ") { p ->
      "${p.getValue("name").jsonPrimitive.content}: ${simple(p.getValue("type").jsonPrimitive.content)}" + if (p.bool("nullable")) "?" else ""
    }
    append("- `${simple(f.getValue("owner").jsonPrimitive.content)}.${f.getValue("name").jsonPrimitive.content}($params)`\n")
  }
  append('\n')
}

private fun shortName(fq: String): String {
  val parts = fq.split('.')
  val firstOwner = parts.indexOfFirst { it.isNotEmpty() && it[0].isUpperCase() }
  // No owner or class in the name (a lower-case function, or a whole package `x.node.*`): keep the package path.
  return if (firstOwner >= 0) parts.drop(firstOwner).joinToString(".") else if (parts.last() == "*") fq.removePrefix("androidx.compose.") else parts.last()
}

private fun StringBuilder.unsupportedSection(g: LlmsGroup) {
  val config = g.config ?: return
  class Item(val names: List<String>, val message: String, val kind: String)
  val items = mutableListOf<Item>()
  for (s in config.objs("stubMessages")) {
    items += Item(s.arr("match").map { shortName(it.jsonPrimitive.content) }, s.getValue("message").jsonPrimitive.content, s.str("kind") ?: "curated")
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
    for (i in ofKind.sortedWith(compareBy({ it.names.firstOrNull() ?: "" }, { it.message }))) {
      append("- ").append(i.names.sorted().distinct().joinToString(", ") { "`$it`" }).append(": ").append(i.message.replace(Regex("\\s+"), " ")).append('\n')
    }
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
  append("An icon not in this list is not in the app's host: ask for it to be added to the allowlist.\n\n")
  append("## Icons\n\n")
  for (n in g.icons.sorted()) append("- `Icons.$n`\n")
  append('\n')
}

private fun StringBuilder.valuesBody(g: LlmsGroup) {
  val types = (g.editor?.get("types") as? JsonObject)?.entries.orEmpty().sortedBy { it.key }
  append("${types.size} Compose value types a screen may construct and pass to a widget or modifier. They are recorded in the guest and replayed on the host, so they work with Compose's own spelling.\n\n")
  append("## Values\n\n")
  for ((fq, v) in types) {
    val o = v.jsonObject
    val owner = simple(fq)
    append("### `").append(owner).append("`\n\n")
    append("`import ").append(o.getValue("guest").jsonPrimitive.content).append("`\n\n")
    val producers = o.objs("producers").map { p ->
      val key = p.getValue("key").jsonPrimitive.content
      val member = key.substringAfter('#').substringBefore('(')
      val params = p.objs("params").joinToString(", ") { a ->
        (if (a.bool("vararg")) "vararg " else "") + "${a.getValue("name").jsonPrimitive.content}: ${a.getValue("type").jsonPrimitive.content}" + if (a.bool("optional")) " = …" else ""
      }
      when (p.getValue("call").jsonPrimitive.content) {
        "ctor" -> "$owner($params)"
        "member" -> "<$owner>.$member($params)"
        else -> "${simple(key.substringBefore('#').removeSuffix(".Companion"))}.$member" + if ("(" in key) "($params)" else ""
      }
    }
    for (line in producers.sorted()) append("- `").append(line).append("`\n")
    append('\n')
  }
}

private fun optionalGroups(input: LlmsInput) = input.groups.filter { it.optional }

private fun agentGuide(input: LlmsInput): String = buildString {
  append("# ").append(input.title).append(": agent guide\n\n")
  append("<!-- Generated by :keliver-compose-generator:generateComposeApiLlms from the catalog. Do not edit. -->\n\n")
  append(input.summary).append("\n\n")
  append("## How a screen is written\n\n")
  append("A screen is Compose code in Kotlin, written exactly as for Android: the same names, the same parameters, the same order. ")
  append("It compiles to a signed bundle that runs in a guest and is drawn natively on Android and iOS. ")
  append("The only differences from Compose on Android are what the guest cannot do (see each page's *Not supported* section: ")
  append("every such name exists and fails to compile with a message that says what to use instead).\n\n")
  append("Structure a screen with the **Screen / Presenter** shape (docs/SCREEN_ARCHITECTURE.md, Style B):\n\n")
  append("- a **Model** (a data class) holds everything the screen shows; an **Event** (a sealed interface) is everything the user can do;\n")
  append("- the **Presenter** is a `@Composable` function `(events: Flow<Event>) -> Model`: it owns the state (`remember`, `LaunchedEffect`) and nothing else;\n")
  append("- the **Screen** is a `@Composable` function `(model, onEvent)` that only draws the model;\n")
  append("- data (HTTP, storage, secrets) comes from the host as services, never from the guest itself.\n\n")
  append("### A worked screen\n\n")
  append("This file is compiled by the build (`AgentGuideScreenTest` in `keliver-compose-core-composeui`), so the imports and calls are real.\n\n")
  append("```kotlin\n").append(input.workedScreen).append("\n```\n\n")
  append("## The catalog\n\n")
  append("Each group has a page listing every widget and modifier with its parameters (type, default, slot), a one-sentence summary, ")
  append("the import to use and any `@OptIn` it needs. Optional groups are separate dependencies (a host built without one cannot show a screen that uses it).\n\n")
  for (g in input.groups) {
    append("- [").append(g.title).append("](agent/").append(g.name).append(".md)")
    append(if (g.optional) " (optional)" else "").append(": ").append(g.summary).append('\n')
  }
  append("\n## Rules an author must keep\n\n")
  append("- Use only names from these pages. A name that exists in Compose but is not listed fails to compile with a message; follow it.\n")
  append("- Parameters marked `unsupported` are left out. Parameters of kind `event lambda` are callbacks; the guest receives each call.\n")
  append("- Modifier order matters, as in Compose.\n")
  append("- Where a widget lists an opt-in, add `@OptIn(<that annotation>::class)` to the function (or the file).\n")
  append("- Optional groups (${optionalGroups(input).joinToString { it.name }}) need their artifact in the guest module and in the host.\n")
  append("- This guide and the pages under `docs/agent/` are generated from the catalog: a name here is a name that compiles. The libraries' own version is the one the catalog was generated at.\n")
}

private fun llmsTxt(input: LlmsInput): String = buildString {
  append("# ").append(input.title).append("\n\n")
  append("> ").append(input.summary).append("\n\n")
  append("Generated from the catalog by `:keliver-compose-generator:generateComposeApiLlms`; do not edit. ")
  append("Paths are relative to the repository root.\n\n")
  append("## Start here\n\n")
  append("- [Agent guide](docs/AGENT_GUIDE.md): how a screen is written (Screen / Presenter), a compiled worked screen, the rules\n")
  append("- [The generated packages](docs/GENERATED_PACKAGES.md): what each generated package family is and where it comes from\n")
  append("- [Screen architecture](docs/SCREEN_ARCHITECTURE.md): Style B in detail, and the host/guest split\n\n")
  append("## Widgets, modifiers and values\n\n")
  for (g in input.groups.filter { !it.optional }) {
    append("- [").append(g.title).append("](docs/agent/").append(g.name).append(".md): ").append(g.summary).append('\n')
  }
  val optional = optionalGroups(input)
  if (optional.isNotEmpty()) {
    append("\n## Optional\n\n")
    for (g in optional) {
      append("- [").append(g.title).append("](docs/agent/").append(g.name).append(".md): ").append(g.summary).append('\n')
    }
  }
  append("\n## Reference\n\n")
  append("- [Design of the generated API](docs/COMPOSE_GENERATOR_DESIGN.md): how the catalog is made from Compose\n")
  append("- [Known bugs](docs/KNOWN_BUGS.md)\n")
}

/**
 * The worked screen must use only names the catalog has: an import under `dev.keliver.compose` is either
 * a widget or modifier of some group (by its guest name) or one of the declared value imports. A rename
 * or removal in the catalog then fails the generation (and so the check) instead of leaving a stale example.
 */
private fun validateWorkedScreen(input: LlmsInput) {
  val known = input.groups.flatMap { g -> g.editor?.let { it.objs("widgets") + it.objs("modifiers") }.orEmpty() }
    .map { it.getValue("guest").jsonPrimitive.content }.toSet() + input.groups.flatMap { it.icons }.map { "dev.keliver.compose.material.icons.filled.${it.substringAfterLast('.')}" }
  val unknown = Regex("^import (dev\\.keliver\\.compose\\.\\S+)$", RegexOption.MULTILINE).findAll(input.workedScreen).map { it.groupValues[1] }
    .filter { it !in known && it !in input.workedScreenValueImports }.toList()
  require(unknown.isEmpty()) { "the worked screen imports names the catalog does not have (and llms.json does not list as values): $unknown" }
}
