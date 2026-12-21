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

import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-30: "New field…" on the generated editor. The inspector sends a contract edit (the field joins the document's contract)
 * and the bind as one batch; the relay's contract write path declares the member in the screen's Bindings interface, as the
 * legacy exporter's fields are declared (a defaulted member marked `TODO(portal)`), keeps it while the document reads it, and
 * the undo of the batch gives the file back byte for byte.
 */
class DeclareFieldWriteBackTest {
  private val packaged: String by lazy {
    javaClass.getResourceAsStream("/compose-editor/catalog.json")!!.bufferedReader().use { it.readText() }
  }
  private val reader: ComposeWidgetCatalog by lazy { ComposeWidgetCatalog.parseCatalog(packaged) }
  private val file = "app/screens/S.kt"

  private val screen = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.material3.Text

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Title", maxLines = 2)
      }
    }

    interface SBindings {
      val title: String
    }
  """.trimIndent() + "\n"

  private fun ingest(source: String): UiDocument {
    val rec = Recognizer.recognize(file, source) ?: error("no screen")
    return UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000, catalog = reader)
  }

  private fun plan(onDisk: String, target: UiDocument, base: UiDocument, baseText: String? = null): String =
    when (val p = ScreenWriter.plan(onDisk, target, base, baseText = baseText, fileName = file, functionName = "S", packageName = "app.screens")) {
      is ScreenWriter.Write -> p.text
      else -> throw AssertionError("not written: $p")
    }

  private fun text(d: UiDocument) = widgets(d.root).first { it.type.substringBefore('#').endsWith(".Text") }

  /** The batch the inspector sends for "New field…": the contract edit, then the bind. */
  private fun declareAndBind(d: UiDocument, param: String, field: String, type: String) = listOf(
    DocOp.ContractEdit(d.contract.copy(fields = d.contract.fields + (field to type))),
    DocOp.SetProp(text(d).handle, param, PropValue.Bind(field)),
  )

  private fun roundTrip(param: String, field: String, type: String): Triple<String, String, UiDocument> {
    val d0 = ingest(screen)
    val applied = d0.applyBatch(declareAndBind(d0, param, field, type)).let { it.result ?: error(it.error!!) }
    val mid = plan(screen, applied.doc, d0)
    val undone = applied.doc.replay(applied.inverseBatch)
    val end = plan(mid, undone, applied.doc, baseText = mid)
    return Triple(mid, end, applied.doc)
  }

  @Test fun aNewStringFieldIsDeclaredInTheBindingsAndBound() {
    val (mid, end, _) = roundTrip("text", "headline", "String")
    assertTrue("Text(b.headline, maxLines = 2)" in mid || "Text(text = b.headline, maxLines = 2)" in mid, mid)
    assertEquals(1, mid.split("b.headline").size - 1, "the bind is written once: $mid")
    assertTrue("  val title: String\n" in mid, mid)
    assertTrue("  /** ${ContractWriteBack.MARKER}. */\n  val headline: String get() = \"\"\n" in mid, mid)
    assertEquals(null, InsertCompile.errors(mid), mid)
    assertEquals(screen, end)
  }

  @Test fun eachKindTheInspectorBindsIsDeclaredWithItsDefault() {
    for ((param, type, default) in listOf(
      Triple("maxLines", "Int", "0"),
      Triple("softWrap", "Boolean", "false"),
    )) {
      val d0 = ingest(screen)
      assertTrue(reader.widgetEntries.any { it.name == "Text" && it.params.any { p -> p.name == param } }, "Text has `$param`")
      val applied = d0.applyBatch(declareAndBind(d0, param, "n", type)).let { it.result ?: error(it.error!!) }
      val mid = plan(screen, applied.doc, d0)
      assertTrue("val n: $type get() = $default\n" in mid, "$type:\n$mid")
    }
  }

  @Test fun floatLongAndDoubleFieldsAreDeclaredWithTheirDefaults() {
    // The declaration is by the contract's field type (the writer's DECLARABLE_TYPES); the bound parameter is only the vehicle.
    for ((type, default) in listOf("Float" to "0f", "Long" to "0L", "Double" to "0.0")) {
      val d0 = ingest(screen)
      val applied = d0.applyBatch(declareAndBind(d0, "maxLines", "n", type)).let { it.result ?: error(it.error!!) }
      val mid = plan(screen, applied.doc, d0)
      assertTrue("val n: $type get() = $default\n" in mid, "$type:\n$mid")
      val undone = applied.doc.replay(applied.inverseBatch)
      assertEquals(screen, plan(mid, undone, applied.doc, baseText = mid), type)
    }
  }

  @Test fun aLaterEditKeepsTheDeclaredMemberWhileItIsRead() {
    val (mid, _, doc) = roundTrip("text", "headline", "String")
    val again = ingest(mid)
    val changed = again.applyBatch(listOf(DocOp.SetProp(text(again).handle, "maxLines", PropValue.Lit("i", i = 3)))).let { it.result ?: error(it.error!!) }
    val next = plan(mid, changed.doc, again, baseText = mid)
    assertTrue("val headline: String get() = \"\"" in next, next)
    assertTrue("maxLines = 3" in next, next)
    assertEquals(doc.contract.fields.keys + "headline", again.contract.fields.keys + "headline")
  }

  @Test fun unbindingTheNewFieldRemovesItsMarkedMember() {
    val (mid, _, _) = roundTrip("text", "headline", "String")
    val d1 = ingest(mid)
    val unbound = d1.applyBatch(listOf(DocOp.SetProp(text(d1).handle, "text", PropValue.Lit("s", s = "Title")))).let { it.result ?: error(it.error!!) }
    val next = plan(mid, unbound.doc, d1, baseText = mid)
    assertTrue("headline" !in next, next)
  }
}
