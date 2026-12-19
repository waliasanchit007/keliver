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
    // MS4-29f: the item is not an index, but a String item of a declared `List<String>` is a template reference of its own.
    val rec = recognize(src)
    val itemParts = (textOf(rec) as PropValue.Template).parts
    assertTrue(itemParts[0] is PropValue.Arith)
    assertEquals(listOf<PropValue>(lit(". "), PropValue.Bind("name")), itemParts.drop(1))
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
      // MS4-29f: `Text("Hi $name")` over a String item reads now; a member or a call on the item still does not.
      "LazyColumn { items(b.names) { name -> Text(\"Hi \${name.length}\") } }",
      "LazyColumn { items(b.names) { name -> Text(\"Hi \${name.uppercase()}\") } }",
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

  @Test fun anItemsImplicitItAndANamedParameterShadowAnOuterIndex() {
    // `$it` inside the inner `items(list) { }` is the ITEM, not the pager's page: it stays RawCode.
    val implicit = source(
      """
      HorizontalPager(state = rememberPagerState { 3 }) {
        LazyColumn { items(b.names) { Text("${'$'}it") } }
      }
      """,
    )
    assertTrue(recognize(implicit, raw = true).rawReasons.isNotEmpty(), "implicit it shadows the page")
    // Without the inner shadow the page index still reads.
    val plain = source(
      """
      HorizontalPager(state = rememberPagerState { 3 }) {
        Text("Of ${'$'}it")
      }
      """,
    )
    assertEquals(PropValue.Template(listOf(lit("Of "), PropValue.Bind("it"))), textOf(recognize(plain)))
    // A named parameter of the inner block shadows an outer index of the same name.
    val named = source("LazyColumn { items(b.count) { index -> LazyColumn { items(b.names) { index -> Text(\"Row \$index\") } } } }")
    assertTrue(recognize(named, raw = true).rawReasons.isNotEmpty(), "named parameter shadows the outer index")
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

  private fun rowDoc(): Triple<UiDocument, DocNode.Widget, Recognized> {
    val src = source(
      """
      LazyColumn { items(b.count) { index -> Text("Row ${'$'}index")
        Text("Other") } }
      Text("Plain")
      """,
    )
    val rec = recognize(src)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    return Triple(doc, widgets(rec.root).first { it.type.contains(".Text#") }, rec)
  }

  private fun withText(n: DocNode, handle: dev.keliver.portal.document.Handle, value: PropValue): DocNode =
    if (n !is DocNode.Widget) {
      n
    } else if (n.handle == handle) {
      n.copy(props = n.props + ("text" to value))
    } else {
      n.copy(children = n.children.map { withText(it, handle, value) })
    }

  @Test fun aBareIndexIsRefusedOnMoveOutOfItsBlockAsArithmeticIs() {
    val (doc, row, rec) = rowDoc()
    val bare = row.props["text"]!!
    val arith = PropValue.Template(listOf(lit("n="), PropValue.Arith("+", PropValue.Bind("index"), PropValue.Lit("i", i = 1))))
    val other = widgets(rec.root).first { it.props["text"] == lit("Other") }
    val plain = widgets(rec.root).first { it.props["text"] == lit("Plain") }
    // Inside its block (next to its sibling) the move is fine, bare or arithmetic.
    val block = widgets(rec.root).first { it.type == "lazy:items" }.handle
    assertEquals(null, doc.tryApply(DocOp.MoveNode(row.handle, block, other.handle)).error)
    // Out of the block, to the screen's root: refused either way.
    val out = DocOp.MoveNode(row.handle, rec.root.handle, plain.handle)
    val bareError = doc.tryApply(out).error
    assertTrue(bareError?.contains("index") == true, bareError.toString())
    val asArith = UiDocument("s", withText(rec.root, row.handle, arith), rec.contract, version = 0, nextHandle = 1000)
    assertTrue(asArith.tryApply(DocOp.MoveNode(row.handle, rec.root.handle, plain.handle)).error?.contains("no index in scope") == true)
    assertEquals(null, asArith.tryApply(DocOp.MoveNode(row.handle, block, other.handle)).error)
    // A bare name the contract lists is a screen field, in scope anywhere.
    val listed = UiDocument("s", rec.root, rec.contract.copy(fields = rec.contract.fields + ("index" to "Int")), version = 0, nextHandle = 1000)
    assertEquals(null, listed.tryApply(out).error)
    assertEquals(bare, row.props["text"])
  }

  @Test fun aBareIndexIsRefusedOnPasteAndSetOutsideItsBlock() {
    val (doc, row, rec) = rowDoc()
    val plain = widgets(rec.root).first { it.props["text"] == lit("Plain") }
    val copy = DocNode.Widget(dev.keliver.portal.document.Handle(0), row.type, props = row.props)
    val pasteOut = doc.tryApply(DocOp.InsertNode(rec.root.handle, null, copy)).error
    assertTrue(pasteOut?.contains("index") == true, pasteOut.toString())
    val blockHandle = widgets(rec.root).first { it.type == "lazy:items" }.handle
    assertEquals(null, doc.tryApply(DocOp.InsertNode(blockHandle, null, copy)).error)
    val setOut = doc.tryApply(DocOp.SetProp(plain.handle, "text", row.props["text"]!!)).error
    assertTrue(setOut?.contains("index") == true, setOut.toString())
    // A new, unlisted name that no block declares is a new screen field.
    assertEquals(null, doc.tryApply(DocOp.SetProp(plain.handle, "text", PropValue.Template(listOf(PropValue.Bind("fresh"))))).error)
  }

  @Test fun anAddedBareIndexIsWrittenAsTheIndexInScopeAndRefusedOutside() {
    val (doc, row, rec) = rowDoc()
    val src = source(
      """
      LazyColumn { items(b.count) { index -> Text("Row ${'$'}index")
        Text("Other") } }
      Text("Plain")
      """,
    )
    val other = widgets(rec.root).first { it.props["text"] == lit("Other") }
    val plain = widgets(rec.root).first { it.props["text"] == lit("Plain") }
    val template = PropValue.Template(listOf(lit("No. "), PropValue.Bind("index")))
    // In scope: written as `$index`, never `b.index`.
    val inside = WriteBack.attempt(src, UiDocument("s", withText(rec.root, other.handle, template), rec.contract, version = 0, nextHandle = 1000), fileName = "S.kt", base = doc)
    assertEquals(src.replace("Text(\"Other\")", "Text(\"No. \$index\")"), (inside as WriteBack.Outcome.Merged).text)
    // Out of scope (a document that skipped its own check): refused, not written as `b.index`.
    val outside = WriteBack.attempt(src, UiDocument("s", withText(rec.root, plain.handle, template), rec.contract, version = 0, nextHandle = 1000), fileName = "S.kt", base = doc)
    assertTrue(outside !is WriteBack.Outcome.Merged, outside.toString())
    assertEquals(lit("Plain"), plain.props["text"])
    assertEquals(row.props["text"], textOf(rec))
  }

  @Test fun onlyACountSourceMakesAnItemAnIndex() {
    val list = recognize(source("LazyColumn { items(b.names) { m -> Text(\"x\") } }"))
    val listDoc = UiDocument("s", list.root, list.contract, version = 0, nextHandle = 1000)
    val listText = widgets(list.root).first { it.type.contains(".Text#") }
    fun plusOne(name: String) = PropValue.Template(listOf(PropValue.Arith("+", PropValue.Bind(name), PropValue.Lit("i", i = 1))))
    val refused = listDoc.tryApply(DocOp.SetProp(listText.handle, "text", plusOne("m"))).error
    assertTrue(refused?.contains("no index in scope") == true, refused.toString())
    val count = recognize(source("LazyColumn { items(b.count) { i -> Text(\"x\") } }"))
    val countDoc = UiDocument("s", count.root, count.contract, version = 0, nextHandle = 1000)
    val countText = widgets(count.root).first { it.type.contains(".Text#") }
    assertEquals(null, countDoc.tryApply(DocOp.SetProp(countText.handle, "text", plusOne("i"))).error)
    val literal = recognize(source("LazyColumn { items(5) { i -> Text(\"x\") } }"))
    val literalDoc = UiDocument("s", literal.root, literal.contract, version = 0, nextHandle = 1000)
    assertEquals(null, literalDoc.tryApply(DocOp.SetProp(widgets(literal.root).first { it.type.contains(".Text#") }.handle, "text", plusOne("i"))).error)
  }

  @Test fun aStringItemAndItsIndexReadTogetherAndWriteBackByteForByte() {
    val src = source(
      """
      LazyColumn {
        itemsIndexed(b.names) { i, name -> Text("${'$'}i: ${'$'}name") }
        items(b.names) { Text("Hi ${'$'}it") }
        items(b.names) { name -> Text("Hello, ${'$'}{name}!") }
      }
      """,
    )
    val rec = recognize(src)
    val texts = widgets(rec.root).filter { it.type.contains(".Text#") }
    assertEquals(PropValue.Template(listOf(PropValue.Bind("i"), lit(": "), PropValue.Bind("name"))), texts[0].props["text"])
    assertEquals(PropValue.Template(listOf(lit("Hi "), PropValue.Bind("it"))), texts[1].props["text"])
    assertEquals(PropValue.Template(listOf(lit("Hello, "), PropValue.Bind("name"), lit("!"))), texts[2].props["text"])
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc) as? WriteBack.Outcome.Merged)?.text ?: src)
    // An edit of the text parts keeps the author's `${name}` braces and changes only those bytes.
    val edited = doc.apply(DocOp.SetProp(texts[2].handle, "text", PropValue.Template(listOf(lit("Hey, "), PropValue.Bind("name"), lit("!"))))).doc
    val out = WriteBack.attempt(src, edited, fileName = "S.kt", base = doc) as WriteBack.Outcome.Merged
    assertEquals(src.replace("Hello, ", "Hey, "), out.text)
    assertEquals(emptyList(), recognize(out.text).rawReasons)
  }

  @Test fun aScalarItemIsNotReadWhereTheListIsNotDeclaredAScalarList() {
    // An item of a list of a class this file does not declare, a call on the item, and an item shadowed by an inner block's name.
    for (body in listOf(
      "LazyColumn { items(listOf(\"a\", \"b\")) { name -> Text(\"Hi \$name\") } }",
      "LazyColumn { items(b.names) { name -> LazyColumn { items(b.names) { name -> Text(\"x \${name.length}\") } } } }",
    )) {
      assertTrue(recognize(source(body), raw = true).rawReasons.isNotEmpty(), body)
    }
    // An item name outside its block is no item there.
    val outside = source("LazyColumn { items(b.names) { name -> Text(\"in\") } }\nText(\"Out \$name\")")
    assertTrue(recognize(outside, raw = true).rawReasons.isNotEmpty())
  }

  /** #468's nit: a contract field named like a block's index is the field outside the block (`b.index`), not a refusal. */
  @Test fun aContractFieldNamedLikeAnIndexIsWrittenAsTheFieldOutsideItsBlock() {
    val src = source(
      """
      LazyColumn { items(b.count) { index -> Text("Row ${'$'}index") } }
      Text("Plain")
      """,
      extra = "  val index: Int",
    )
    val rec = recognize(src)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val plain = widgets(rec.root).first { it.props["text"] == lit("Plain") }
    val template = PropValue.Template(listOf(lit("No. "), PropValue.Bind("index")))
    assertEquals(null, doc.tryApply(DocOp.SetProp(plain.handle, "text", template)).error)
    val edited = UiDocument("s", withText(rec.root, plain.handle, template), rec.contract, version = 0, nextHandle = 1000)
    val out = WriteBack.attempt(src, edited, fileName = "S.kt", base = doc)
    assertEquals(src.replace("Text(\"Plain\")", "Text(\"No. \${b.index}\")"), (out as WriteBack.Outcome.Merged).text)
  }

  /** #468's nit: renaming a block's source from a count to a list re-checks the templates inside it. */
  @Test fun changingABlocksSourceRechecksTheTemplatesInsideIt() {
    val rec = recognize(source("LazyColumn { items(b.count) { index -> Text(\"Row \${index + 1}\") } }"))
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val block = widgets(rec.root).first { it.type == "lazy:items" }
    val refused = doc.tryApply(DocOp.SetProp(block.handle, "items", PropValue.Lit("s", s = "b.names"))).error
    assertTrue(refused?.contains("no index in scope") == true, refused.toString())
    // A change that keeps the index an index is fine.
    assertEquals(null, doc.tryApply(DocOp.SetProp(block.handle, "items", PropValue.Lit("s", s = "20"))).error)
  }

  @Test fun anItemNameIsRefusedWhereItIsNoItemInScope() {
    val rec = recognize(source("LazyColumn { items(b.names) { name -> Text(\"x\") } }\nText(\"y\")"))
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val texts = widgets(rec.root).filter { it.type.contains(".Text#") }
    val template = PropValue.Template(listOf(lit("v "), PropValue.Bind("name")))
    assertEquals(null, doc.tryApply(DocOp.SetProp(texts[0].handle, "text", template)).error)
    val refused = doc.tryApply(DocOp.SetProp(texts[1].handle, "text", template)).error
    assertTrue(refused?.contains("no item in scope") == true, refused.toString())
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
