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
import dev.keliver.portal.document.ComposeNodes
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.Recognizer
import dev.keliver.portal.ingest.ScreenWriter
import dev.keliver.portal.LegacyCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * MS4-53 slice 4: the editor E2E suite's GENERATED fixture (`editor-e2e/fixture-generated`) is ingested the way the
 * relay ingests an app (the component registry first, then every screen), with 0 RawCode (D14's first bar), and the
 * colours its tests find nodes by (`editor-e2e/tests/fixture-map.mjs`) are the ones the sources hold. The legacy
 * fixture (`editor-e2e/fixture`) is checked by the suite itself; this keeps the generated one honest without a browser.
 */
class E2EGeneratedFixtureTest {
  private val root = File(System.getProperty("keliver.e2e.generatedFixture") ?: error("keliver.e2e.generatedFixture is not set"))
  private val screens = root.resolve("src/screens")
  private val components = root.resolve("src/components")

  private fun sources(): List<File> =
    (screens.listFiles().orEmpty().toList() + components.listFiles().orEmpty().toList()).filter { it.name.endsWith(".kt") }

  private fun raws(n: DocNode): List<DocNode.RawCode> = when (n) {
    is DocNode.RawCode -> listOf(n)
    is DocNode.Widget -> n.children.flatMap(::raws)
  }

  private fun widgets(n: DocNode): List<DocNode.Widget> = when (n) {
    is DocNode.RawCode -> emptyList()
    is DocNode.Widget -> listOf(n) + n.children.flatMap(::widgets)
  }

  @Test fun theFixtureIsOnTheGeneratedGroupsOnly() {
    val files = sources()
    assertEquals(9, files.size, files.map { it.name }.toString())
    for (f in files) {
      val text = f.readText()
      assertTrue("dev.keliver.material" !in text && "dev.keliver.layout" !in text, "${f.name} names a legacy widget")
      assertTrue("dev.keliver.compose." in text, "${f.name} imports no generated group")
    }
  }

  @Test fun everyScreenIngestsWithNoRawCodeAndEveryComponentButCountBadgeIsTransparent() {
    val registry = Components.rebuild("e2e-generated", components)
    assertEquals(setOf("ActionCard", "CardTitle", "CountBadge", "EntryRow", "StatTile", "StatusChip", "SummaryCard"), registry.names().toSet())
    for (name in registry.names()) {
      val spec = assertNotNull(registry.spec(name))
      // CountBadge computes its text: the editor's grammar stops there (an opaque component, E2's fixture rule).
      assertEquals(name != "CountBadge", spec.transparent, "$name: ${spec.diagnostic}")
    }
    val ingested = screens.listFiles { f -> f.name.endsWith(".kt") }.orEmpty().sortedBy { it.name }.associate { f ->
      val rec = assertNotNull(Recognizer.recognize("src/screens/${f.name}", f.readText(), registry), "${f.name}: no screen")
      assertEquals(emptyList(), rec.rawReasons, f.name)
      assertEquals(0, raws(rec.root).size, f.name)
      f.name to rec
    }
    assertEquals(listOf("logbook.kt", "overview.kt"), ingested.keys.toList())
    // Not vacuous: the instances the tests click are widgets of the document, not text.
    val overview = widgets(ingested.getValue("overview.kt").root).map { it.type }
    for (instance in listOf("SummaryCard", "CardTitle", "CountBadge", "ActionCard", "StatusChip")) assertTrue(instance in overview, "$instance in $overview")
    val logbook = widgets(ingested.getValue("logbook.kt").root).map { it.type }
    assertTrue("EntryRow" in logbook, logbook.toString())
  }

  /** The legacy fixture's ARGB ints, which `fixture-map.mjs` finds by, against the hex the generated sources hold. */
  @Test fun theColoursTheTestsFindNodesByAreTheOnesTheSourcesHold() {
    val all = sources().joinToString("\n") { it.readText() }
    val expected = mapOf(
      -13730453 to 0xFF2E7D6B, // summaryCard
      -14776091 to 0xFF1E88E5, // statVisits
      -1754827 to 0xFFE53935, // statSamples
      -7461718 to 0xFF8E24AA, // statAlerts
      -19712 to 0xFFFFB300, // actionCard
      -9614271 to 0xFF6D4C41, // startButton
      -5051406 to 0xFFB2EBF2, // recentSitesTitle
      -10720320 to 0xFF5C6BC0, // entryRow
      -36797 to 0xFFFF7043, // syncBanner
      -2634552 to 0xFFD7CCC8, // archive
      -16732991 to 0xFF00ACC1, // footer
    )
    for ((argb, hex) in expected) {
      assertEquals(argb, hex.toInt(), "the hex of $argb")
      val literal = "Color(0x" + hex.toString(16).uppercase() + ")"
      assertTrue(literal in all, "no source holds $literal")
    }
  }

  /**
   * MS4-30 (E15c): the palette's insert of the fixture's `StatusChip` (a `Color` parameter, a forwarded `modifier`) is applied by
   * the document the way the relay builds it (`LegacyCatalog`) and written onto `overview.kt`.
   */
  @Test fun aStatusChipInsertIsAppliedAndWrittenAsTheE2ETestExpects() {
    val registry = Components.rebuild("e2e-generated", components)
    val spec = assertNotNull(registry.spec("StatusChip"))
    val text = screens.resolve("overview.kt").readText()
    val rec = assertNotNull(Recognizer.recognize("src/screens/overview.kt", text, registry))
    val doc = UiDocument("overview", rec.root, rec.contract, 0, 1000, LegacyCatalog)
    val column = widgets(doc.root).first { it.type.endsWith(".Column#${it.type.substringAfter('#')}") }
    val node = (ComposeNodes.newComponentNode(spec, emptyList()) as ComposeNodes.NewNode.Built).node
    val applied = doc.applyBatch(listOf(DocOp.InsertNode(column.handle, column.children.last().handle, node)))
    val result = assertNotNull(applied.result, applied.error)
    val plan = ScreenWriter.plan(text, result.doc, doc, components = registry, fileName = "src/screens/overview.kt", functionName = "OverviewScreen", packageName = "fieldnotes.screens")
    val written = (plan as? ScreenWriter.Write)?.text ?: throw AssertionError("not written: $plan")
    assertTrue("    StatusChip(label = \"Label\", tint = Color(0xFF000000))\n  }\n}\n" in written, written.takeLast(300))
    assertEquals(1, written.split("import fieldnotes.components.StatusChip\n").size - 1)
  }
}
