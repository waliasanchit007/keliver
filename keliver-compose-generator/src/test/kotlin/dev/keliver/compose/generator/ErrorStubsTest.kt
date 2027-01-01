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

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.metadata.ClassKind
import kotlin.metadata.Visibility
import kotlin.metadata.kind
import kotlin.metadata.visibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler

/**
 * MS4-07 (design §11, §19): include lists by package and the error stubs for every public declaration
 * of an included package that is not generated.
 *
 * The compile-fail harness compiles the generator's own error-stub text (every stub of the core group,
 * as `generate` writes it) together with a fixture `Modifier`, and a file of one-line snippets, with
 * the Kotlin compiler embedded in the generator: each snippet must fail with its curated message. The
 * guest modules themselves compile in the build (`compileKotlinJvm/Js/WasmJs` of keliver-compose-core-compose).
 */
class ErrorStubsTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  private val guestRoot = File("../keliver-compose-core-compose/src/commonMain/kotlin")
  private val valuesRoot = File("../keliver-compose-values/src/commonMain/kotlin")
  private val callsRoot = File("../keliver-compose-calls/src/commonMain/kotlin")

  private val config by lazy { loadConfig(File("core.json")) }
  private val index by lazy { GenericIndex(classpath) }

  /** The core group, generated as `generateComposeApiCore` does (the lock is only read). */
  private val core by lazy {
    val lock = lockJson.decodeFromString(Lock.serializer(), File("core.lock.json").readText())
    generate(config, lock, classpath, sources, guestRoots = listOf(guestRoot), valuesRoots = listOf(valuesRoot), callsRoots = listOf(callsRoot))
  }

  private class Snippet(val code: String, val imports: List<String>, val message: String)

  private val stubMarker = "package dev.keliver.compose\n@Retention(AnnotationRetention.BINARY)\nannotation class KeliverErrorStub\n"

  /**
   * Compiles every stub as the generator wrote it (one file per guest package) with the fixtures: the guest's `Modifier`, the marker,
   * an empty class for each guest type a stub's receiver names that no stub declares (the mirrors, `Dp`, `Color`, a scope, …), and the
   * [fixtures] of the test (`package → text`; a name they declare is not faked). Returns the compiler's errors, one line each, and
   * the files' directory's snippet file `snippets.kt` is [snippetText]; the caller deletes nothing (the directory is removed here).
   */
  private fun <T> withStubsCompiled(
    snippetText: String,
    fixtures: Map<String, String> = emptyMap(),
    reserved: Set<String> = emptySet(),
    extraStubs: List<ErrorStubs.Stub> = emptyList(),
    then: (errors: List<String>, snippetFile: File) -> T,
  ): T {
    val dir = Files.createTempDirectory("keliver-stubs").toFile()
    try {
      val files = mutableListOf<File>()
      val stubs = core.errorStubs.filter { !it.member } + extraStubs
      for ((pkg, group) in stubs.groupBy { it.pkg }) {
        val f = File(dir, "stubs_${pkg.replace('.', '_')}.kt")
        f.writeText("@file:Suppress(\"UNUSED_PARAMETER\")\npackage $pkg\n\n" + group.joinToString("") { it.text })
        files += f
      }
      val declared = stubs.flatMap { s -> Regex("""public (?:annotation class|class|interface|object) (\w+)""").findAll(s.text).map { s.pkg + "." + it.groupValues[1] }.toList() }.toSet()
      val receivers = stubs.flatMap { s ->
        Regex("""public (?:fun|val) (dev\.keliver\.(?:[a-z0-9_]+\.)*[A-Z]\w*)\??\.""").findAll(s.text).map { it.groupValues[1] }.toList()
      }.toSet() - "dev.keliver.compose.ui.Modifier"
      File(dir, "fixture.kt").also { files += it }.writeText("package dev.keliver.compose.ui\ninterface Modifier { companion object : Modifier }\n")
      File(dir, "marker.kt").also { files += it }.writeText(stubMarker)
      for (r in receivers - declared - reserved) {
        File(dir, "type_${r.replace('.', '_')}.kt").also { files += it }.writeText("package ${r.substringBeforeLast('.')}\ninterface ${r.substringAfterLast('.')}\n")
      }
      for ((pkg, text) in fixtures) File(dir, "fix_${pkg.replace('.', '_')}.kt").also { files += it }.writeText("package $pkg\n$text\n")
      val snippetFile = File(dir, "snippets.kt").also { files += it }
      snippetFile.writeText(snippetText)
      val stdlib = kotlin.Unit::class.java.protectionDomain.codeSource.location.path
      val err = ByteArrayOutputStream()
      K2JVMCompiler().exec(
        PrintStream(err), "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", stdlib, "-d", File(dir, "out").path,
        *files.map { it.path }.toTypedArray(),
      )
      return then(err.toString().lines().filter { ": error: " in it }, snippetFile)
    } finally {
      dir.deleteRecursively()
    }
  }

  /** Each snippet's compiler errors (one line each), after checking that the generated stubs compile on their own. */
  private fun compileFail(snippets: List<Snippet>, fixtures: Map<String, String> = emptyMap()): Map<Snippet, List<String>> {
    val imports = snippets.flatMap { it.imports }.toSortedSet()
    // `ptr` stands for the pointer scope an extension like `detectTapGestures` reads from.
    val text = "@file:Suppress(\"UNUSED_VARIABLE\", \"UNUSED_PARAMETER\")\npackage snippets\n\n" +
      imports.joinToString("\n") { "import $it" } + "\nimport dev.keliver.compose.ui.Modifier\nimport dev.keliver.compose.ui.input.pointer.PointerInputScope\n\n" +
      snippets.joinToString("\n") { "fun s${snippets.indexOf(it)}(m: Modifier, ptr: PointerInputScope) { ${it.code} }" } + "\n"
    return withStubsCompiled(text, fixtures) { lines, snippetFile ->
      // No error may come from the stubs themselves: they must compile.
      assertEquals(emptyList(), lines.filter { "snippets.kt" !in it }.take(10), "the generated stubs must compile")
      val headerLines = snippetFile.readText().lines().indexOfFirst { it.startsWith("fun s0(") } + 1
      snippets.associateWith { s -> lines.filter { it.contains("snippets.kt:${headerLines + snippets.indexOf(s)}:") } }
    }
  }

  private fun assertFailsWith(results: Map<Snippet, List<String>>) {
    for ((s, errors) in results) {
      assertTrue(errors.any { s.message in it }, "`${s.code}` must fail with: ${s.message}\nbut the compiler said:\n" + errors.joinToString("\n").ifEmpty { "(nothing: it compiled)" })
    }
  }

  private val layout = "custom measuring runs per frame on the host. Use Row, Column or Box with weight and align, FlowRow, or an app component."
  private val pointer = "raw pointer handlers run per event on the host. Use Modifier.clickable for a tap, combinedClickable for a long press or a double tap, Modifier.draggable or anchoredDraggable for a drag, and Modifier.transformable for a pinch."
  private val gestures = "gesture detectors read raw pointer events on the host. Use Modifier.clickable for a tap, combinedClickable for a long press or a double tap, Modifier.draggable or anchoredDraggable for a drag, and Modifier.transformable for a pinch."
  private val android = "and a guest has no Android. Reach the platform through a generated bridge (docs/BRIDGE_CODEGEN_DESIGN.md)."
  private val resources = "and a guest has none."

  @Test fun everyCuratedStubFailsToCompileWithItsMessage() {
    val ui = "dev.keliver.compose.ui"
    val snippets = listOf(
      Snippet("Layout(modifier = null, measurePolicy = 1)", listOf("$ui.layout.Layout"), layout),
      Snippet("SubcomposeLayout(modifier = null, measurePolicy = 1)", listOf("$ui.layout.SubcomposeLayout"), layout),
      Snippet("m.layout(measure = 1)", listOf("$ui.layout.layout"), "Modifier.layout and layoutId belong to custom layouts"),
      Snippet("m.pointerInput(Unit) { }", listOf("$ui.input.pointer.pointerInput"), pointer),
      Snippet("ptr.detectTapGestures(onTap = null)", listOf("dev.keliver.compose.foundation.gestures.detectTapGestures"), gestures),
      Snippet("ptr.detectDragGestures(onDrag = 1)", listOf("dev.keliver.compose.foundation.gestures.detectDragGestures"), gestures),
      Snippet("ptr.detectTransformGestures(onGesture = 1)", listOf("dev.keliver.compose.foundation.gestures.detectTransformGestures"), gestures),
      Snippet("val c = LocalContext", listOf("$ui.platform.LocalContext"), "LocalContext is an Android Context, $android"),
      Snippet("val c = LocalView", listOf("$ui.platform.LocalView"), "LocalView is an Android View, $android"),
      Snippet("val c = LocalActivity", listOf("dev.keliver.activity.compose.LocalActivity"), "LocalActivity is Android's, $android"),
      Snippet("stringResource(id = 1)", listOf("$ui.res.stringResource"), "stringResource reads Android resources, $resources"),
      Snippet("painterResource(id = 1)", listOf("$ui.res.painterResource"), "painterResource(R.drawable...) reads Android resources, $resources Put the PNG, JPEG or WebP file in src/jsMain/composeResources/drawable"),
      Snippet("vectorResource(id = 1)", listOf("$ui.res.vectorResource"), "vectorResource reads Android resources, $resources"),
      Snippet("AndroidView(factory = 1)", listOf("$ui.viewinterop.AndroidView"), "AndroidView embeds a native View, and a guest has no Android. Use an app component"),
      Snippet("FlexBox(config = null, content = 1)", listOf("dev.keliver.compose.foundation.layout.FlexBox"), "not yet: FlexBox and Grid are Compose 1.12's experimental API. Keliver generates them in a 0.5.x"),
      Snippet("Grid(config = 1, content = 1)", listOf("dev.keliver.compose.foundation.layout.Grid"), "not yet: FlexBox and Grid are Compose 1.12's experimental API. Keliver generates them in a 0.5.x"),
      Snippet("val s = Style(1, 2)", listOf("dev.keliver.compose.foundation.style.Style"), "not yet: Style is Compose 1.12's experimental API. Keliver generates it in a 0.5.x"),
      Snippet("SelectionContainer(content = 1)", listOf("dev.keliver.compose.foundation.text.selection.SelectionContainer"), "text selection is not available in the guest"),
      // L1: the Android-only calls keep their message with no arguments, a trailing lambda, or Compose's vararg.
      Snippet("stringResource(1, 2, 3)", listOf("$ui.res.stringResource"), "stringResource reads Android resources, $resources"),
      Snippet("pluralStringResource(1, 2, 3, 4)", listOf("$ui.res.pluralStringResource"), "pluralStringResource reads Android resources, $resources"),
      Snippet("AndroidView()", listOf("$ui.viewinterop.AndroidView"), "AndroidView embeds a native View"),
      Snippet("val i: IndicationNodeFactory? = null", listOf("dev.keliver.compose.foundation.IndicationNodeFactory"), "a custom Indication runs per frame on the host. Leave it out: the theme's ripple applies."),
    )
    assertFailsWith(compileFail(snippets))
  }

  /** The parts of an Android app's theme file a guest cannot have (review of #605): the message says what to write instead. */
  @Test fun anAppsThemeFileIsToldWhatToWriteInstead() {
    val m3 = "dev.keliver.compose.material3"
    val font = "dev.keliver.compose.ui.text.font"
    val named = "HostResources.registerFontFamily(\"Brand\", ...) in the host, FontFamily.named(\"Brand\") here."
    val wallpaper = "Pass no colorScheme: the screen draws with the host's theme, which takes its colours from the wallpaper when the host turns DYNAMIC_COLOR on"
    val snippets = listOf(
      Snippet("val s = dynamicLightColorScheme(1)", listOf("$m3.dynamicLightColorScheme"), wallpaper),
      Snippet("val s = dynamicDarkColorScheme(context = 1)", listOf("$m3.dynamicDarkColorScheme"), wallpaper),
      Snippet("val f = FontFamily(1, 2)", listOf("$font.FontFamily"), named),
      Snippet("val f = Font(resId = 1, weight = 2)", listOf("$font.Font"), named),
      Snippet("val f = dev.keliver.org.jetbrains.compose.resources.Font(1)", emptyList(), named),
    )
    // The guest's own class, whose constructor is private: the function that carries the message has its name.
    assertFailsWith(compileFail(snippets, fixtures = mapOf(font to "class FontFamily private constructor(val name: String)")))
  }

  @Test fun theNeverByDesignAndExperimentalSamplesFailWithACuratedMessage() {
    // MS4-05 (Google's vendored samples) is later; until then, a hand-picked set per class. The full corpus
    // (136 never by design, 53 experimental) is MS4-05's.
    val ui = "dev.keliver.compose.ui"
    val g = "dev.keliver.compose.foundation"
    val never = listOf(
      Snippet("Layout(modifier = null, measurePolicy = 1)", listOf("$ui.layout.Layout"), layout),
      Snippet("SubcomposeLayout(modifier = null, measurePolicy = 1)", listOf("$ui.layout.SubcomposeLayout"), layout),
      Snippet("m.layout(measure = 1)", listOf("$ui.layout.layout"), "belong to custom layouts"),
      Snippet("m.layoutId(layoutId = 1)", listOf("$ui.layout.layoutId"), "belong to custom layouts"),
      Snippet("val l = HorizontalAlignmentLine(1)", listOf("$ui.layout.HorizontalAlignmentLine"), "Use FirstBaseline or LastBaseline, or an app component"),
      Snippet("val l = VerticalAlignmentLine(1)", listOf("$ui.layout.VerticalAlignmentLine"), "In a Column use align(Alignment.Start), CenterHorizontally or End"),
      Snippet("val l: VerticalAlignmentLine? = null", listOf("$ui.layout.VerticalAlignmentLine"), "Compose has no vertical alignment line of its own"),
      Snippet("m.layoutBounds(holder = 1)", listOf("$ui.layout.layoutBounds"), "LayoutBoundsHolder is a host object"),
      Snippet("m.pointerInput(Unit, Unit) { }", listOf("$ui.input.pointer.pointerInput"), pointer),
      Snippet("m.pointerInput(Unit, Unit, Unit) { }", listOf("$ui.input.pointer.pointerInput"), pointer),
      Snippet("ptr.detectTapGestures(onTap = null)", listOf("$g.gestures.detectTapGestures"), gestures),
      Snippet("ptr.detectDragGestures(onDrag = 1)", listOf("$g.gestures.detectDragGestures"), gestures),
      Snippet("ptr.detectHorizontalDragGestures(onHorizontalDrag = 1)", listOf("$g.gestures.detectHorizontalDragGestures"), gestures),
      Snippet("ptr.detectVerticalDragGestures(onVerticalDrag = 1)", listOf("$g.gestures.detectVerticalDragGestures"), gestures),
      Snippet("ptr.detectTransformGestures(onGesture = 1)", listOf("$g.gestures.detectTransformGestures"), gestures),
      Snippet("ptr.awaitEachGesture(block = 1)", listOf("$g.gestures.awaitEachGesture"), gestures),
      Snippet("Density(density = 1)", listOf("$ui.unit.Density"), "reads host measurements synchronously"),
      Snippet("val p: Placeable? = null", listOf("$ui.layout.Placeable"), "custom layouts measure and place per frame on the host"),
      Snippet("val p: ModifierNodeElement<*>? = null", listOf("$ui.node.ModifierNodeElement"), "a Modifier.Node runs inside the host's layout and draw passes"),
      Snippet("val p: PointerInputChange? = null", listOf("$ui.input.pointer.PointerInputChange"), "raw pointer input runs per event on the host"),
    )
    val experimental = listOf(
      Snippet("FlexBox(config = null, content = 1)", listOf("$g.layout.FlexBox"), "not yet: FlexBox and Grid"),
      Snippet("FlexBoxConfig(1, 2)", listOf("$g.layout.FlexBoxConfig"), "not yet: FlexBox and Grid"),
      Snippet("FlexConfig(1, 2, 3)", listOf("$g.layout.FlexConfig"), "not yet: FlexBox and Grid"),
      Snippet("Grid(config = 1, content = 1)", listOf("$g.layout.Grid"), "not yet: FlexBox and Grid"),
      Snippet("val d: FlexDirection? = null", listOf("$g.layout.FlexDirection"), "not yet: FlexBox and Grid"),
      Snippet("val d: FlexWrap? = null", listOf("$g.layout.FlexWrap"), "not yet: FlexBox and Grid"),
      Snippet("val d: FlexBasis? = null", listOf("$g.layout.FlexBasis"), "not yet: FlexBox and Grid"),
      Snippet("val d: GridFlow? = null", listOf("$g.layout.GridFlow"), "not yet: FlexBox and Grid"),
      Snippet("val d: GridTrackSize? = null", listOf("$g.layout.GridTrackSize"), "not yet: FlexBox and Grid"),
      Snippet("val d: FlexBoxScope? = null", listOf("$g.layout.FlexBoxScope"), "not yet: FlexBox and Grid"),
      Snippet("val s = Style(1, 2)", listOf("$g.style.Style"), "not yet: Style"),
      Snippet("val s = Style(1, 2, 3)", listOf("$g.style.Style"), "not yet: Style"),
      Snippet("val s: StyleScope? = null", listOf("$g.style.StyleScope"), "not yet: Style"),
      Snippet("val s: StyleState? = null", listOf("$g.style.StyleState"), "not yet: Style"),
    )
    assertTrue(never.size >= 10 && experimental.size >= 10, "10 or more hand-picked samples per class")
    assertFailsWith(compileFail(never + experimental))
  }

  /** §52: `alignBy` with a block (Row and Column) and a Column's `alignBy(line)` say which modifier to use; the generated ones are no stubs. */
  @Test fun alignByWithALineOfYourOwnSaysWhatToUse() {
    val stubs = core.errorStubs.filter { it.name == "alignBy" }
    assertTrue(stubs.size >= 2 && stubs.all { it.member }, stubs.joinToString { it.text })
    for (s in stubs) assertTrue("Use alignByBaseline(), alignBy(FirstBaseline) or alignBy(LastBaseline) in a Row or FlowRow" in s.message, s.message)
    val generated = setOf("alignByBaseline", "paddingFrom", "paddingFromBaseline")
    assertEquals(emptyList(), core.errorStubs.filter { it.name in generated }.map { it.text })
  }

  @Test fun everyStubMessageNamesItsAlternativeOrItsCategory() {
    for (s in core.errorStubs) {
      assertTrue(s.message.startsWith("Keliver: "), "${s.name}: ${s.message}")
      when (s.kind) {
        "never" -> assertTrue(Regex("Use |use an app|Compose the generated|a generated bridge|host-owned").containsMatchIn(s.message), "a never-by-design stub names the alternative: ${s.name}: ${s.message}")
        "notYet" -> assertTrue("not yet" in s.message && "0.5.x" in s.message, "${s.name}: ${s.message}")
        "generic" -> assertTrue("is not in the generated API" in s.message, "${s.name}: ${s.message}")
      }
    }
  }

  /** A screen's author cannot look a plan's row up: a message says what to write today. Hand-written guest files count too. */
  @Test fun noMessageNamesARowOfThePlan() {
    val written = listOf(guestRoot, valuesRoot, callsRoot).flatMap { it.walkTopDown().filter { f -> f.extension == "kt" && !f.name.startsWith("Generated") }.map { f -> f.name to f.readText() } }
    val row = Regex("""^(?!\s*(?://|/?\*)).*"[^"\n]*\bMS4-\d+[^"\n]*"""", RegexOption.MULTILINE)
    val hits = (core.guest.toList() + written).flatMap { (file, text) -> row.findAll(text).map { "$file: ${it.value.trim().take(200)}" }.toList() }
    assertEquals(emptyList(), hits.take(10), "messages that name a row of the plan (${hits.size})")
  }

  @Test fun noPublicNameOfAnIncludedPackageIsUnresolved() {
    // The scan: every public name of an included package is declared in its guest package, by a generated
    // stub, a generated or hand-written declaration, a placeholder, or the values module.
    val declared = mutableMapOf<String, MutableSet<String>>()
    for (text in core.guest.values) declaredNames(text, declared)
    for ((pkg, names) in scanDeclaredNames(listOf(guestRoot, valuesRoot), setOf("Generated.kt", GENERATED_DEFAULTS))) declared.getOrPut(pkg) { mutableSetOf() } += names
    // MS4-17d: the call-record types' widget-API names (`KeyboardOptions`) are the values module's aliases.
    for ((pkg, names) in scanDeclaredNames(listOf(callsRoot), emptySet())) declared.getOrPut(pkg) { mutableSetOf() } += names
    for (text in core.values.values) declaredNames(text, declared)
    val missing = mutableListOf<String>()
    for (pkg in config.includePackages) {
      val here = declared[mirrorPackage(pkg)].orEmpty()
      fun check(name: String, what: String) {
        if (name.contains('$') || name.contains('-')) return
        if (name !in here) missing += "$pkg.$name ($what)"
      }
      // A name whose every overload was skipped (no guest receiver type, or the standard library owns the name) is not a stub.
      val skipped = core.skippedStubs.map { it.substringBefore(' ') }.toSet()
      for (pf in index.packageFunctions[pkg].orEmpty()) {
        if (index.isHidden(pf.facade, pf.fn) || "$pkg.${pf.fn.name}" in skipped) continue
        check(pf.fn.name, "function")
      }
      for (p in index.packageProperties[pkg].orEmpty()) if ("$pkg.${p.name}" !in skipped) check(p.name, "property")
      for ((fq, c) in index.classes) {
        if (c.name.substringBeforeLast('/', "") != pkg.replace('.', '/') || '.' in c.name.substringAfterLast('/')) continue
        if (c.visibility != Visibility.PUBLIC || c.kind == ClassKind.COMPANION_OBJECT || '$' in fq) continue
        val simple = fq.removePrefix("$pkg.")
        if (simple.first().isUpperCase()) check(simple, "class")
      }
    }
    assertEquals(emptyList(), missing.take(50), "public names with no declaration in the guest (${missing.size})")
  }

  @Test fun noStubIsOnAnAnyReceiverAndEveryStubCarriesTheMarker() {
    val any = core.errorStubs.filter { Regex("""(?:fun|val) Any\??\.""").containsMatchIn(it.text) }
    assertEquals(emptyList(), any.map { it.pkg + "." + it.name }.take(10), "a stub on an Any? receiver outranks the standard library's and the real functions")
    assertTrue(core.errorStubs.all { "@$STUB_MARKER\n" in it.text }, "every stub carries the marker the API dump leaves out")
    println("MS4-07 stubs skipped: ${core.skippedStubs.size}")
    assertTrue(core.skippedStubs.isNotEmpty())
  }

  @Test fun theStandardLibraryAndTheRealFunctionsStillResolveWithEveryMirrorPackageImportedByStar() {
    // H1 (review of #338): extensions imported by `*` outrank the standard library's, so none may apply to everything.
    val stubPackages = core.errorStubs.filter { !it.member }.map { it.pkg }.toSortedSet()
    val color = "dev.keliver.compose.ui.graphics.Color"
    val fixtures = mapOf(
      // The real names, with their real signatures: the values module's `contentColorFor`, the layout scopes and a scoped composable.
      "dev.keliver.compose.material3" to "fun contentColorFor(backgroundColor: $color): $color = TODO()",
      "dev.keliver.compose.foundation.layout" to
        "interface ColumnScope\nfun Column(modifier: dev.keliver.compose.ui.Modifier = dev.keliver.compose.ui.Modifier, content: ColumnScope.() -> Unit) {}",
      "dev.keliver.compose.animation" to "interface AnimatedVisibilityScope\nfun dev.keliver.compose.foundation.layout.ColumnScope.AnimatedVisibility(visible: Boolean, content: AnimatedVisibilityScope.() -> Unit) {}",
      "dev.keliver.compose.ui.graphics" to "class Color",
      // The real `Dp` is `Comparable<Dp>`, so the standard library's `Comparable<T>.coerceAtLeast` applies to it.
      "dev.keliver.compose.ui.unit" to "class Dp(val value: Float) : Comparable<Dp> { override fun compareTo(other: Dp): Int = 0 }\nval Int.dp: Dp get() = Dp(0f)",
    )
    val reserved = setOf(
      "dev.keliver.compose.foundation.layout.ColumnScope",
      "dev.keliver.compose.animation.AnimatedVisibilityScope",
      color,
      "dev.keliver.compose.ui.unit.Dp",
    )
    val imports = (stubPackages + fixtures.keys).toSortedSet().joinToString("\n") { "import $it.*" }
    val text = """
      @file:Suppress("UNUSED_VARIABLE", "UNUSED_PARAMETER", "UNREACHABLE_CODE")
      package positive
      $imports
      import dev.keliver.compose.ui.Modifier

      class Holder { fun boom(): Nothing = error("boom") }
      fun stdlib(count: Int, a: Set<Int>, b: Set<Int>, l: List<Int>, m: Map<String, Int>, s: String, c: java.io.Closeable, f: Float, bg: $color, d: dev.keliver.compose.ui.unit.Dp, colorScheme: dev.keliver.compose.material3.ColorScheme) {
        count.coerceAtLeast(0)
        d.coerceAtLeast(0.dp)
        d.coerceAtMost(8.dp)
        d.coerceIn(0.dp, 8.dp)
        with(colorScheme) { contentColorFor(bg) }
        f.coerceIn(0f, 1f)
        a.union(b)
        l.getOrNull(0)
        l.forEach { }
        m.forEach { (k, v) -> }
        s.substring(1..2)
        s.trim().lowercase()
        c.use { }
        "x".apply { }
        if (count > 0) error("no")
        Column {
          val on = contentColorFor(bg)
          AnimatedVisibility(true) { }
          error("inside a Column lambda")
        }
      }
    """.trimIndent() + "\n"
    withStubsCompiled(text, fixtures, reserved) { errors, _ ->
      assertEquals(emptyList(), errors.take(15), "valid guest code must still compile with every mirror package imported by `*` (${errors.size} errors)")
    }
  }

  @Test fun theStubCountsByClass() {
    val by = core.errorStubs.groupingBy { it.kind }.eachCount()
    println("MS4-07 error stubs: ${stubCounts(core.errorStubs)}")
    assertTrue((by["generic"] ?: 0) > 500, by.toString())
    assertTrue((by["notYet"] ?: 0) > 50, by.toString())
    assertTrue((by["never"] ?: 0) > 20, by.toString())
    assertTrue((by["curated"] ?: 0) >= config.extraStubs.size, by.toString())
  }

  @Test fun aStubOnANameTheGuestHasRequiresItsFirstParameterAndNoStubIsAnotherStubsTwin() {
    // `fadeIn` is the guest's own (values module): a stub that a no-argument call could pick would be ambiguous.
    val fadeIn = core.errorStubs.filter { it.name == "fadeIn" }
    assertTrue(fadeIn.all { Regex("""fun fadeIn\(\w+: Any\?[,)]""").containsMatchIn(it.text) }, fadeIn.joinToString { it.text })
    // Two overloads that differ only in parameter names have one signature: one is written.
    val signatures = core.errorStubs.filter { !it.member }.mapNotNull { it.erased?.let { e -> it.pkg + "|" + e } }
    assertEquals(signatures.size, signatures.toSet().size)
  }

  /**
   * MS4-51b slice 2b: `absoluteOffset(offset: Density.() -> IntOffset)` is generated and needs its argument, so a call with no
   * arguments cannot pick it: the stub of Compose's `absoluteOffset(x = 0.dp, y = 0.dp)` keeps its defaults and
   * `Modifier.absoluteOffset()` reaches Keliver's message instead of "no value passed for parameter 'x'". A name whose generated
   * declaration is callable with no arguments, or one the guest hand-writes (`fadeIn`), still has its first parameter required.
   * The product writes `absoluteOffset(x, y)` by hand since §53, so the rule is run on the group as it is without that function.
   */
  @Test fun absoluteOffsetWithNoArgumentsReachesTheStubsMessage() {
    val listed = "\"androidx.compose.foundation.layout.absoluteOffset\", "
    val text = File("core.json").readText()
    assertTrue(listed in text, "core.json lists absoluteOffset as hand-written")
    val without = File.createTempFile("core", ".json").apply { writeText(text.replace(listed, "")) }
    val lock = lockJson.decodeFromString(Lock.serializer(), File("core.lock.json").readText())
    val output = generate(loadConfig(without), lock, classpath, sources, guestRoots = emptyList(), valuesRoots = listOf(valuesRoot), callsRoots = listOf(callsRoot))
    without.delete()
    val stub = output.errorStubs.single { !it.member && it.name == "absoluteOffset" }
    assertTrue(Regex("""fun dev\.keliver\.compose\.ui\.Modifier\.absoluteOffset\(x: Any\? = null, y: Any\? = null\)""").containsMatchIn(stub.text), stub.text)
    withStubsCompiled(
      """
      import dev.keliver.compose.ui.Modifier
      import dev.keliver.compose.foundation.layout.*
      fun f() = Modifier.absoluteOffset()
      """.trimIndent() + "\n",
      mapOf("dev.keliver.compose.foundation.layout" to "fun dev.keliver.compose.ui.Modifier.absoluteOffset(offset: Any.() -> Any): dev.keliver.compose.ui.Modifier = this"),
      extraStubs = listOf(stub),
    ) { errors, _ ->
      assertEquals(1, errors.size, errors.toString())
      assertTrue("is deprecated" in errors.single() || "Deprecated" in errors.single() || "Keliver" in errors.single(), errors.single())
    }
  }

  /**
   * Review of #471, item 3: the guest `Density` (the receiver of `Modifier.offset { … }`) has no font scale, so `fontScale` and the
   * `sp` conversions are `@Deprecated(level = ERROR)` members with Keliver's message, not a bare "Unresolved reference". The real
   * file is compiled with small fixtures for `Dp` and `TextUnit`.
   */
  @Test fun theGuestDensitysSpConversionsFailWithKelivers() {
    val source = File(valuesRoot, "dev/keliver/compose/ui/unit/Density.kt").readText().lines().filter { !it.startsWith("package ") }.joinToString("\n")
    val fakes = "\nclass Dp(val value: Float)\nclass TextUnit\n"
    // `fontScale` itself is the host's (UiConfiguration.fontScale, §46) and compiles; the `sp` conversions do not.
    val snippets = listOf("val a: Float = fontScale", "val b = TextUnit().toPx()", "val c = TextUnit().roundToPx()", "val d = Dp(1f).toSp()", "val e = TextUnit().toDp()")
    val text = "package snippets\nimport dev.keliver.compose.ui.unit.*\n" +
      snippets.withIndex().joinToString("\n") { (i, s) -> "fun Density.s$i() { $s }" } + "\n"
    withStubsCompiled(text, mapOf("dev.keliver.compose.ui.unit" to source + fakes), reserved = setOf("dev.keliver.compose.ui.unit.Dp", "dev.keliver.compose.ui.unit.TextUnit", "dev.keliver.compose.ui.unit.Density")) { errors, _ ->
      assertEquals(4, errors.size, errors.toString())
      assertTrue(errors.all { "Keliver: " in it && "non-linearly" in it }, errors.toString())
    }
  }

  /** MS4-20c: a function the config lists as hand-written has no stub, in any overload, while its neighbours keep theirs. */
  @Test fun noStubIsWrittenForAFunctionTheConfigListsAsHandWritten() {
    assertTrue(config.handWrittenFunctions.isNotEmpty(), "core.json lists the hand-written functions")
    for (fq in config.handWrittenFunctions) {
      val stubbed = core.errorStubs.filter { "${it.pkg}.${it.name}" == fq }
      assertEquals(emptyList(), stubbed.map { it.text.lines().last() }, "$fq is hand-written, so it has no stub")
    }
    // The neighbours in the same package still do (`MutableContentTransform` is not hand-written).
    assertTrue(core.errorStubs.any { it.name == "MutableContentTransform" }, "a stub of the same package is still written")
  }

  /** MS4-20c: the scan that finds the names the guest declares reads `infix` and `operator` declarations. */
  @Test fun theDeclaredNamesScanReadsInfixAndOperatorFunctions() {
    val into = mutableMapOf<String, MutableSet<String>>()
    declaredNames(
      """
      package dev.keliver.x

      public infix fun Foo.togetherWithIt(other: Foo): Foo = this
      public operator fun Foo.plus(other: Foo): Foo = this
      public infix fun <T> List<T>.and(other: T): List<T> = this
      """.trimIndent(),
      into,
    )
    assertEquals(setOf("togetherWithIt", "plus", "and"), into.getValue("dev.keliver.x"))
  }

  /** MS4-20c: #351's review low, re-homed on a synthetic function (AnimatedContent, its old subject, is no longer a stub). */
  @Test fun aRequiredSlotParameterIsNamedBeforeAnOptionalOneListedEarlier() {
    val generic = "Keliver: `f` is not in the generated API."
    val message = firstKindMessage(
      generic,
      listOf(
        KindCandidate("transitionSpec", optional = true, why = "must answer the host at once (K13)"),
        KindCandidate("content", optional = false, why = "keeps old content (K5)"),
      ),
    )
    assertEquals("Keliver: 'content': keeps old content (K5)", message)
    // With no required parameter that has a kind, the optional one names itself after the generic text.
    assertEquals(
      "$generic If you pass 'transitionSpec': must answer the host at once (K13)",
      firstKindMessage(generic, listOf(KindCandidate("transitionSpec", true, "must answer the host at once (K13)"), KindCandidate("targetState", false, null))),
    )
    assertEquals(null, firstKindMessage(generic, listOf(KindCandidate("a", false, null))))
  }

  /** Design §60: a constructor call says what to write; `ScreenNeedsNoOptInTest` compiles such calls as a screen writes them. */
  @Test fun aPublicConstructorIsAStubWhereItsMessageSaysWhatToWrite() {
    fun stubsOf(name: String) = core.errorStubs.filter { it.name == name && "fun $name(" in it.text }
    // A class whose message is curated, and a class the guest makes with a `*Defaults` factory only: its message names the factory.
    assertTrue(stubsOf("GenericShape").single().message.contains("RoundedCornerShape"))
    val button = stubsOf("ButtonColors").single()
    assertTrue("ButtonDefaults.buttonColors(…)" in button.message, button.message)
    assertTrue("containerColor: Any?, contentColor: Any?, disabledContainerColor: Any?, disabledContentColor: Any?" in button.text, button.text)
    // Two constructors that differ in types only are one stub that takes the names of both.
    val shadow = stubsOf("Shadow").single().text
    assertTrue("(radius: Any?, " in shadow && "brush: Any? = null" in shadow && "color: Any? = null" in shadow, shadow)
    // A class with only the generic message keeps its class stub alone.
    assertTrue(core.errorStubs.any { it.name == "FloatTweenSpec" && it.kind == "generic" })
    assertEquals(emptyList(), stubsOf("FloatTweenSpec").map { it.text })
  }

  @Test fun globsMatchByNameAndAMessageNeedsAMatch() {
    val stubs = ErrorStubs(
      Config(
        "g", "p", "N", emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(),
        includePackages = listOf("androidx.compose.foundation.gestures"),
        stubMessages = listOf(StubMessage(listOf("androidx.compose.foundation.gestures.detect*Gestures"), emptyList(), "gestures", "never")),
      ),
      index,
      emptyList(),
      // The guest's placeholder for the receiver (a stub takes the mirror of its receiver, or is skipped).
      mapOf("dev.keliver.compose.ui.input.pointer" to setOf("PointerInputScope")),
      emptyList(),
    ).stubs().filter { !it.member }
    assertEquals("Keliver: gestures", stubs.first { it.name == "detectTapGestures" }.message)
    assertEquals("never", stubs.first { it.name == "detectTapGestures" }.kind)
    assertEquals("generic", stubs.first { it.name == "rememberDraggableState" }.kind, "a name the glob does not match gets the generic message")
    // MS4-09 (H2): a function-typed parameter of a kind with its own message (K14: pointer code) names it.
    val awaitEach = stubs.first { it.name == "awaitEachGesture" }
    assertEquals("slot", awaitEach.kind)
    assertTrue("(K14)" in awaitEach.message && "'block'" in awaitEach.message, awaitEach.message)
    val failure = runCatching { loadConfig(File.createTempFile("cfg", ".json").also { it.writeText("""{"group":"g","schemaPackage":"p","schemaName":"N","stubMessages":[{"message":"x"}]}""") }) }
    assertTrue(failure.exceptionOrNull()?.message.orEmpty().contains("needs match or types"))
  }
}
