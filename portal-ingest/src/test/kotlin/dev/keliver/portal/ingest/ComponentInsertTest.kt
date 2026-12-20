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
package dev.keliver.portal.ingest

import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.MapComponentRegistry
import dev.keliver.portal.document.ComposeNodes
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-30: a NEW app component instance on a generated screen is built from the component's signature
 * ([ComposeNodes.newComponentNode]) and written like a generated widget's call ([ComposeEmitter] with the component's entry):
 * each required parameter at a placeholder of its kind (`Color`, `Dp`, `TextUnit`, `Shape` included), a required event only
 * through the chosen action, no optional parameter and no `modifier`, the import when the component is in another package.
 * The insert adds only its own lines, the undo gives the file back byte for byte, and the file compiles (with the component's own
 * file) against the product groups' guest API, the same harness [InsertWriteBackTest] uses.
 */
class ComponentInsertTest {
  private val packaged: String by lazy {
    javaClass.getResourceAsStream("/compose-editor/catalog.json")!!.bufferedReader().use { it.readText() }
  }
  private val reader: ComposeWidgetCatalog by lazy { ComposeWidgetCatalog.parseCatalog(packaged) }

  private val componentSource = """
    package app.components

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.graphics.Shape
    import dev.keliver.compose.ui.unit.Dp
    import dev.keliver.compose.ui.unit.TextUnit

    @Composable
    fun StatusChip(
      label: String,
      count: Int,
      tint: Color,
      pad: Dp,
      size: TextUnit,
      shape: Shape,
      ratio: Double,
      onTap: () -> Unit,
      accent: Color = Color(0xFF112233),
      modifier: Modifier = Modifier,
    ) {
      Text(text = label, color = tint, fontSize = size, modifier = modifier.padding(pad))
    }
  """.trimIndent() + "\n"

  private val spec: ComponentSpec by lazy {
    Recognizer.recognizeComponent("app/components/StatusChip.kt", componentSource)!!.spec
  }

  private val registry get() = MapComponentRegistry(listOf(spec))

  private val screen = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.material3.Text

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Title")
      }
    }

    interface SBindings {
      fun moved()
      fun picked(id: Int)
    }
  """.trimIndent() + "\n"

  private fun ingest(source: String): UiDocument {
    val rec = Recognizer.recognize("app/screens/S.kt", source, registry) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000, catalog = reader)
  }

  private fun merge(text: String, target: UiDocument, base: UiDocument): String =
    when (val o = WriteBack.attempt(text, target, registry, fileName = "S.kt", base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
    }

  private fun actions(d: UiDocument) = d.contract.actions.filter { it !in d.contract.actionParams }

  private fun column(d: UiDocument): DocNode.Widget = widgets(d.root).first { it.type.substringBefore('#').endsWith(".Column") }

  private fun insert(source: String, build: (UiDocument) -> DocNode.Widget): Pair<String, String> {
    val d0 = ingest(source)
    val applied = d0.applyBatch(listOf(DocOp.InsertNode(column(d0).handle, null, build(d0)))).let { it.result ?: error(it.error!!) }
    val mid = merge(source, applied.doc, d0)
    val end = merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc)
    return mid to end
  }

  private fun built(d: UiDocument, chosen: String? = "moved") =
    (ComposeNodes.newComponentNode(spec, actions(d), chosenAction = chosen) as ComposeNodes.NewNode.Built).node

  @Test fun anInstanceIsWrittenWithEachRequiredParameterAtItsPlaceholder() {
    val (mid, end) = insert(screen) { built(it) }
    val call = mid.lines().first { "StatusChip(" in it }
    assertEquals(
      "    StatusChip(label = \"Label\", count = 0, tint = Color(0xFF000000), pad = 0.dp, size = 14.sp, shape = RectangleShape, " +
        "ratio = 0.0, onTap = { b.moved() })",
      call,
    )
    assertTrue("accent" !in call && "modifier" !in call, call)
    assertTrue("import app.components.StatusChip" in mid, mid)
    assertEquals(screen, end)
  }

  @Test fun theInsertAddsOnlyItsOwnLinesAndImports() {
    val (mid, _) = insert(screen) { built(it) }
    val body = { t: String -> t.lines().filterNot { it.startsWith("import ") }.joinToString("\n") }
    assertEquals(body(screen.replace("    Text(\"Title\")\n", "    StatusChip(…)\n    Text(\"Title\")\n")), body(mid.replace(Regex("StatusChip\\(label.*\\)\n"), "StatusChip(…)\n")))
  }

  @Test fun theWrittenFileCompilesWithTheComponent() {
    val (mid, _) = insert(screen) { built(it) }
    val errors = InsertCompile.errors(mapOf("S.kt" to mid, "StatusChip.kt" to componentSource))
    assertEquals(null, errors, "the written file does not compile:\n$errors\n$mid")
  }

  @Test fun aRequiredEventIsNeverWiredWithoutAChoice() {
    val d = ingest(screen)
    assertEquals("onTap", ComposeNodes.requiredEvent(spec))
    val refused = ComposeNodes.newComponentNode(spec, actions(d)) as ComposeNodes.NewNode.Refused
    assertTrue("onTap" in refused.why && "moved" in refused.why, refused.why)
    val notAnAction = ComposeNodes.newComponentNode(spec, actions(d), chosenAction = "picked") as ComposeNodes.NewNode.Refused
    assertTrue("picked" in notAnAction.why, notAnAction.why)
  }

  @Test fun aParameterWithNoPlaceholderRefusesNamingIt() {
    val list = spec.copy(paramTypes = spec.paramTypes + ("rows" to "List<String>"))
    val refused = ComposeNodes.newComponentNode(list, listOf("moved"), chosenAction = "moved") as ComposeNodes.NewNode.Refused
    assertTrue("rows" in refused.why, refused.why)
  }
}
