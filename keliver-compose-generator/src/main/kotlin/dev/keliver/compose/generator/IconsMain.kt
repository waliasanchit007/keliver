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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * An icon group (MS4-19): `icons-core.json` and `icons-extended.json`. An icon is not a widget: the guest
 * sends the name of an `ImageVector` (`"Filled.Close"`), and the host resolves it. So an icon group has
 * no schema, no lock and no tags: a guest stub per name (an extension property on the guest's `Icons`
 * theme object) and a host resolver, an `IconResolver` over a `when` on the name, that links exactly the
 * listed icons. The list is the app's allowlist for the extended group.
 */
class IconsConfig(
  /** `icons-core` or `icons-extended`. */
  val group: String,
  /** The host resolver's object name (`IconsCore`). */
  val resolver: String,
  /** The host module's package; the resolver is `<hostPackage>.<resolver>`. */
  val hostPackage: String,
  /** The Compose artifact the host module depends on, in the file's header (`material-icons-core`). */
  val artifact: String,
  /** `Filled.Close`, `AutoMirrored.Filled.ArrowBack`: a theme and a name. */
  val icons: List<String>,
  /**
   * Whether every other icon of the artifact is a compile error with the way out (`Icons.Outlined.Home`, `Icons.Default.ArrowBack`)
   * instead of "unresolved reference 'outlined'". For material-icons-core (about 50 names in five styles); the extended artifact has
   * thousands, and its list is the app's.
   */
  val stubs: Boolean = false,
)

fun loadIconsConfig(file: File): IconsConfig {
  val o = Json.parseToJsonElement(file.readText()).jsonObject
  return IconsConfig(
    group = o.getValue("group").jsonPrimitive.content,
    resolver = o.getValue("resolver").jsonPrimitive.content,
    hostPackage = o.getValue("hostPackage").jsonPrimitive.content,
    artifact = o.getValue("artifact").jsonPrimitive.content,
    icons = o.getValue("icons").jsonArray.map { it.jsonPrimitive.content },
    stubs = o["stubs"]?.jsonPrimitive?.content == "true",
  )
}

/** The themes the guest's `Icons` mirror declares (keliver-compose-values). */
private val iconThemes = setOf("Filled", "Outlined", "Rounded", "AutoMirrored.Filled", "AutoMirrored.Outlined")

private val iconName = Regex("[A-Z][A-Za-z0-9]*")

/** What the config's list gets wrong: a theme the guest lacks, a malformed name, a repeat, or a name another group lists. */
fun iconsProblems(config: IconsConfig, others: List<IconsConfig> = emptyList()): List<String> = buildList {
  for (icon in config.icons) {
    val theme = icon.substringBeforeLast('.', "")
    val name = icon.substringAfterLast('.')
    if (theme !in iconThemes) add("${config.group}: $icon: the theme must be one of $iconThemes")
    if (!iconName.matches(name)) add("${config.group}: $icon: not an icon name")
  }
  config.icons.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { add("${config.group}: $it is listed twice") }
  for (o in others) {
    config.icons.intersect(o.icons.toSet()).forEach { add("${config.group}: $it is also in ${o.group} (a name belongs to one group)") }
  }
}

/** The class file Compose compiles an icon's extension property into: `Filled.Close` → `androidx/compose/material/icons/filled/CloseKt.class`. */
fun iconClassEntry(icon: String): String {
  val theme = icon.substringBeforeLast('.')
  val name = icon.substringAfterLast('.')
  return "androidx/compose/material/icons/" + theme.split('.').joinToString("/") { it.lowercase() } + "/" + name + "Kt.class"
}

/** The names in [config] that none of Compose's material-icons jars ([entries], their class file paths) has: a typo, or an icon that does not exist in that theme. */
fun iconsMissing(config: IconsConfig, entries: Set<String>): List<String> =
  config.icons.filter { iconClassEntry(it) !in entries }
    .map { "${config.group}: $it: no such icon in Compose's material-icons (expected ${iconClassEntry(it)})" }

/** The class file paths of [jars] (the material-icons-core and -extended desktop jars). */
fun iconJarEntries(jars: List<File>): Set<String> = buildSet {
  for (jar in jars) java.util.zip.ZipFile(jar).use { z -> z.entries().asSequence().forEach { add(it.name) } }
}

/** The icon corpus's file, in the guest and native sample folders (MS4-05a). */
const val ICON_CORPUS_FILE = "GeneratedIconCorpus.kt"

/** The file one group writes in each theme's package of the guest root. */
fun iconsGuestFile(config: IconsConfig) = "Generated" + config.resolver + ".kt"

/** Everything one icon group's generation writes: path under its root → text. */
class IconsOutput(val guest: Map<String, String>, val host: Map<String, String>)

private fun header(config: IconsConfig) =
  "// Generated by keliver-compose-generator. Do not edit:\n" +
    "// change keliver-compose-generator/${config.group}.json and run :keliver-compose-generator:generateComposeApiIcons.\n"

/** The themes of Compose's `Icons`, each an object of the guest's mirror too: what an icon that is not listed is a stub in. */
private val composeIconThemes = listOf("Filled", "Outlined", "Rounded", "TwoTone", "Sharp").let { styles -> styles + styles.map { "AutoMirrored.$it" } }

private val iconEntry = Regex("""androidx/compose/material/icons/((?:automirrored/)?[a-z]+)/([A-Z][A-Za-z0-9]*)Kt\.class""")

/** The icons of the artifact ([entries], its class file paths) that [config] does not list: `Outlined.Home`. */
fun iconsNotListed(config: IconsConfig, entries: Set<String>): List<String> {
  val themes = composeIconThemes.associateBy { it.lowercase().replace('.', '/') }
  return entries.mapNotNull { entry ->
    val (dir, name) = iconEntry.matchEntire(entry)?.destructured ?: return@mapNotNull null
    themes[dir]?.let { "$it.$name" }
  }.filter { it !in config.icons }.sorted()
}

/** The stub's message: the listed icon to use (the mirrored one, or the filled one), else how an icon gets into the app. */
private fun iconStubMessage(config: IconsConfig, icon: String): String {
  val name = icon.substringAfterLast('.')
  val use = listOf("AutoMirrored.Filled.$name", "Filled.$name").firstOrNull { it in config.icons }
  val why = when {
    use == "AutoMirrored.Filled.$name" && icon == "Filled.$name" -> "Compose deprecates it for the mirrored one"
    use != null -> "the host draws an icon by its name, from its own list, which has this one filled only"
    else -> "the host draws an icon by its name, from its own list, and this one is not on it"
  }
  return "Keliver: `Icons.$icon` is not in the guest: $why. " +
    if (use != null) "Use `Icons.$use`." else "Use an icon of docs/agent/icons-core.md, or AsyncImage."
}

/** The guest stubs and the host resolver of [config]; [entries] (the artifact's class file paths) is what its stubs are made of. */
fun generateIcons(config: IconsConfig, entries: Set<String> = emptySet()): IconsOutput {
  val guest = linkedMapOf<String, String>()
  val byTheme = config.icons.groupBy { it.substringBeforeLast('.') }
  val stubsByTheme = (if (config.stubs) iconsNotListed(config, entries) else emptyList()).groupBy { it.substringBeforeLast('.') }
  for (theme in (byTheme.keys + stubsByTheme.keys).toSortedSet()) {
    val icons = byTheme[theme].orEmpty()
    val pkg = "dev.keliver.compose.material.icons." + theme.split('.').joinToString(".") { it.lowercase() }
    val text = buildString {
      append(header(config))
      append("@file:Suppress(\"ktlint\", \"RedundantVisibilityModifier\", \"unused\")\n\n")
      append("package $pkg\n\n")
      for (icon in icons.sorted()) {
        val n = icon.substringAfterLast('.')
        append("public val dev.keliver.compose.material.icons.Icons.$theme.$n: dev.keliver.compose.ui.graphics.vector.ImageVector\n")
        append("  get() = dev.keliver.compose.ui.graphics.vector.ImageVector(\"$icon\")\n\n")
      }
      for (icon in stubsByTheme[theme].orEmpty()) {
        append("@Deprecated(\"${iconStubMessage(config, icon)}\", level = DeprecationLevel.ERROR)\n@dev.keliver.compose.KeliverErrorStub\n")
        append("public val dev.keliver.compose.material.icons.Icons.$icon: dev.keliver.compose.ui.graphics.vector.ImageVector\n")
        append("  get() = throw UnsupportedOperationException()\n\n")
      }
    }
    guest[pkg.replace('.', '/') + "/" + iconsGuestFile(config)] = text.trimEnd() + "\n"
  }
  val host = buildString {
    append(header(config))
    append("@file:Suppress(\"ktlint\", \"RedundantVisibilityModifier\", \"unused\", \"DEPRECATION\", \"ktlint:standard:import-ordering\")\n\n")
    append("package ${config.hostPackage}\n\n")
    for (icon in config.icons.sorted()) {
      val theme = icon.substringBeforeLast('.')
      val n = icon.substringAfterLast('.')
      // The same simple name in two themes is fine: the extension is picked by its receiver.
      append("import androidx.compose.material.icons.${theme.split('.').joinToString(".") { it.lowercase() }}.$n\n")
    }
    append("import androidx.compose.material.icons.Icons\n")
    append("import androidx.compose.ui.graphics.vector.ImageVector\n")
    append("import dev.keliver.compose.core.composeui.IconResolver\n\n")
    append("/** The icons of `${config.group}` (Compose's ${config.artifact}), by the name a guest sends. */\n")
    append("public object ${config.resolver} : IconResolver {\n")
    append("  /** Every name this group resolves. */\n")
    append("  public val names: Set<String> = setOf(\n")
    for (icon in config.icons.sorted()) append("    \"$icon\",\n")
    append("  )\n\n")
    append("  override fun resolve(name: String): ImageVector? = when (name) {\n")
    for (icon in config.icons.sorted()) append("    \"$icon\" -> Icons.$icon\n")
    append("    else -> null\n  }\n}\n")
  }
  return IconsOutput(guest, mapOf("${config.hostPackage.replace('.', '/')}/Generated.kt" to host))
}

/** `--icons --config <icons-x.json> --icon-jars <group material-icons jar> [--others <icons-y.json,…>] --out-guest <root> --out-host <root> [--check]`. */
fun runIcons(args: List<String>): List<String> {
  fun arg(name: String) = args[args.indexOf(name) + 1]
  val check = "--check" in args
  val config = loadIconsConfig(File(arg("--config")))
  val jarsIndex = args.indexOf("--icon-jars")
  if (jarsIndex < 0 || jarsIndex + 1 >= args.size || args[jarsIndex + 1].startsWith("--")) {
    return listOf("${config.group}: --icon-jars <path> is required to validate icons against this group's material-icons artifact")
  }
  val jars = args[jarsIndex + 1].split(File.pathSeparator).filter { it.isNotEmpty() }.map { File(it) }
  if (jars.isEmpty()) {
    return listOf("${config.group}: --icon-jars <path> must name this group's material-icons artifact")
  }
  val others = if ("--others" in args) arg("--others").split(',').filter { it.isNotEmpty() }.map { loadIconsConfig(File(it)) } else emptyList()
  val problems = iconsProblems(config, others).toMutableList()
  val entries = iconJarEntries(jars)
  problems += iconsMissing(config, entries)
  if (problems.isNotEmpty()) return problems
  val out = generateIcons(config, entries)
  val guestRoot = File(arg("--out-guest"))
  val hostRoot = File(arg("--out-host"))
  val expected = buildMap {
    for ((path, text) in out.guest) put(File(guestRoot, path), text)
    for ((path, text) in out.host) put(File(hostRoot, path), text)
    // MS4-05a: the group's same-source corpus (one sample per icon) and its coverage report.
    if ("--out-samples" in args) {
      val corpus = iconsCorpus(config)
      put(File(arg("--out-samples"), "guest/$ICON_CORPUS_FILE"), corpus.guest)
      put(File(arg("--out-samples"), "native/$ICON_CORPUS_FILE"), corpus.native)
      if ("--out-corpus-report" in args) put(File(arg("--out-corpus-report")), corpus.report)
    }
  }
  // Only this group's own files are looked at: its guest file name, and the host's Generated.kt.
  val stale = (guestRoot.walk().filter { it.name == iconsGuestFile(config) } + hostRoot.walk().filter { it.name == "Generated.kt" })
    .filter { it !in expected }.toList()
  if (check) {
    for ((file, text) in expected) if (!file.exists() || file.readText() != text) problems += "$file is out of date"
    stale.forEach { problems += "$it is stale" }
    if (problems.isEmpty()) println("checkComposeApi: up to date (icon group ${config.group}, ${config.icons.size} icons)")
  } else {
    stale.forEach { it.delete() }
    for ((file, text) in expected) {
      file.parentFile.mkdirs()
      file.writeText(text)
    }
    println("generated icon group ${config.group}: ${config.icons.size} icons")
  }
  return problems
}
