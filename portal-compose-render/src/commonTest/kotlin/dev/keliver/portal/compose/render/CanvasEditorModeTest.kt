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
package dev.keliver.portal.compose.render

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-30 slice 2: what the editor asks of the canvas beyond the compiled screen's changes. Its node tags (on only in the
 * editor), its preview values (text, and rows that are maps), and an item's field passed to an action.
 */
class CanvasEditorModeTest {
  private val manyTags = listOf("Fragile", "Bulk", "In stock")

  private fun drawnHandles(n: DocNode): List<Long> = when (n) {
    is DocNode.RawCode -> emptyList()
    is DocNode.Widget -> (if ('#' in n.type) listOf(n.handle.v) else emptyList()) + n.children.flatMap(::drawnHandles)
  }

  @Test fun inTheEditorEachDrawnWidgetCarriesItsNodesTag() {
    val doc = sampleCardDocument()
    val tagged = GuestWire { ComposeCanvas(doc, CanvasEnv(bind = { mapOf("title" to "t", "quantity" to "q")[it] }, tagNodes = true)) }
    val wire = tagged.take()
    val handles = drawnHandles(doc)
    assertTrue(handles.size > 5, "the sample draws several widgets")
    for (h in handles) assertEquals(1, tagCount(wire, h), "node $h's tag is sent once")
    tagged.cancel()
  }

  @Test fun offTheCanvasSendsNoTag() {
    val plain = GuestWire { ComposeCanvas(sampleCardDocument(), CanvasEnv(bind = { mapOf("title" to "t", "quantity" to "q")[it] })) }
    assertFalse(EDITOR_NODE_TAG in plain.take())
    plain.cancel()
  }

  @Test fun aRepeatsRowsCarryTheirTemplatesTag() {
    val doc = tagChipsDocument()
    val template = (doc as DocNode.Widget).let { root -> drawnHandles(root).last() }
    val wire = GuestWire { ComposeCanvas(doc, CanvasEnv(bind = { mapOf("tags" to manyTags)[it] }, tagNodes = true)) }
    val text = wire.take()
    assertEquals(manyTags.size, tagCount(text, template), "one per row")
    wire.cancel()
  }

  @Test fun aRowThatIsAMapAnswersItsItemsFields() {
    // The same loop, its Text bound to `tag.label` over rows that are maps: the changes the plain rows send.
    val expected = GuestWire { ComposeCanvas(tagChipsDocument(), CanvasEnv(bind = { mapOf("tags" to manyTags)[it] })) }
    val problems = mutableListOf<String>()
    val rows = manyTags.map { mapOf("label" to it) }
    val actual = GuestWire { ComposeCanvas(rebind(tagChipsDocument(), "tag", "tag.label"), CanvasEnv(bind = { mapOf("tags" to rows)[it] }, problem = { problems += it })) }
    assertEquals(expected.take(), actual.take())
    assertEquals(emptyList(), problems)
    expected.cancel()
    actual.cancel()
  }

  @Test fun aBoundTextIsReadAsTheNumberOrBooleanAskedFor() {
    val env = CanvasEnv(bind = { mapOf("n" to " 3 ", "f" to "1.5", "b" to "true", "x" to "three")[it] })
    val args = CanvasArgs(
      mapOf("n" to PropValue.Bind("n"), "f" to PropValue.Bind("f"), "b" to PropValue.Bind("b"), "x" to PropValue.Bind("x"), "lit" to PropValue.Lit("c", s = "16")),
      env,
      emptyMap(),
      "test",
    )
    assertEquals(3, args.int("n"))
    assertEquals(1.5f, args.float("f"))
    assertEquals(1.5, args.double("f"))
    assertEquals(true, args.bool("b"))
    assertNull(args.int("x"), "text that is no number stays unread")
    assertNull(args.int("lit"), "a document literal is not coerced: the generated call decodes it")
  }

  @Test fun anActionGivenAnItemsFieldSendsTheRowsValue() {
    val fired = mutableListOf<Pair<String, Any?>>()
    val env = CanvasEnv(action = { n, a -> fired += n to a })
    val items = mapOf("note" to mapOf("id" to "n2"))
    val args = CanvasArgs(
      mapOf("onClick" to PropValue.Action("open", "note.id"), "onPlain" to PropValue.Action("save", "\"x\""), "onIt" to PropValue.Action("pick", "it")),
      env,
      items,
      "test",
    )
    args.action0("onClick")()
    args.action0("onPlain")()
    args.action1("onIt")(7)
    assertEquals(listOf<Pair<String, Any?>>("open" to "n2", "save" to "\"x\"", "pick" to 7), fired)
  }

  /** How often node [handle]'s tag is in [wire] (`-1` is not counted in `-10`). */
  private fun tagCount(wire: String, handle: Long) = Regex(Regex.escape("$EDITOR_NODE_TAG$handle") + "(?![0-9])").findAll(wire).count()

  private fun rebind(n: DocNode, from: String, to: String): DocNode = when (n) {
    is DocNode.RawCode -> n
    is DocNode.Widget -> n.copy(
      props = n.props.mapValues { (_, v) -> if (v is PropValue.Bind && v.field == from) PropValue.Bind(to) else v },
      children = n.children.map { rebind(it, from, to) },
    )
  }
}
