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

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * MS4-29e: a carousel's content lambda (`CarouselItemScope.(Int) -> Unit`) is one `lazy:page` node, as a pager's is, and a staggered
 * grid's `item`/`items` content are `lazy:*` blocks, as a grid's are; each scope's modifiers (`maskClip`, the staggered `animateItem`)
 * read in their own block only. 0 RawCode, and an edit inside a block changes only its bytes (D14).
 */
class CarouselStaggeredIngestTest {
  private val screen = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid",
      "import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells",
      "import dev.keliver.compose.foundation.lazy.staggeredgrid.items",
      "import dev.keliver.compose.foundation.shape.RoundedCornerShape",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel",
      "import dev.keliver.compose.material3.carousel.rememberCarouselState",
      "import dev.keliver.compose.ui.Modifier",
      "import dev.keliver.compose.ui.unit.dp",
    ).joinToString("\n") + "\n" +
      """

      @Composable
      fun S(b: SBindings) {
        Column {
          HorizontalUncontainedCarousel(rememberCarouselState { 5 }, itemWidth = 120.dp) { i ->
            Text("Card ${'$'}{i + 1}", Modifier.maskClip(RoundedCornerShape(8.dp)))
          }
          LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2)) {
            item { Text("Header", Modifier.animateItem()) }
            items(b.messages) { m -> Text(m.title) }
          }
        }
      }

      interface SBindings {
        val messages: List<Message>
      }

      data class Message(val title: String)
      """.trimIndent()
    ) + "\n"

  private fun recognize(src: String): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return rec
  }

  @Test fun aCarouselAndAStaggeredGridIngestAtZeroRawCode() {
    val rec = recognize(screen)
    val all = widgets(rec.root)
    assertEquals(listOf("lazy:page", "lazy:item", "lazy:items"), all.filter { it.type.startsWith("lazy:") }.map { it.type })
    val page = all.first { it.type == "lazy:page" }
    assertEquals(PropValue.Lit("s", s = "i"), page.props["item"])
    // The carousel's index reads in a template (MS4-29e's first part).
    val card = page.children.single() as DocNode.Widget
    assertEquals(PropValue.Lit("s", s = "Card "), (card.props["text"] as PropValue.Template).parts.first())
    // Each block's own scope modifier is read.
    assertEquals(1, card.modifiers.keys.count { it.substringAfter(':').startsWith("maskClip#69") && '.' !in it })
    val header = all.first { it.type == "lazy:item" }.children.single() as DocNode.Widget
    assertEquals(1, header.modifiers.keys.count { it.substringAfter(':').startsWith("animateItem#61") && '.' !in it })
  }

  @Test fun anEditInsideEachBlockChangesOnlyTheEditedBytes() {
    val rec = recognize(screen)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val header = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Header" }
    val out = WriteBack.attempt(screen, doc.apply(DocOp.SetProp(header.handle, "text", PropValue.Lit("s", s = "Top"))).doc, fileName = "S.kt", base = doc)
    assertEquals(screen.replace("Text(\"Header\"", "Text(\"Top\""), (out as WriteBack.Outcome.Merged).text)
    val card = widgets(rec.root).first { it.type.contains(".Text#") && it.props["text"] is PropValue.Template }
    val parts = (card.props["text"] as PropValue.Template).parts
    val edited = PropValue.Template(listOf(PropValue.Lit("s", s = "Slide ")) + parts.drop(1))
    val out2 = WriteBack.attempt(screen, doc.apply(DocOp.SetProp(card.handle, "text", edited)).doc, fileName = "S.kt", base = doc)
    assertEquals(screen.replace("\"Card \${i + 1}\"", "\"Slide \${i + 1}\""), (out2 as WriteBack.Outcome.Merged).text)
  }

  @Test fun theDocumentKeepsEachScopesModifiersInItsBlock() {
    val rec = recognize(screen)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val all = widgets(rec.root)
    val card = all.first { it.type.contains(".Text#") && it.props["text"] is PropValue.Template }
    val headerBlock = all.first { it.type == "lazy:item" }
    val itemsBlock = all.first { it.type == "lazy:items" }
    // A carousel item's `maskClip` cannot go into a staggered grid item; a page block cannot go into a grid.
    assertNotNull(doc.tryApply(DocOp.MoveNode(card.handle, headerBlock.handle, null)).error)
    assertNotNull(doc.tryApply(DocOp.MoveNode(all.first { it.type == "lazy:page" }.handle, all.first { it.type.contains("StaggeredGrid") }.handle, null)).error)
    // The staggered grid's own blocks move between themselves.
    val header = headerBlock.children.single() as DocNode.Widget
    assertNull(doc.tryApply(DocOp.MoveNode(header.handle, itemsBlock.handle, null)).error)
  }
}
