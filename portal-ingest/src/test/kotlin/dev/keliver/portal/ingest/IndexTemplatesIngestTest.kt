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

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-29e: a string template over a lazy block's or a pager's Int index (`"Row $index"`, `"Page ${page + 1}"`) reads as a template
 * with a bare-name binding (and an Int arithmetic part), not RawCode; unedited it writes back byte for byte, and an edit of its text
 * parts changes only those bytes. A template over any other local stays RawCode.
 */
class IndexTemplatesIngestTest {
  private fun source(body: String, extra: String = ""): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.foundation.lazy.LazyColumn",
      "import dev.keliver.compose.foundation.lazy.items",
      "import dev.keliver.compose.foundation.lazy.itemsIndexed",
      "import dev.keliver.compose.foundation.pager.HorizontalPager",
      "import dev.keliver.compose.foundation.pager.rememberPagerState",
      "import dev.keliver.compose.material3.Text",
    ) + "" + "@Composable" + "fun S(b: SBindings) {" + "  Column {" + body.trimIndent().prependIndent("    ").lines() + "  }" + "}" + "" +
      "interface SBindings {" + "  val count: Int" + "  val title: String" + "  val names: List<String>" + extra.lines() + "}"
    ).joinToString("\n") + "\n"

  private fun recognize(src: String, raw: Boolean = false): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    if (!raw) {
      assertEquals(emptyList(), rec.rawReasons)
      assertEquals(emptyList(), raws(rec.root))
    }
    return rec
  }

  private fun textOf(rec: Recognized, first: Boolean = true): PropValue? =
    widgets(rec.root).filter { it.type.contains(".Text#") }.let { if (first) it.first() else it.last() }.props["text"]

  private fun edit(src: String, rec: Recognized, text: String, value: PropValue): String {
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val node = widgets(rec.root).first { n -> n.type.contains(".Text#") && n.props["text"].let { it is PropValue.Template } }
    val edited = doc.apply(DocOp.SetProp(node.handle, "text", value)).doc
    val outcome = WriteBack.attempt(src, edited, fileName = "S.kt", base = doc)
    return (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge ($text): $outcome")
  }

  private fun lit(s: String) = PropValue.Lit("s", s = s)

  @Test fun itemsOverACountReadsItsIndex() {
    val src = source(
      """
      LazyColumn {
        items(b.count) { index -> Text("Row ${'$'}index") }
        items(20) { Text("Item ${'$'}{it + 1} of 20") }
      }
      """,
    )
    val rec = recognize(src)
    assertEquals(PropValue.Template(listOf(lit("Row "), PropValue.Bind("index"))), textOf(rec))
    assertEquals(
      PropValue.Template(listOf(lit("Item "), PropValue.Arith("+", PropValue.Bind("it"), PropValue.Lit("i", i = 1)), lit(" of 20"))),
      textOf(rec, first = false),
    )
  }

  @Test fun itemsIndexedReadsItsIndexAndNotItsItem() {
    val src = source(
      """
      LazyColumn {
        itemsIndexed(b.names) { i, name -> Text("${'$'}{i + 1}. ${'$'}{name}") }
      }
      """,
    )
    // The item is not an index: a template over it stays what it is today (a String item is not read as a template reference).
    val rec = recognize(src, raw = true)
    assertTrue(rec.rawReasons.isNotEmpty(), "a template over the item stays RawCode")
    val indexOnly = source(
      """
      LazyColumn {
        itemsIndexed(b.names) { i, name -> Text("Row ${'$'}{i * 2 + 1}") }
      }
      """,
    )
    val read = recognize(indexOnly)
    val parts = (textOf(read) as PropValue.Template).parts
    assertEquals(lit("Row "), parts[0])
    assertTrue(parts[1] is PropValue.Arith)
  }

  @Test fun aPagerReadsItsPageIncludingTheImplicitIt() {
    val src = source(
      """
      HorizontalPager(state = rememberPagerState { 3 }) { page ->
        Text("Page ${'$'}{page + 1}")
      }
      HorizontalPager(state = rememberPagerState { 3 }) {
        Text("Of ${'$'}it")
      }
      """,
    )
    val rec = recognize(src)
    assertEquals(PropValue.Template(listOf(lit("Page "), PropValue.Arith("+", PropValue.Bind("page"), PropValue.Lit("i", i = 1)))), textOf(rec))
    assertEquals(PropValue.Template(listOf(lit("Of "), PropValue.Bind("it"))), textOf(rec, first = false))
  }

  @Test fun aTemplateOverAnotherLocalOrAnItemStaysRawCode() {
    for (body in listOf(
      "LazyColumn { items(b.count) { index -> val n = index * 2\n Text(\"Row \$n\") } }",
      "LazyColumn { items(b.names) { name -> Text(\"Hi \$name\") } }",
      "LazyColumn { items(b.count) { index -> Text(\"Row \${index * b.count}\") } }",
      "LazyColumn { items(b.count) { index -> Text(\"Row \${index.toString()}\") } }",
    )) {
      val rec = recognize(source(body), raw = true)
      assertTrue(rec.rawReasons.isNotEmpty(), body)
    }
    // An index name is not one outside its block.
    val outside = source("LazyColumn { items(b.count) { index -> Text(\"in\") } }\nText(\"Out \$index\")")
    assertTrue(recognize(outside, raw = true).rawReasons.isNotEmpty())
  }

  @Test fun unchangedIsByteForByteAndATextEditChangesOnlyThoseBytes() {
    val src = source(
      """
      LazyColumn {
        items(b.count) { index -> Text("Row ${'$'}index") }
      }
      HorizontalPager(state = rememberPagerState { 3 }) { page ->
        Text("Page ${'$'}{page+1} of 3")
      }
      """,
    )
    val rec = recognize(src)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc) as? WriteBack.Outcome.Merged)?.text ?: src)
    val row = textOf(rec) as PropValue.Template
    val rowEdited = edit(src, rec, "row", PropValue.Template(listOf(lit("Line "), row.parts[1])))
    assertEquals(src.replace("\"Row \$index\"", "\"Line \$index\""), rowEdited)
    val pageNode = widgets(rec.root).filter { it.type.contains(".Text#") }.last()
    val page = pageNode.props["text"] as PropValue.Template
    val doc2 = doc.apply(DocOp.SetProp(pageNode.handle, "text", PropValue.Template(listOf(lit("Step "), page.parts[1], lit(" of 3")))))
    val out = WriteBack.attempt(src, doc2.doc, fileName = "S.kt", base = doc) as WriteBack.Outcome.Merged
    // The author's `${page+1}` keeps its bytes.
    assertEquals(src.replace("\"Page \${page+1} of 3\"", "\"Step \${page+1} of 3\""), out.text)
    assertEquals(emptyList(), recognize(out.text).rawReasons)
  }

  @Test fun anEditedArithmeticPartIsSpelledCanonicallyAndReadsBack() {
    val src = source(
      """
      HorizontalPager(state = rememberPagerState { 3 }) { page ->
        Text("Page ${'$'}{page + 1}")
      }
      """,
    )
    val rec = recognize(src)
    val node = widgets(rec.root).first { it.type.contains(".Text#") }
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val changed = PropValue.Template(listOf(lit("Page "), PropValue.Arith("+", PropValue.Bind("page"), PropValue.Lit("i", i = 2))))
    val out = WriteBack.attempt(src, doc.apply(DocOp.SetProp(node.handle, "text", changed)).doc, fileName = "S.kt", base = doc) as WriteBack.Outcome.Merged
    assertEquals(src.replace("page + 1", "page + 2"), out.text)
    assertEquals(changed, textOf(recognize(out.text)))
  }

  @Test fun theDocumentPlacesArithmeticOverAnIndexButNotOverAScreenField() {
    val src = source("LazyColumn { items(b.count) { index -> Text(\"Row \$index\") } }")
    val rec = recognize(src)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val node = widgets(rec.root).first { it.type.contains(".Text#") }
    fun arith(field: String) = PropValue.Template(listOf(lit("n="), PropValue.Arith("+", PropValue.Bind(field), PropValue.Lit("i", i = 1))))
    assertEquals(null, doc.tryApply(DocOp.SetProp(node.handle, "text", arith("index"))).error)
    val refused = doc.tryApply(DocOp.SetProp(node.handle, "text", arith("count"))).error
    assertTrue(refused?.contains("no index in scope") == true, refused.toString())
  }

  @Test fun aTemplateEditedToPlainTextDropsTheIndex() {
    val src = source(
      """
      LazyColumn { items(b.count) { index -> Text("Row ${'$'}index") } }
      """,
    )
    val rec = recognize(src)
    val out = edit(src, rec, "plain", lit("Row"))
    assertEquals(src.replace("\"Row \$index\"", "\"Row\""), out)
  }
}
