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
package dev.keliver.portal.document

import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.WidgetCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-53 slice 1: the catalog is the document's INPUT.
 *
 * A generated (ED0) document is typed `<fq>#<tag>` and keyed `<i>:<name>#<tag>`; legacy's catalog
 * knows none of those names, so it must behave exactly as [WidgetCatalog.Empty] does: the same
 * accepted ops, the same refusals (message for message), the same results and inverses. Slice 2
 * gives such documents a catalog of their own; until then nothing about them may change.
 */
class CatalogInputTest {
  private fun c(json: String) = PropValue.Lit("c", s = json)

  private fun generated(catalog: WidgetCatalog) = UiDocument(
    "dev.keliver.sample.Home",
    DocNode.Widget(
      Handle(1),
      "dev.keliver.compose.foundation.layout.Column#3",
      mapOf("verticalArrangement" to c("""{"sp":8}""")),
      modifiers = mapOf(
        "0:padding#1" to PropValue.Lit("b", b = true),
        "0:padding#1.all" to c("16"),
        "1:background#2" to PropValue.Lit("b", b = true),
        "1:background#2.color" to c("""{"ref":"colorScheme.primary"}"""),
      ),
      children = listOf(
        DocNode.Widget(
          Handle(2),
          "dev.keliver.compose.material3.Text#10",
          mapOf("text" to PropValue.Lit("s", s = "Hello"), "fontSize" to c("14")),
        ),
        DocNode.Widget(
          Handle(3),
          "dev.keliver.compose.foundation.layout.Box#2",
          modifiers = mapOf("0:size#1" to PropValue.Lit("b", b = true), "0:size#1.size" to c("24")),
        ),
      ),
    ),
    Contract(mapOf("name" to "String"), listOf("onGo")),
    version = 0,
    nextHandle = 10,
    catalog = catalog,
  )

  private val text = "dev.keliver.compose.material3.Text#10"

  private val ops: List<DocOp> = listOf(
    DocOp.SetProp(Handle(2), "text", PropValue.Bind("name")),
    DocOp.SetProp(Handle(2), "text", PropValue.Template(listOf(PropValue.Lit("s", s = "Hi "), PropValue.Bind("name")))),
    DocOp.SetProp(Handle(2), "fontSize", c("-12")), // a Dp-shaped value on an uncatalogued key: no clamp, both ways
    DocOp.SetProp(Handle(2), "style", PropValue.Token("T.Body", PropValue.Lit("s", s = "x"), "app.T")),
    DocOp.SetProp(Handle(2), "onClick", PropValue.Action("onGo")),
    DocOp.SetProp(Handle(3), "nope", PropValue.Arith("+", PropValue.Lit("i", i = 1), PropValue.Lit("i", i = 2))),
    DocOp.SetProp(Handle(99), "text", PropValue.Lit("s", s = "x")), // refused: no such node
    DocOp.RemoveProp(Handle(2), "fontSize"),
    DocOp.SetModifier(Handle(2), "0:padding#1.all", c("8")),
    DocOp.RemoveModifier(Handle(1), "1:background#2.color"),
    DocOp.InsertNode(Handle(1), Handle(2), DocNode.Widget(Handle(0), text, mapOf("text" to PropValue.Lit("s", s = "New")))),
    DocOp.MoveNode(Handle(2), Handle(3), null),
    DocOp.RenameId(Handle(3), "box"),
    DocOp.DeleteNode(Handle(3)),
    DocOp.DeleteNode(Handle(1)), // refused: the root
  )

  /** (error, resulting root, inverse) of every op, each applied to the document the previous one left. */
  private fun transcript(catalog: WidgetCatalog): List<Triple<String?, DocNode?, DocOp?>> {
    var d = generated(catalog)
    return ops.map { op ->
      val t = d.tryApply(op)
      t.result?.let { d = it.doc }
      Triple(t.error, t.result?.doc?.root, t.result?.inverse)
    }
  }

  @Test fun aGeneratedDocumentBehavesTheSameUnderLegacyAndEmpty() {
    val legacy = transcript(LegacyCatalog)
    val empty = transcript(WidgetCatalog.Empty)
    for (i in ops.indices) assertEquals(empty[i], legacy[i], "op #$i ${ops[i]}")
    // Not vacuous: ops were accepted and ops were refused.
    assertTrue(legacy.count { it.first == null } >= 10, "accepted: ${legacy.count { it.first == null }}")
    assertTrue(legacy.count { it.first != null } >= 2, "refused: ${legacy.count { it.first != null }}")
  }

  @Test fun theCatalogRidesCopyAndIsNotOnTheWire() {
    val d = generated(LegacyCatalog)
    assertEquals(LegacyCatalog, d.copy(version = 1).catalog)
    assertEquals(LegacyCatalog, d.apply(DocOp.RenameId(Handle(2), "t")).doc.catalog)
    // A document read from JSON carries no catalog: it is Empty until the reader names one.
    val back = DocJson.decodeFromString<UiDocument>(DocJson.encodeToString(d))
    assertEquals(WidgetCatalog.Empty, back.catalog)
    assertEquals(d, back.copy(catalog = LegacyCatalog))
    assertTrue("catalog" !in DocJson.encodeToString(d))
  }

  @Test fun decodeNamesTheCatalog() {
    // MS4-53 slice 2 (review of #440, L1): a reader names the catalog in the same call that reads the JSON.
    val d = generated(LegacyCatalog)
    val json = DocJson.encodeToString(d)
    assertEquals(d, UiDocument.decode(json, LegacyCatalog))
    assertEquals(WidgetCatalog.Empty, UiDocument.decode(json, WidgetCatalog.Empty).catalog)
    // A legacy document read back under legacy's catalog still clamps a Dp and refuses a scoped modifier.
    val node = DocNode.Widget(Handle(1), "Column", children = listOf(DocNode.Widget(Handle(2), "StyledBox")))
    val legacy = UiDocument.decode(DocJson.encodeToString(UiDocument("s", node, Contract(), 0, 3, LegacyCatalog)), LegacyCatalog)
    assertNotNull(legacy.tryApply(DocOp.SetModifier(Handle(1), "Flex.value", PropValue.Lit("d", d = 1.0))).error)
    val clamped = legacy.apply(DocOp.SetProp(Handle(1), "margin.start", PropValue.Lit("d", d = -4.0))).doc
    assertEquals(PropValue.Lit("d", d = 0.0), (clamped.find(Handle(1)) as DocNode.Widget).props["margin.start"])
  }

  @Test fun theCatalogDecidesWhatALegacyDocumentMayDo() {
    val node = DocNode.Widget(Handle(1), "Column", children = listOf(DocNode.Widget(Handle(2), "StyledBox")))
    fun doc(catalog: WidgetCatalog) = UiDocument("s", node, Contract(), 0, 3, catalog)
    val negative = PropValue.Lit("d", d = -4.0)
    // Under legacy's catalog a scoped modifier is refused outside its scope and a Dp is clamped…
    val legacy = doc(LegacyCatalog)
    assertNotNull(legacy.tryApply(DocOp.SetModifier(Handle(1), "Flex.value", PropValue.Lit("d", d = 1.0))).error)
    val clamped = legacy.apply(DocOp.SetProp(Handle(1), "margin.start", negative)).doc
    assertEquals(PropValue.Lit("d", d = 0.0), (clamped.find(Handle(1)) as DocNode.Widget).props["margin.start"])
    // …and under the empty catalog neither is known, so neither applies (the input decides).
    val empty = doc(WidgetCatalog.Empty)
    assertNull(empty.tryApply(DocOp.SetModifier(Handle(1), "Flex.value", PropValue.Lit("d", d = 1.0))).error)
    val kept = empty.apply(DocOp.SetProp(Handle(1), "margin.start", negative)).doc
    assertEquals(negative, (kept.find(Handle(1)) as DocNode.Widget).props["margin.start"])
  }
}
