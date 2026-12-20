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
package dev.keliver.portal.migrate

import dev.keliver.portal.ComponentRegistry
import dev.keliver.portal.EmptyComponentRegistry
import dev.keliver.portal.MapComponentRegistry
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.ComposeCatalog
import dev.keliver.portal.ingest.ComposeIngest
import dev.keliver.portal.ingest.Recognizer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-31, one real screen set end to end: the reference app's `item.kt` and the editor E2E fixture's two screens and
 * six components were converted by THE TOOL's command line (the Gradle task `convertScreens`), and
 * `compileTestKotlin` compiled the results against the generated guest API (with the recipes' guest signatures).
 * Here they are ingested by the portal's recognizer: 0 RawCode (D14's second step). The screenshot comparison is the
 * next slice's.
 */
class EndToEndTest {
  private val converted = File(System.getProperty("dev.keliver.migrate.converted") ?: error("converted dir not set"))
  private val legacy = File(System.getProperty("dev.keliver.migrate.legacyScreens") ?: error("legacy screens dir not set"))
  private val root = File(System.getProperty("dev.keliver.migrate.repoRoot") ?: error("repo root not set"))

  /** The product groups' editor metadata plus the recipes group's (an app's own group, MS4-11). */
  private val catalog: ComposeCatalog by lazy {
    val product = ComposeCatalog.loadGroups(root)
    val recipes = ComposeCatalog.load(listOf(File(System.getProperty("dev.keliver.migrate.recipesEditor") ?: error("recipes editor not set"))))
    // The factories too: MS4-17i's `*Defaults` factories (ButtonDefaults.buttonColors) are read through them.
    ComposeCatalog(product.widgets + recipes.widgets, product.modifiers + recipes.modifiers, factories = product.factories + recipes.factories)
  }

  private fun raws(n: DocNode): List<DocNode.RawCode> = when (n) {
    is DocNode.RawCode -> listOf(n)
    is DocNode.Widget -> n.children.flatMap(::raws)
  }

  private fun widgets(n: DocNode): List<DocNode.Widget> = when (n) {
    is DocNode.RawCode -> emptyList()
    is DocNode.Widget -> listOf(n) + n.children.flatMap(::widgets)
  }

  private val screens = listOf("s0/item.kt", "s0/inventory.kt", "s1/logbook.kt", "s1/overview.kt", "s3/widgets.kt", "s3/layout.kt")

  /**
   * M5, the gate on the tool's OUTPUT: the two fixtures (widgets.kt, layout.kt) use EVERY `convert` entry of the table
   * and every layout rule; the tool converted them (Gradle's convertScreens), `compileTestKotlin` compiled the result
   * against the generated guest API, and [theConvertedScreensIngestWithNoRawCode] ingests them at 0 RawCode. This
   * test keeps the fixtures complete: a new `convert` entry without a use in them fails here.
   */
  @Test fun theFixturesUseEveryConvertEntryOfTheTable() {
    val text = File(legacy, "s3/widgets.kt").readText() + File(legacy, "s3/layout.kt").readText()
    // RichText's `spans` is a list the tool reports, so it cannot be in a fully converted fixture.
    val exempt = setOf("KeliverMaterial.RichText")
    val missing = MappingTable.load().entries.filter { it.convert != null && it.key !in exempt }.filter { e ->
      val used = when {
        e.convert!!.layout == "lazy" -> Regex("""\bLazyColumn\(""").containsMatchIn(text) && Regex("""\bLazyRow\(""").containsMatchIn(text)
        e.kind == "modifier" -> Regex("""\.${e.member.replaceFirstChar { it.lowercase() }}\(""").containsMatchIn(text)
        else -> Regex("""\b${e.member}\s*[({]""").containsMatchIn(text)
      }
      !used
    }.map { it.key }
    assertEquals(emptyList(), missing, "convert entries with no use in the M5 fixtures")
    // The layout rules: each appears in layout.kt.
    val layoutText = File(legacy, "s3/layout.kt").readText()
    for (rule in listOf("Constraint.Fill", "margin = Margin(", "CrossAxisAlignment.Center", "MainAxisAlignment.SpaceBetween", ".grow(", ".flex(", ".shrink(", ".margin(", ".width(", ".height(", ".size(")) {
      assertTrue(rule in layoutText, "layout.kt does not exercise $rule")
    }
  }

  /** MS4-29c: `Overflow.Scroll` becomes `verticalScroll(rememberScrollState())`, which the recognizer reads (a state factory is a code reference). */
  @Test fun aScrollingContainerIngestsAndTheToolConvertsIt() {
    val screen = """
      package app

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.foundation.layout.Column
      import dev.keliver.compose.foundation.rememberScrollState
      import dev.keliver.compose.foundation.verticalScroll
      import dev.keliver.compose.material3.Text
      import dev.keliver.compose.ui.Modifier

      @Composable
      fun S(b: SBindings) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) { Text("a") }
      }

      interface SBindings { fun go() }
    """.trimIndent()
    assertEquals(0, raws(ComposeIngest.with(catalog) { Recognizer.recognize("S.kt", screen) }!!.root).size)
    val legacySource = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.api.Overflow
      import dev.keliver.layout.compose.Column

      @Composable
      fun S() {
        Column(overflow = Overflow.Scroll) {}
      }
    """.trimIndent() + "\n"
    val out = Migrator().convert("S.kt", legacySource)
    assertEquals(emptyList(), out.reported)
    assertTrue("Column(modifier = Modifier.verticalScroll(rememberScrollState()))" in out.source, out.source)
  }

  /** MS4-29c: a lazy list's `item { }` / `items(..) { }` content and `animateContentSize()` ingest at 0 RawCode, and the tool converts both. */
  @Test fun aLazyListAndAnimateContentSizeIngestAndTheToolConvertsThem() {
    val screen = """
      package app

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.animation.animateContentSize
      import dev.keliver.compose.foundation.lazy.LazyColumn
      import dev.keliver.compose.foundation.lazy.items
      import dev.keliver.compose.material3.Text
      import dev.keliver.compose.ui.Modifier

      @Composable
      fun S(b: SBindings) {
        LazyColumn(modifier = Modifier.animateContentSize()) {
          item { Text("Header") }
          items(b.names) { Text(it) }
        }
      }

      interface SBindings { val names: List<String> }
    """.trimIndent()
    assertEquals(emptyList(), raws(ComposeIngest.with(catalog) { Recognizer.recognize("S.kt", screen) }!!.root))
    val legacySource = """
      import androidx.compose.runtime.Composable
      import dev.keliver.Modifier
      import dev.keliver.lazylayout.compose.LazyColumn
      import dev.keliver.lazylayout.compose.items
      import dev.keliver.material.compose.Text
      import dev.keliver.material.compose.animateContentSize

      @Composable
      fun S(names: List<String>) {
        LazyColumn(modifier = Modifier.animateContentSize()) {
          items(names) { Text(text = it) }
        }
      }
    """.trimIndent() + "\n"
    val out = Migrator().convert("S.kt", legacySource)
    assertEquals(emptyList(), out.reported)
    assertTrue("LazyColumn(modifier = Modifier.animateContentSize())" in out.source, out.source)
    assertTrue("import dev.keliver.compose.animation.animateContentSize" in out.source, out.source)
  }

  /**
   * MS4-29d, D14's last step on the tool's own output: the converted widgets screen (now with the image widgets, the grids and a
   * keyboard type) and the reference app's converted inventory screen take a one-property edit with only that property's bytes changed.
   */
  @Test fun aPropertyEditOnAConvertedScreenWritesBackSurgically() {
    fun roundTrip(name: String, match: (DocNode.Widget) -> Boolean, prop: String, old: String, new: String) {
      val source = File(converted, name).readText()
      val rec = ComposeIngest.with(catalog) { Recognizer.recognize(name, source, components = registry) } ?: error("$name: no screen")
      assertEquals(emptyList(), raws(rec.root), "$name: 0 RawCode")
      // MS4-53 (#440): a document built in code names its catalog; the relay's documents are still made under LegacyCatalog.
      val original = dev.keliver.portal.document.UiDocument(
        "s",
        rec.root,
        rec.contract,
        version = 0,
        nextHandle = 100000,
        catalog = dev.keliver.portal.LegacyCatalog,
      )
      val node = widgets(rec.root).first(match)
      val edited = original.apply(dev.keliver.portal.document.DocOp.SetProp(node.handle, prop, dev.keliver.portal.document.PropValue.Lit("s", s = new))).doc
      val outcome = ComposeIngest.with(catalog) { dev.keliver.portal.ingest.WriteBack.attempt(source, edited, fileName = name, base = original, components = registry) }
      val merged = (outcome as? dev.keliver.portal.ingest.WriteBack.Outcome.Merged)?.text ?: error("$name: write-back did not merge: $outcome")
      assertEquals(source.replaceFirst("\"$old\"", "\"$new\""), merged, name)
    }
    fun text(literal: String): (DocNode.Widget) -> Boolean = { w ->
      w.type.contains(".material3.Text#") && (w.props["text"] as? dev.keliver.portal.document.PropValue.Lit)?.s == literal
    }
    roundTrip("s3/widgets.kt", text("Title"), "text", "Title", "Heading")
    roundTrip("s3/widgets.kt", text("two"), "text", "two", "second")
    roundTrip("s0/inventory.kt", text("Search by name or SKU"), "text", "Search by name or SKU", "Find an item")
  }

  @Test fun theFixturesConvertWithNothingReported() {
    for (name in listOf("s3/widgets.kt", "s3/layout.kt")) {
      val outcome = Migrator().convert(name, File(legacy, name).readText())
      assertEquals(emptyList(), outcome.reported.map { it.toString() }, name)
    }
  }
  private val components = listOf("s2/ActionCard.kt", "s2/CardTitle.kt", "s2/CountBadge.kt", "s2/EntryRow.kt", "s2/StatTile.kt", "s2/SummaryCard.kt")

  /** The project's components, as the portal knows them (two passes: a component may use another). */
  private val registry: MapComponentRegistry by lazy {
    fun specs(registry: ComponentRegistry) = components.map { name ->
      ComposeIngest.with(catalog) { Recognizer.recognizeComponent(name, File(converted, name).readText(), registry) }?.spec ?: error("$name: no component")
    }
    MapComponentRegistry(specs(EmptyComponentRegistry)).let { MapComponentRegistry(specs(it)) }
  }

  @Test fun theConvertedScreensIngestWithNoRawCode() {
    for (name in screens) {
      val recognized = ComposeIngest.with(catalog) { Recognizer.recognize(name, File(converted, name).readText(), components = registry) } ?: error("$name: no screen")
      assertEquals(emptyList(), raws(recognized.root).map { it.toString() }, "$name: 0 RawCode: ${recognized.rawReasons}")
      val types = widgets(recognized.root).map { it.type }
      if ("StyledText(" in File(legacy, name).readText()) {
        assertTrue(types.any { it.startsWith("dev.keliver.legacy.recipes.StyledText#") }, "$name reads StyledText as the recipe's widget: $types")
      }
    }
  }

  /** The same components read in their LEGACY form (the portal's legacy routing), for what the conversion must not make worse. */
  private val legacyRegistry: MapComponentRegistry by lazy {
    fun specs(registry: ComponentRegistry) = components.map { name ->
      Recognizer.recognizeComponent(name, File(legacy, name).readText(), registry)?.spec ?: error("$name: no legacy component")
    }
    MapComponentRegistry(specs(EmptyComponentRegistry)).let { MapComponentRegistry(specs(it)) }
  }

  /**
   * 0 RawCode, except where the LEGACY component already had some: CountBadge derives a local
   * (`val text = if (count == 1) ..`), which the recognizer has never read, before or after the conversion.
   */
  @Test fun theConvertedComponentsIngestWithNoRawCodeBeyondWhatTheLegacyOnesHad() {
    for (name in components) {
      val recognized = ComposeIngest.with(catalog) { Recognizer.recognizeComponent(name, File(converted, name).readText(), registry) } ?: error("$name: no component")
      val root = recognized.root ?: error("$name: no component root")
      val before = raws(Recognizer.recognizeComponent(name, File(legacy, name).readText(), legacyRegistry)!!.root!!).size
      val expected = if (name == "s2/CountBadge.kt") 2 else 0
      assertEquals(expected, raws(root).size, "$name: RawCode after the conversion: ${raws(root)}")
      assertEquals(before, raws(root).size, "$name: the conversion changed the RawCode count (legacy $before)")
    }
  }

  /**
   * The coloured-Button switch (slice 2): MS4-17i's ingest reads `ButtonDefaults.buttonColors(..)` written with a hex
   * `Color(0x..)`, so the tool converts a literal colour (and a literal radius); `Color(-1)` reads too since MS4-29c (the tool
   * still writes the hex form, the editor's spelling), and a colour that is a variable is reported.
   */
  @Test fun aButtonWithAColorsFactoryIngestsAndTheToolConvertsLiteralColours() {
    fun screen(button: String) = """
      package app

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.material3.Button
      import dev.keliver.compose.material3.ButtonDefaults
      import dev.keliver.compose.material3.Text
      import dev.keliver.compose.ui.graphics.Color

      @Composable
      fun S(b: SBindings) {
        $button
      }

      interface SBindings { fun go() }
    """.trimIndent()
    fun rawCount(source: String) = raws(ComposeIngest.with(catalog) { Recognizer.recognize("S.kt", source) }!!.root).size
    assertEquals(0, rawCount(screen("""Button(onClick = { b.go() }) { Text("Go") }""")))
    assertEquals(0, rawCount(screen("""Button(onClick = { b.go() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFFFFF))) { Text("Go") }""")))
    assertEquals(0, rawCount(screen("""Button(onClick = { b.go() }, colors = ButtonDefaults.buttonColors(containerColor = Color(-1))) { Text("Go") }""")))
    // The fixture's ActionCard colours its Button: converted by the tool now, with no hand edit.
    val outcome = Migrator().convert("ActionCard.kt", File(legacy, "s2/ActionCard.kt").readText())
    assertEquals(emptyList(), outcome.reported.map { it.toString() })
    assertTrue("colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF" in outcome.source, outcome.source)
  }

  @Test fun theLegacySourceItselfIsNotUsingTheGeneratedApi() {
    // The converted files differ from the legacy ones: they would not be a test otherwise.
    for (name in screens + components) {
      assertTrue(File(legacy, name).readText() != File(converted, name).readText(), "$name was not changed by the tool")
      assertTrue("dev.keliver.layout.compose" !in File(converted, name).readText(), "$name still imports the legacy layout")
    }
  }

  /** The reference app's inventory screen (a TextField, a ListItem with an icon) converts completely since slice 2. */
  @Test fun theReferenceAppsInventoryScreenConvertsWithNothingReported() {
    val outcome = Migrator().convert("inventory.kt", File(legacy, "s0/inventory.kt").readText())
    assertEquals(emptyList(), outcome.reported.map { it.toString() })
    assertTrue("TextField(value = b.query" in outcome.source, outcome.source)
    assertTrue("trailingContent = { Icon(imageVector = Icons.Filled.KeyboardArrowRight" in outcome.source, outcome.source)
  }

  /**
   * What stays reported, with its reason and the MS4 row that would unblock it: each target compiles in the generated
   * API, but the portal cannot read it (the probe behind these entries ingested the generated form).
   */
  @Test fun whatTheToolStillReportsSaysWhyAndWhichRowUnblocksIt() {
    val cases = listOf(
      // MS4-29d: AsyncImage, IconButton and the grids convert (the fixtures hold them); these four stay.
      "BottomSheet(visible = true) {}" to "MS4-29d",
      "DropdownMenu(expanded = true, options = listOf(\"a\"))" to "index",
      "HorizontalPager {}" to "when (page)",
      "VerticalPager {}" to "when (page)",
      // the second clause of the BottomSheet reason, and the tool-limit reason's owner statement
      "BottomSheet(visible = true) {}" to "keyboard",
      "DropdownMenu(expanded = true, options = listOf(\"a\"))" to "no MS4 row",
    )
    for ((call, why) in cases) {
      val member = call.substringBefore('(').substringBefore(' ')
      val source = "import androidx.compose.runtime.Composable\nimport dev.keliver.material.compose.$member\n\n@Composable\nfun S() {\n  $call\n}\n"
      val outcome = Migrator().convert("S.kt", source)
      assertEquals(listOf(member), outcome.reported.map { it.subject }, call)
      assertTrue(why in outcome.reported.single().message, "$member: ${outcome.reported.single().message}")
      assertTrue("import dev.keliver.material.compose.$member" in outcome.source, "$member is left as written")
    }
  }
}
