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
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.ed0
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * rv-518: a NEW instance of a component whose parameters are scalars only (`String`, `Double`; no Compose value, no modifier)
 * on a generated screen is written by the generated emitter (it is not [AppComponentEntry.routes]-routed by its values, but the
 * screen is generated); an argument that emitter refuses falls back to the legacy one. It must still be a call the screen
 * compiles with, and the undo gives the file back byte for byte.
 */
class ScalarComponentInsertTest {
  private val reader: ComposeWidgetCatalog by lazy {
    ComposeWidgetCatalog.parseCatalog(javaClass.getResourceAsStream("/compose-editor/catalog.json")!!.bufferedReader().use { it.readText() })
  }

  private val componentSource = """
    package app.components

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.material3.Text

    @Composable
    fun ScoreChip(label: String, ratio: Double) {
      Text(text = label)
    }
  """.trimIndent() + "\n"

  private val spec: ComponentSpec by lazy { ed0 { Recognizer.recognizeComponent("app/components/ScoreChip.kt", componentSource)!!.spec } }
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
    }
  """.trimIndent() + "\n"

  private fun merge(text: String, target: UiDocument, base: UiDocument): String =
    when (val o = WriteBack.attempt(text, target, registry, fileName = "S.kt", base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
    }

  private fun insert(): Pair<String, String> {
    val rec = Recognizer.recognize("app/screens/S.kt", screen, registry) ?: error("no screen")
    assertEquals(emptyList(), raws(rec.root))
    val d0 = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000, catalog = reader)
    val node = (ComposeNodes.newComponentNode(spec, emptyList()) as ComposeNodes.NewNode.Built).node
    val column: DocNode.Widget = widgets(d0.root).first { it.type.substringBefore('#').endsWith(".Column") }
    val applied = d0.applyBatch(listOf(DocOp.InsertNode(column.handle, null, node))).let { it.result ?: error(it.error!!) }
    val mid = merge(screen, applied.doc, d0)
    return mid to merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc)
  }

  @Test fun aScalarComponentWithATemplateArgumentFallsBackToTheLegacyEmitterAndCompiles() {
    // The generated speller refuses a String template; the legacy exporter writes it, so a re-emitted instance (a duplicate, an
    // undone delete) is still written (review of #522).
    val src = screen.replace("fun moved()", "val name: String")
    val rec = Recognizer.recognize("app/screens/S.kt", src, registry) ?: error("no screen")
    val d0 = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000, catalog = reader)
    val built = (ComposeNodes.newComponentNode(spec, emptyList()) as ComposeNodes.NewNode.Built).node as DocNode.Widget
    val node = built.copy(
      props = built.props + ("label" to PropValue.Template(listOf(PropValue.Lit("s", s = "Hi "), PropValue.Bind("name")))),
    )
    val column: DocNode.Widget = widgets(d0.root).first { it.type.substringBefore('#').endsWith(".Column") }
    val applied = d0.applyBatch(listOf(DocOp.InsertNode(column.handle, null, node))).let { it.result ?: error(it.error!!) }
    val mid = when (val o = WriteBack.attempt(src, applied.doc, registry, fileName = "S.kt", base = d0)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("not surgical: ${o.reason}")
    }
    assertTrue("\"Hi \${b.name}\"" in mid, mid)
    val errors = InsertCompile.errors(mapOf("S.kt" to mid, "ScoreChip.kt" to componentSource))
    assertEquals(null, errors, "the written file does not compile:\n$errors\n$mid")
  }

  @Test fun aScalarOnlyComponentIsInsertedAsACallThatCompilesAndUndoesByteForByte() {
    val (mid, end) = insert()
    val call = mid.lines().first { "ScoreChip(" in it }
    assertTrue("label = \"Label\"" in call && "ratio = 0.0" in call, "$call | ${spec.paramTypes} ${spec.defaults}")
    assertTrue("import app.components.ScoreChip" in mid, mid)
    val errors = InsertCompile.errors(mapOf("S.kt" to mid, "ScoreChip.kt" to componentSource))
    assertEquals(null, errors, "the written file does not compile:\n$errors\n$mid")
    assertEquals(screen, end)
  }
}
