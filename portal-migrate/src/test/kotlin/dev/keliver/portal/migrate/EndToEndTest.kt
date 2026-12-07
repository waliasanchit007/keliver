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
    ComposeCatalog(product.widgets + recipes.widgets, product.modifiers + recipes.modifiers)
  }

  private fun raws(n: DocNode): List<DocNode.RawCode> = when (n) {
    is DocNode.RawCode -> listOf(n)
    is DocNode.Widget -> n.children.flatMap(::raws)
  }

  private fun widgets(n: DocNode): List<DocNode.Widget> = when (n) {
    is DocNode.RawCode -> emptyList()
    is DocNode.Widget -> listOf(n) + n.children.flatMap(::widgets)
  }

  private val screens = listOf("s0/item.kt", "s1/logbook.kt", "s1/overview.kt", "s3/widgets.kt", "s3/layout.kt")

  /**
   * M5, the gate on the tool's OUTPUT: the two fixtures (widgets.kt, layout.kt) use EVERY `convert` entry of the table
   * and every layout rule; the tool converted them (Gradle's convertScreens), `compileTestKotlin` compiled the result
   * against the generated guest API, and [theConvertedScreensIngestWithNoRawCode] ingests them at 0 RawCode. This
   * test keeps the fixtures complete: a new `convert` entry without a use in them fails here.
   */
  @Test fun theFixturesUseEveryConvertEntryOfTheTable() {
    val text = File(legacy, "s3/widgets.kt").readText() + File(legacy, "s3/layout.kt").readText()
    // RichText's `spans` is a list the tool reports, so it cannot be in a fully converted fixture.
    // The LazyList's output ingests as RawCode, so it is converted only with --accept-rawcode (MigratorTest).
    val exempt = setOf("KeliverMaterial.RichText", "RedwoodLazyLayout.LazyList")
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

  /** Why `Overflow.Scroll` is reported by default: it compiles, but the recognizer reads a ScrollState as RawCode. */
  @Test fun aScrollingContainerIsRawCodeOnIngestSoTheToolReportsIt() {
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
    assertEquals(1, raws(ComposeIngest.with(catalog) { Recognizer.recognize("S.kt", screen) }!!.root).size)
    val legacySource = """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.api.Overflow
      import dev.keliver.layout.compose.Column

      @Composable
      fun S() {
        Column(overflow = Overflow.Scroll) {}
      }
    """.trimIndent() + "\n"
    assertEquals(listOf("Column"), Migrator().convert("S.kt", legacySource).reported.map { it.subject })
    assertEquals(emptyList(), Migrator(allowRawCode = true).convert("S.kt", legacySource).reported)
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

  /** Why the tool reports a coloured Button: it compiles in the generated API, but the recognizer reads it as RawCode. */
  @Test fun aButtonWithAColorsFactoryIsRawCodeOnIngestSoTheToolReportsIt() {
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
    assertEquals(1, rawCount(screen("""Button(onClick = { b.go() }, colors = ButtonDefaults.buttonColors(containerColor = Color(-1))) { Text("Go") }""")))
    val outcome = Migrator().convert("ActionCard.kt", File(legacy, "s2/ActionCard.kt").readText())
    assertEquals(listOf("Button"), outcome.reported.map { it.subject })
    assertTrue("containerArgb" in outcome.reported.single().message)
  }

  @Test fun theLegacySourceItselfIsNotUsingTheGeneratedApi() {
    // The converted files differ from the legacy ones: they would not be a test otherwise.
    for (name in screens + components) {
      assertTrue(File(legacy, name).readText() != File(converted, name).readText(), "$name was not changed by the tool")
      assertTrue("dev.keliver.layout.compose" !in File(converted, name).readText(), "$name still imports the legacy layout")
    }
  }

  /** The tool's limits are visible: the reference app's inventory screen holds a TextField and a ListItem it does not convert yet. */
  @Test fun whatTheToolCannotConvertYetIsReportedByName() {
    val source = File(legacy, "s0/inventory.kt").readText()
    val outcome = Migrator().convert("inventory.kt", source)
    val subjects = outcome.reported.map { it.subject }.toSet()
    assertEquals(setOf("TextField", "ListItem"), subjects, outcome.reported.joinToString("\n"))
    // Everything it reported is left as written, so a person finishes it with the table's rule in hand.
    assertTrue("import dev.keliver.material.compose.TextField" in outcome.source)
    assertTrue("import dev.keliver.material.compose.ListItem" in outcome.source)
  }
}
