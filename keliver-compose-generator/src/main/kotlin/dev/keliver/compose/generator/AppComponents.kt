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
@file:OptIn(CoreEnvironmentDeprecation::class)

package dev.keliver.compose.generator

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jetbrains.kotlin.CoreEnvironmentDeprecation
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * App components (MS4-11, docs/COMPOSE_GENERATOR_DESIGN.md §27): an app's own multiplatform composables,
 * marked `@KeliverAppComponent`, generated into a group of the app's (dependency tag 100 in the app's own
 * root) by the `dev.keliver.app-components` Gradle plugin, with the lock in the app's repository.
 *
 * The functions are found by a source scan of every source set (so one declared outside commonMain is
 * seen, and refused with its reason); their signatures come from the module's compiled JVM classes, as
 * Compose's come from its desktop jars (§1); their defaults and KDoc from the commonMain sources.
 */
object AppComponents {
  const val ANNOTATION = "dev.keliver.compose.annotations.KeliverAppComponent"

  /** The source set an app component must be declared in. */
  const val COMMON = "commonMain"

  /** The first dependency tag of an app's groups in its root: below it every tag is Keliver's (§27). */
  const val FIRST_APP_TAG = 100

  /** The group every app group is based on: its renderers use core's runtime, as coil's do (MS4-03). */
  const val BASE = "dev.keliver.compose.core"

  /**
   * The drawing layers of a component whose annotation names none (`KeliverAppComponent.drawingLayers`'s default): 2, 22 units, 51
   * on a path, so one may nest up to four real layers per level before Android's drawing thread ends (about 215).
   */
  const val DEFAULT_DRAWING_LAYERS = 2

  /** The most a component may declare (keliver-tooling-schema's parser refuses more). */
  const val MAX_DRAWING_LAYERS = 16

  /**
   * Keliver's groups at Keliver's dependency tags (keliver-compose-generator/root.json): an app's root
   * lists them at these tags, so a bundle built against `KeliverCompose` encodes the same on the app's.
   */
  val keliverGroups: Map<String, Pair<Int, String>> = mapOf(
    "core" to (10 to "dev.keliver.compose.core.KeliverComposeCore"),
    "coil" to (17 to "dev.keliver.compose.coil.KeliverComposeCoil"),
    // The optional Material 3 groups (SIZE_OPTIONS step 3, #385); the product root lists them at these tags.
    "material3pickers" to (18 to "dev.keliver.compose.material3pickers.KeliverComposeMaterial3Pickers"),
    "material3overlays" to (19 to "dev.keliver.compose.material3overlays.KeliverComposeMaterial3Overlays"),
  )
}

/** One `@KeliverAppComponent` function the scan found: where it is, and what disqualifies it (empty: nothing). */
data class FoundComponent(
  val pkg: String,
  val name: String,
  val sourceSet: String,
  /** The file, relative to its source set's root, for messages. */
  val path: String,
  val line: Int,
  val paramNames: List<String>,
  /**
   * Each parameter's type as a simple class name (`Int`, `Color`; nullability, generics and packages
   * dropped), or null for a function type: the `name:Type` form of a spec (ApiReader.find), which tells
   * overloads that differ only in a type apart (M2).
   */
  val paramTypes: List<String?>,
  val refusals: List<String>,
  /** The wildcard imports of its file (`androidx.compose.material3` for `import androidx.compose.material3.*`). */
  val starImports: List<String> = emptyList(),
  /** The annotation's `drawingLayers`: [AppComponents.DEFAULT_DRAWING_LAYERS] when it names none. */
  val drawingLayers: Int = AppComponents.DEFAULT_DRAWING_LAYERS,
) {
  val fq: String get() = if (pkg.isEmpty()) name else "$pkg.$name"
}

/** What one scan of a module's source sets found. */
class AppScan(
  val components: List<FoundComponent>,
  /** Every file of commonMain, by package path, for the sources jar [SourceReader] reads. */
  val commonFiles: List<Pair<String, String>>,
  /**
   * The app's own top-level declarations in commonMain (fully qualified → its visibility word, `public`
   * when none is written). A default expression that names one cannot be copied into the guest stub (the
   * guest has no such name) or, when it is private or internal, into the host module (M4).
   */
  val topLevel: Map<String, String> = emptyMap(),
)

/** `Int` for `Int`, `Int?`, `kotlin.collections.List<Int>`; null for a function type (see [FoundComponent.paramTypes]). */
internal fun simpleTypeName(text: String?): String? {
  val t = text?.replace(Regex("@[A-Za-z.]+(\\([^)]*\\))?\\s*"), "")?.trim()?.removeSuffix("?")?.trim() ?: return null
  if ("->" in t || t.startsWith("(")) return null
  return t.substringBefore('<').substringAfterLast('.').takeIf { it.isNotEmpty() }
}

/**
 * Finds every function annotated `@KeliverAppComponent` in [sourceSets] (name → its root directories).
 * The annotation is ours when its name resolves to [AppComponents.ANNOTATION]: written out in full,
 * imported (by name, alias or star), or used inside its own package.
 */
fun scanAppComponents(sourceSets: Map<String, List<File>>): AppScan {
  val disposable = Disposer.newDisposable()
  try {
    val env = KotlinCoreEnvironment.createForProduction(disposable, CompilerConfiguration.create(), EnvironmentConfigFiles.JVM_CONFIG_FILES)
    val factory = KtPsiFactory(env.project)
    val found = mutableListOf<FoundComponent>()
    val commonFiles = mutableListOf<Pair<String, String>>()
    val topLevel = linkedMapOf<String, String>()
    for ((set, root) in sourceSets.toSortedMap().flatMap { (set, roots) -> roots.map { set to it } }) {
      if (!root.isDirectory) continue
      for (file in root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.sortedBy { it.path }) {
        val text = file.readText()
        val kt = factory.createFile(file.name, text)
        val pkg = kt.packageFqName.asString()
        val rel = file.relativeTo(root).path
        if (set == AppComponents.COMMON) {
          // A second file of the same name in the package (another source directory) keeps its own entry.
          val base = "${pkg.replace('.', '/')}/${file.name}".removePrefix("/")
          commonFiles += (if (commonFiles.any { it.first == base }) "${base.removeSuffix(".kt")}_${commonFiles.size}.kt" else base) to text
          for (d in kt.declarations.filterIsInstance<KtNamedDeclaration>()) {
            val visibility = listOf(KtTokens.PRIVATE_KEYWORD, KtTokens.INTERNAL_KEYWORD).firstOrNull { d.hasModifier(it) }?.value ?: "public"
            d.name?.let { topLevel[if (pkg.isEmpty()) it else "$pkg.$it"] = visibility }
          }
        }
        val names = annotationNames(kt)
        for (fn in kt.collectDescendantsOfType<KtNamedFunction>()) {
          val entry = fn.annotationEntries.firstOrNull { it.shortName?.asString() in names || it.typeReference?.text == AppComponents.ANNOTATION }
            ?: continue
          val line = text.substring(0, fn.textOffset).count { it == '\n' } + 1
          val layers = drawingLayersOf(entry, (fn.fqName?.asString() ?: fn.name).toString())
          found += FoundComponent(
            pkg = pkg,
            name = fn.name ?: "<anonymous>",
            sourceSet = set,
            path = rel,
            line = line,
            paramNames = fn.valueParameters.map { it.name ?: "_" },
            paramTypes = fn.valueParameters.map { simpleTypeName(it.typeReference?.text) },
            refusals = refusals(fn, set, rel) + listOfNotNull(layers.refusal),
            starImports = kt.importDirectives.filter { it.isAllUnder }.mapNotNull { it.importedFqName?.asString() },
            drawingLayers = layers.count,
          )
        }
      }
    }
    return AppScan(found, commonFiles, topLevel)
  } finally {
    Disposer.dispose(disposable)
  }
}

/** An annotation's `drawingLayers` (the default when it names none), or a refusal and the default. */
internal class FoundLayers(val count: Int, val refusal: String?)

/**
 * `@KeliverAppComponent(drawingLayers = n)` or `@KeliverAppComponent(n)`: [n] must be a whole number written out, in
 * 0..[AppComponents.MAX_DRAWING_LAYERS]. Nothing named is the default, never 0: a component that says nothing may nest layers.
 */
internal fun drawingLayersOf(entry: KtAnnotationEntry, fq: String): FoundLayers {
  val default = AppComponents.DEFAULT_DRAWING_LAYERS
  val args = entry.valueArguments
  val arg = args.firstOrNull { it.getArgumentName()?.asName?.asString() == "drawingLayers" }
    ?: args.firstOrNull { it.getArgumentName() == null }
    ?: return FoundLayers(default, null)
  val text = arg.getArgumentExpression()?.text?.trim().orEmpty()
  val value = if (Regex("-?\\s*\\d[\\d_]*").matches(text)) text.replace("_", "").replace(" ", "").toIntOrNull() else null
  return when {
    value == null -> FoundLayers(
      default,
      "$fq: @KeliverAppComponent(drawingLayers = $text) is not a number written out: write the count itself (0 to " +
        "${AppComponents.MAX_DRAWING_LAYERS}), so the generator can read it and the lock can keep it",
    )
    value !in 0..AppComponents.MAX_DRAWING_LAYERS -> FoundLayers(
      default,
      "$fq: @KeliverAppComponent(drawingLayers = $value) is outside 0..${AppComponents.MAX_DRAWING_LAYERS}: count the drawing " +
        "layers the function nests around its content (each clip, graphicsLayer, shadow, Surface or scroll)",
    )
    else -> FoundLayers(value, null)
  }
}

/** The simple names under which [AppComponents.ANNOTATION] can be written in [file]. */
private fun annotationNames(file: KtFile): Set<String> {
  val simple = AppComponents.ANNOTATION.substringAfterLast('.')
  val pkg = AppComponents.ANNOTATION.substringBeforeLast('.')
  val names = mutableSetOf<String>()
  // (Written out in full, `@dev.keliver…KeliverAppComponent`: matched by the entry's type text in the scan.)
  if (file.packageFqName.asString() == pkg) names += simple
  for (d in file.importDirectives) {
    val fq = d.importedFqName?.asString() ?: continue
    when {
      d.isAllUnder && fq == pkg -> names += simple
      fq == AppComponents.ANNOTATION -> names += d.aliasName ?: simple
    }
  }
  return names
}

/** Why [fn], annotated in source set [set], cannot be an app component (empty when it can). */
private fun refusals(fn: KtNamedFunction, set: String, path: String): List<String> = buildList {
  val fq = (fn.fqName?.asString() ?: fn.name).toString()
  if (set != AppComponents.COMMON) {
    add(
      "$fq is declared in $set ($path): an app component must be declared in commonMain, because the host " +
        "renderers are common code that the Android host, the iOS host and the editor's wasm canvas all call",
    )
  }
  if (fn.parent !is KtFile) add("$fq is a member of a class: an app component is a top-level function")
  if (fn.receiverTypeReference != null) add("$fq has a receiver (${fn.receiverTypeReference!!.text}): an app component takes no receiver")
  if (fn.typeParameters.isNotEmpty()) add("$fq has type parameters: an app component's parameter types are fixed")
  val visibility = listOf(KtTokens.PRIVATE_KEYWORD, KtTokens.INTERNAL_KEYWORD, KtTokens.PROTECTED_KEYWORD).firstOrNull { fn.hasModifier(it) }
  if (visibility != null) add("$fq is ${visibility.value}: an app component is public, because the host renderers call it from another module")
  if (fn.annotationEntries.none { it.shortName?.asString() == "Composable" }) add("$fq is not @Composable: an app component is a composable function")
  val returns = fn.typeReference?.text?.trim()
  if (returns != null && returns != "Unit" && returns != "kotlin.Unit") add("$fq returns $returns: an app component returns Unit")
  if (fn.hasModifier(KtTokens.EXPECT_KEYWORD)) add("$fq is an expect function: declare the composable itself in commonMain")
}

/** The arguments of one app run: what the plugin's task passes (see [appComponentsMain] for the flags). */
class AppArgs(
  val group: String,
  val schemaPackage: String,
  val schemaName: String,
  val lock: File,
  val sourceSets: Map<String, List<File>>,
  val classpath: List<File>,
  val outSchema: File,
  val outGuest: File,
  val outHost: File,
  val outEditor: File,
  /** The app's root (§27): its package, name, lock and output root; null for no root. */
  val rootPackage: String?,
  val rootName: String?,
  val rootLock: File?,
  val outRootSchema: File?,
  /** Keliver's groups the app's root lists (`core` always; `coil` when the app ships Coil). */
  val keliverGroups: List<String> = listOf("core"),
  val check: Boolean,
) {
  companion object {
    fun parse(args: List<String>): AppArgs {
      fun arg(name: String) = args.getOrNull(args.indexOf(name) + 1)?.takeIf { name in args } ?: error("missing $name")
      fun opt(name: String) = if (name in args) arg(name) else null
      // `--source-set <name>=<dir>`, once per directory (a source set may have several).
      val sets = args.withIndex().filter { it.value == "--source-set" }.map { (i, _) -> args[i + 1] }
        .groupBy({ it.substringBefore('=') }, { File(it.substringAfter('=')) })
      return AppArgs(
        group = arg("--group"),
        schemaPackage = arg("--schema-package"),
        schemaName = arg("--schema-name"),
        lock = File(arg("--lock")),
        sourceSets = sets,
        classpath = arg("--classpath").split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File),
        outSchema = File(arg("--out-schema")),
        outGuest = File(arg("--out-guest")),
        outHost = File(arg("--out-host")),
        outEditor = File(arg("--out-editor")),
        rootPackage = opt("--root-package"),
        rootName = opt("--root-name"),
        rootLock = opt("--root-lock")?.let(::File),
        outRootSchema = opt("--out-root-schema")?.let(::File),
        keliverGroups = opt("--keliver-groups")?.split(',')?.filter { it.isNotEmpty() } ?: listOf("core"),
        check = "--check" in args,
      )
    }
  }
}

/** What one app run found: [problems] refuse it (nothing is written); [summary] is printed otherwise. */
class AppRun(val problems: List<String>, val summary: String)

/**
 * The generated header names the app's task, not this repository's config (§27). [isOwnGenerated] recognises a
 * group's own files by this wording: change both together (AppComponentsTest's stale-file test copies a real
 * generated file, so it fails if the replace below stops matching).
 */
private fun appHeader(text: String, args: AppArgs): String = text
  .replace(
    "// Generated by keliver-compose-generator from Compose's API and sources. Do not edit:\n" +
      "// change keliver-compose-generator/${args.group}.json and run :keliver-compose-generator:generateComposeApi.\n",
    "// Generated by keliver-compose-generator from the app's @KeliverAppComponent functions. Do not edit:\n" +
      "// change those functions and run generateKeliverAppComponents (plugin dev.keliver.app-components).\n",
  )
  .replace("(lock level in keliver-compose-generator/${args.group}.lock.json)", "(app components; lock level in ${args.lock.name})")
  .replace("keliver-compose-generator/${args.rootGroup}.json", "the app's root (plugin dev.keliver.app-components)")
  .replace("keliver-compose-generator/${args.rootGroup}.lock.json", args.rootLock?.name ?: "")

private val AppArgs.rootGroup: String get() = "$group-root"

private val widgetInSchema = Regex("""@Widget\((\d+)\)\s*\npublic data class (\w+)\(([\s\S]*?)\n\)""")
private val memberInSchema = Regex("""@(?:Property|Children)\((\d+)\) val (\w+)""")

/**
 * The checked-in schema records every tag a second time (§27). A lock that disagrees with it was edited
 * by hand (a renumbered entry, a removed one, or a lock deleted and started again): refused before a
 * generation writes sources that agree with the edited lock.
 */
fun crossCheckSchema(lock: Lock, schemaFile: File): List<String> {
  if (!schemaFile.exists()) return emptyList()
  val byName = lock.widgets.values.associateBy { it.name }
  return buildList {
    for (m in widgetInSchema.findAll(schemaFile.readText())) {
      val tag = m.groupValues[1].toInt()
      val name = m.groupValues[2]
      val entry = byName[name]
      when {
        entry == null -> add("the checked-in schema has $name (widget tag $tag) and the lock has no entry for it: the lock was edited or deleted by hand; restore it from version control")
        entry.tag != tag -> add("the lock gives $name widget tag ${entry.tag}, the checked-in schema $tag: the lock was edited by hand (tags are on the wire of every bundle built with them); restore it from version control")
        else -> for (p in memberInSchema.findAll(m.groupValues[3])) {
          val pTag = p.groupValues[1].toInt()
          val lockTag = entry.params[p.groupValues[2]] ?: continue
          if (lockTag != pTag) add("the lock gives $name.${p.groupValues[2]} tag $lockTag, the checked-in schema $pTag: the lock was edited by hand; restore it from version control")
        }
      }
    }
  }
}

/**
 * One app run (generation or, with `--check`, the staleness check). Writes nothing unless every component
 * is accepted and the lock changes only by appends; never exits, so a test can drive it.
 */
fun runAppComponents(args: AppArgs): AppRun {
  require(args.sourceSets.isNotEmpty()) { "no --source-set given" }
  val problems = mutableListOf<String>()
  val scan = scanAppComponents(args.sourceSets)
  for (c in scan.components) problems += c.refusals.map { "refused: $it" }
  val accepted = scan.components.filter { it.refusals.isEmpty() }
  if (problems.isNotEmpty()) return AppRun(problems, "")

  val oldLock = if (args.lock.exists()) lockJson.decodeFromString(Lock.serializer(), args.lock.readText()) else Lock(args.group)
  if (oldLock.group != args.group) return AppRun(listOf("${args.lock} is group ${oldLock.group}, the plugin's group is ${args.group}"), "")
  val schemaFile = File(args.outSchema, "${args.schemaPackage.replace('.', '/')}/Generated.kt")
  problems += crossCheckSchema(oldLock, schemaFile)
  if (problems.isNotEmpty()) return AppRun(problems, "")
  // L1: a missing lock is a first run only when nothing of the group exists. With the root's lock listing the
  // group, or a generated file of the group on disk, it was deleted (with the schema, so the cross-check above
  // could not see it) and regenerating would start again at level 1 with new tags.
  if (!args.lock.exists()) {
    val groupType = "${args.schemaPackage}.${args.schemaName}"
    val rootLists = args.rootLock?.takeIf { it.exists() }?.let { groupType in lockJson.decodeFromString(RootLock.serializer(), it.readText()).dependencies } == true
    val files = listOfNotNull(args.outSchema, args.outGuest, args.outHost).flatMap { r -> r.walk().filter(::isOwnGenerated).toList() }
    if (rootLists || files.isNotEmpty()) {
      return AppRun(
        listOf(
          "the lock ${args.lock} is missing, but " + (if (rootLists) "the app's root lock lists $groupType" else "generated files of the group exist (${files.first()})") +
            ": it was deleted or moved. Restore it from version control; regenerating would start again at level 1 with new tags that old bundles do not know. " +
            "To start over on purpose, before any release of this app: delete the group's generated files and the root lock as well",
        ),
        "",
      )
    }
  }

  // The commonMain sources, as a sources jar laid out as SourceReader reads Compose's (`commonMain/<pkg path>/<file>`).
  val sourcesJar = Files.createTempFile("keliver-app-sources", ".jar").toFile()
  try {
    ZipOutputStream(sourcesJar.outputStream()).use { zip ->
      for ((path, text) in scan.commonFiles) {
        zip.putNextEntry(ZipEntry("${AppComponents.COMMON}/$path"))
        zip.write(text.encodeToByteArray())
        zip.closeEntry()
      }
    }
    // Overloads that share a name and parameter names are told apart by their types (`name:Type`, M2): only
    // the colliding ones carry types, so a spec that is unique stays as it was.
    val untyped = accepted.map { c -> "${c.fq}(${c.paramNames.joinToString(",")})" }
    val colliding = untyped.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    val specs = accepted.zip(untyped).map { (c, plain) ->
      if (plain !in colliding) {
        plain
      } else {
        "${c.fq}(${c.paramNames.zip(c.paramTypes).joinToString(",") { (n, t) -> if (t == null) n else "$n:$t" }})"
      }
    }
    val ambiguous = specs.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
    if (ambiguous.isNotEmpty()) {
      return AppRun(ambiguous.map { "refused: $it: two app components share a name, parameter names and types; rename a parameter of the NEW one (a rename of the old one is a removal)" }, "")
    }

    val api = ApiReader(args.classpath)
    val src = SourceReader(listOf(sourcesJar))
    val decls = mutableListOf<DeclInfo>()
    val layersByKey = mutableMapOf<String, Int>()
    for ((c, spec) in accepted.zip(specs)) {
      val d = runCatching { api.find(spec) }.getOrElse {
        val why = it.message.orEmpty()
        problems += "refused: ${c.fq} could not be read from the module's compiled JVM classes ($why): the generator reads an app " +
          "component's signature from them, as it reads Compose's desktop jars" +
          if ("no classes in package" in why || "0 public declarations" in why || ApiReader.NO_NAMED_MATCH in why) "; if the module has no jvm() target, add one (or use a small components module that has), and build it" else ""
        null
      } ?: continue
      src.complete(d)
      // M4, F2, F3: a default is copied into the guest stub, so every name it starts from must be one the guest has.
      for (p in d.params) {
        val text = p.defaultText?.takeIf { !isLiteralDefault(it) } ?: continue
        problems += defaultProblems(c, d, p.name, text, scan.topLevel)
      }
      decls += d
      layersByKey[d.key] = c.drawingLayers
    }
    if (problems.isNotEmpty()) return AppRun(problems, "")

    fun appConfig(drawingLayers: DrawingLayersConfig?) = Config(
      group = args.group,
      schemaPackage = args.schemaPackage,
      schemaName = args.schemaName,
      dependencies = emptyList(),
      declarations = specs,
      errors = emptyList(),
      typeMessages = emptyMap(),
      icons = emptyList(),
      extras = emptyList(),
      base = AppComponents.BASE,
      composeGroupMarker = false,
      drawingLayers = drawingLayers,
    ).also { it.input = "the app's compiled JVM classes and its commonMain sources" }
    val config = appConfig(null)

    // The plan first, on a throwaway lock: an app component may not lose a parameter, as a Compose overload
    // may (the guest would lose part of the app's API without being told), and is never an error stub.
    val defaults = DefaultsMirror(api, src, args.classpath, emptyMap())
    for (d in decls) for (p in d.params) p.defaultText?.let { defaults.resolve(it, d.imports, d.pkg) }
    // plan() reports a hidden overload it cannot map with an exception worded for Compose: a refusal here.
    val plans = runCatching { plan(config, decls, LockBuilder(oldLock), defaults) }.getOrElse {
      problems += "refused: ${it.message?.lineSequence()?.firstOrNull().orEmpty()}. An app overload kept as @Deprecated(level = HIDDEN) must already be in the lock, " +
        "and be called by a visible overload of the same name that takes all its parameters (the new one may add parameters with defaults)"
      emptyList()
    }
    for (p in plans) {
      val fq = "${p.decl.pkg}.${p.decl.name}"
      when (p) {
        is Plan.ErrorStub -> problems += "refused: $fq: ${p.message.removePrefix("Keliver: ")}"
        is Plan.Generated -> {
          for (c in p.dropped) problems += "refused: $fq: ${dropMessage(config, c).removePrefix("Keliver: ")}"
          // F1: a hidden overload's renderer passes its own values to the visible one, so a parameter both have must keep its type.
          p.successor?.let { s ->
            for (hp in p.decl.params) {
              val sp = s.params.firstOrNull { it.name == hp.name } ?: continue
              if (sp.type.canonical() != hp.type.canonical()) {
                problems += "refused: $fq: the HIDDEN overload's '${hp.name}' is ${hp.type.canonical()} and its visible successor's is ${sp.type.canonical()}: " +
                  "the renderer would pass one to the other. Leave the old overload as a plain annotated overload (both are generated, each with its own tag); " +
                  "HIDDEN is for a new overload that only adds parameters with defaults"
              }
            }
          }
        }
      }
    }
    if (problems.isNotEmpty()) return AppRun(problems, "")

    // Every component's drawing layers, as its annotation says (the default when it names none), into the schema's
    // @DrawingLayers, and into the lock: a released host weighs by them, so a count is never raised (checkAppendOnly).
    val generated = plans.filterIsInstance<Plan.Generated>()
    fun layersOf(p: Plan.Generated) = layersByKey[p.decl.key] ?: AppComponents.DEFAULT_DRAWING_LAYERS
    val layered = appConfig(
      DrawingLayersConfig(
        layers = generated.filter { layersOf(it) > 0 }.map {
          DrawingLayersEntry(it.entry.name, layersOf(it), "@KeliverAppComponent(drawingLayers = ${layersOf(it)})")
        },
        plain = generated.filter { layersOf(it) == 0 }.map { it.entry.name },
      ),
    )
    val out = generate(layered, oldLock, args.classpath, listOf(sourcesJar))
    val outLock = out.lock.copy(
      widgets = out.lock.widgets.mapValues { (key, entry) ->
        entry.copy(drawingLayers = layersByKey[key] ?: entry.drawingLayers ?: AppComponents.DEFAULT_DRAWING_LAYERS)
      },
    )

    // Removed: a key of the old lock that no annotated function has any more (deleted, unannotated, or a
    // changed signature, which is a new key). Old bundles still send its tag.
    val keys = decls.map { it.key }.toSet()
    for ((key, entry) in oldLock.widgets) {
      if (key !in keys) {
        problems += "app component $key (${entry.name}, widget tag ${entry.tag}, since level ${entry.since}) was removed: " +
          "bundles built since level ${entry.since} still send its tag. Keep it, annotated. To change its signature, keep the old one " +
          "beside the new one: as @Deprecated(level = DeprecationLevel.HIDDEN) when the new one only adds parameters with defaults " +
          "(Compose's pattern; its renderer then calls the new one), or as a plain annotated overload when a parameter's type changes " +
          "(both are generated, each with its own tag)"
      }
    }
    problems += checkAppendOnly(oldLock, outLock)

    val expected = linkedMapOf<File, String>()
    for ((path, text) in out.schema) expected[File(args.outSchema, path)] = appHeader(text, args)
    for ((path, text) in out.guest) expected[File(args.outGuest, path)] = appHeader(text, args)
    for ((path, text) in out.host) expected[File(args.outHost, path)] = appHeader(text, args)
    // MS4-23 (design §33, the §27 hook): the app group's ComposeApi constants at its tag in the app's root, so the
    // guest's manifest step reads the app lock's level from the stubs, not from another project's lock file.
    val appKey = "${AppComponents.FIRST_APP_TAG}"
    val appWhat = "the app's components group ${args.group} (${args.lock.name})"
    val pkg = args.schemaPackage
    ComposeApiEmit.guest(header(args.group), "${ComposeApiEmit.dir(pkg)}/api/Generated.kt", "$pkg.api", appWhat, appKey, out.lock.level)
      .let { (path, text) -> expected[File(args.outGuest, path)] = appHeader(text, args) }
    ComposeApiEmit.host(header(args.group), "${ComposeApiEmit.dir(pkg)}/composeui/api/Generated.kt", "$pkg.composeui.api", appWhat, appKey, out.lock.level)
      .let { (path, text) -> expected[File(args.outHost, path)] = appHeader(text, args) }
    expected[args.outEditor] = out.editor
    expected[args.lock] = lockJson.encodeToString(Lock.serializer(), outLock) + "\n"

    val roots = listOf(args.outSchema, args.outGuest, args.outHost)
    var rootSummary = ""
    if (args.rootPackage != null) {
      val root = appRoot(args)
      problems += root.problems
      expected.putAll(root.files)
      rootSummary = root.summary
    }
    // M1: only the group's own files can be stale: those whose header says this generator wrote them for an
    // app. An unrelated Generated.kt in a shared directory (another generator's, Keliver's own) is left alone.
    val stale = (roots + listOfNotNull(args.outRootSchema)).distinct()
      .flatMap { r -> r.walk().filter(::isOwnGenerated).toList() }
      .filter { it !in expected }

    if (args.check) {
      for ((file, text) in expected) if (!file.exists() || file.readText() != text) problems += "$file is out of date"
      stale.forEach { problems += "$it is stale" }
      return AppRun(problems, "checkKeliverAppComponents: up to date (group ${args.group}, level ${out.lock.level}, ${out.lock.widgets.size} components$rootSummary)")
    }
    if (problems.isEmpty()) {
      stale.forEach { it.delete() }
      for ((file, text) in expected) {
        file.parentFile.mkdirs()
        file.writeText(text)
      }
    }
    return AppRun(problems, "generated app components ${args.group}: level ${out.lock.level}, ${out.lock.widgets.size} components$rootSummary")
  } finally {
    sourcesJar.delete()
  }
}

private val kotlinBuiltins = setOf(
  "null", "true", "false", "this", "it", "if", "else", "when", "is", "in", "as", "return", "object", "fun",
  "listOf", "emptyList", "mutableListOf", "setOf", "emptySet", "mapOf", "emptyMap", "arrayOf", "pairOf", "lazy", "minOf", "maxOf",
  "Pair", "Triple", "List", "Map", "Set", "Array", "String", "Int", "Long", "Float", "Double", "Boolean", "Char", "Byte", "Short", "Unit", "Any", "Nothing",
)

/** The identifiers a default expression starts from: not after a `.` or a word character, not a named-argument label, not in a string. */
internal fun rootIdentifiers(expr: String): List<String> {
  val code = expr.replace(Regex("\"(?:[^\"\\\\]|\\\\.)*\""), "\"\"")
  return Regex("""(?<![\w.])[A-Za-z_][A-Za-z0-9_]*(?!\w)(?!\s*=[^=])""").findAll(code).map { it.value }.distinct().toList()
}

/**
 * Why a default expression of [fn]'s parameter cannot be copied into the guest stub (and, for the app's own private or
 * internal names, into the host module), or empty. The stub copies the text, so each root identifier must be a parameter
 * (an earlier one), a Kotlin builtin, or resolve to `kotlin.*` or a Compose declaration the guest mirrors
 * (`androidx.compose.*`): through an explicit import, or a wildcard one when every wildcard import is Compose or Kotlin.
 * Anything else is refused by name, including a declaration of another module of the app (a design system's
 * `AppSpacing.medium`): the guest module cannot see it. A conservative rule: a Compose name that is not imported at all
 * and sits beside a non-Compose wildcard import is refused too.
 */
internal fun defaultProblems(c: FoundComponent, d: DeclInfo, param: String, text: String, topLevel: Map<String, String>): List<String> = buildList {
  val params = d.params.map { it.name }.toSet()
  fun refuse(id: String, what: String, hostToo: Boolean = false) = add(
    "refused: ${c.fq}: parameter '$param' defaults to `$text`, which names $what: the generated stubs copy a default expression, " +
      "and the guest has no such name" + (if (hostToo) " (the host renderer, in another module, cannot see it either)" else "") +
      ". Use a literal or a Compose value as the default (`MaterialTheme.colorScheme.primary`, `Color.Red`), or take it as a parameter without one",
  )
  for (id in rootIdentifiers(text)) {
    if (id in params || id in kotlinBuiltins || id == c.name) continue
    val explicit = d.imports[id]
    val fq = explicit ?: (if (d.pkg.isEmpty()) id else "${d.pkg}.$id")
    val own = topLevel[fq]
    when {
      own != null -> refuse(id, "${if (own == "public") "the app's own" else "the app's $own"} `$fq`", hostToo = own != "public")
      explicit != null && (explicit.startsWith("kotlin.") || explicit.startsWith("androidx.compose.")) -> Unit
      explicit != null -> refuse(id, "`$explicit`, which is neither Kotlin nor a Compose declaration (another module of the app?)")
      c.starImports.isNotEmpty() && c.starImports.all { it.startsWith("kotlin") || it.startsWith("androidx.compose.") } -> Unit
      else -> refuse(id, "`$id`, which resolves to no Kotlin or Compose import" + (if (c.starImports.any { !it.startsWith("androidx.compose.") && !it.startsWith("kotlin") }) " (a wildcard import of ${c.starImports.first { !it.startsWith("androidx.compose.") && !it.startsWith("kotlin") }} may hold it)" else ""))
    }
  }
}

/** A `Generated.kt` this entry wrote (its header names the app's components or the app's root), not another generator's. */
private fun isOwnGenerated(f: File): Boolean = f.isFile &&
  f.name == "Generated.kt" &&
  f.useLines { lines -> lines.take(2).joinToString("\n") }.let { "@KeliverAppComponent functions" in it || "the app's root. Do not edit" in it }

private class AppRootRun(val problems: List<String>, val files: Map<File, String>, val summary: String)

/**
 * The app's root (§27): Keliver's groups at Keliver's tags, the app's group at [AppComponents.FIRST_APP_TAG].
 * Its lock is append-only, as the product root's is (MS4-06).
 */
private fun appRoot(args: AppArgs): AppRootRun {
  val rootLockFile = args.rootLock ?: error("--root-package needs --root-lock")
  val outRoot = args.outRootSchema ?: error("--root-package needs --out-root-schema")
  val unknown = args.keliverGroups.filter { it !in AppComponents.keliverGroups }
  if (unknown.isNotEmpty()) return AppRootRun(listOf("unknown Keliver groups $unknown (Keliver's are ${AppComponents.keliverGroups.keys})"), emptyMap(), "")
  val deps = args.keliverGroups.map { AppComponents.keliverGroups.getValue(it) } +
    (AppComponents.FIRST_APP_TAG to "${args.schemaPackage}.${args.schemaName}")
  val root = RootConfig(args.rootGroup, args.rootPackage!!, args.rootName ?: error("--root-package needs --root-name"), deps)
  val problems = checkAppRootTags(root).toMutableList()
  val old = if (rootLockFile.exists()) lockJson.decodeFromString(RootLock.serializer(), rootLockFile.readText()) else RootLock(root.group)
  if (old.group != root.group) problems += "$rootLockFile is group ${old.group}, the app's root is ${root.group}"
  val lock = rootLock(root, old)
  problems += checkRootAppendOnly(old, lock)
  val (path, text) = rootSchema(root)
  val files = mapOf(
    File(outRoot, path) to appHeader(
      text.replace(
        "// Generated by keliver-compose-generator from Compose's API and sources. Do not edit:\n" +
          "// change keliver-compose-generator/${root.group}.json and run :keliver-compose-generator:generateComposeApi.\n",
        "// Generated by keliver-compose-generator: the app's root. Do not edit:\n// run generateKeliverAppComponents (plugin dev.keliver.app-components).\n",
      ),
      args,
    ),
    rootLockFile to lockJson.encodeToString(RootLock.serializer(), lock) + "\n",
  )
  val groups = deps.sortedBy { it.first }.joinToString { (tag, type) -> "${type.substringAfterLast('.')}@$tag" }
  return AppRootRun(problems, files, "; root ${root.schemaName} level ${lock.level}: $groups")
}

/** Keliver's groups at Keliver's tags, and the app's at 100 and above (§27). */
fun checkAppRootTags(root: RootConfig): List<String> = buildList {
  val keliverTypes = AppComponents.keliverGroups.values.associate { (tag, type) -> type to tag }
  for ((tag, type) in root.dependencies) {
    val keliverTag = keliverTypes[type]
    when {
      keliverTag != null && keliverTag != tag -> add("Keliver's group $type is at tag $keliverTag in every root; the app's root has it at $tag")
      keliverTag == null && tag < AppComponents.FIRST_APP_TAG -> add("the app group $type is at tag $tag: tags below ${AppComponents.FIRST_APP_TAG} are Keliver's")
    }
  }
}

/**
 * `--app-components --group <g> --schema-package <p> --schema-name <N> --lock <file> --source-set <name>=<dir>…
 * --classpath <jvm jar and compile classpath> --out-schema <dir> --out-guest <dir> --out-host <dir> --out-editor <file>
 * [--root-package <p> --root-name <N> --root-lock <file> --out-root-schema <dir> [--keliver-groups core,coil]] [--check]`.
 */
fun appComponentsMain(argv: List<String>): Int {
  val args = AppArgs.parse(argv)
  val run = runAppComponents(args)
  if (run.problems.isNotEmpty()) {
    val what = if (args.check) {
      "checkKeliverAppComponents failed (run generateKeliverAppComponents)"
    } else {
      "refusing to write the app components"
    }
    System.err.println("$what:\n  " + run.problems.joinToString("\n  "))
    return 1
  }
  println(run.summary)
  return 0
}
