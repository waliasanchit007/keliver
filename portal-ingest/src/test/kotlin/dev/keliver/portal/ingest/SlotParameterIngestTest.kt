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

import dev.keliver.portal.SLOT_PARAM_PROP_PREFIX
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
import kotlin.test.assertTrue

/**
 * MS4-29 (slot parameter): `Scaffold { innerPadding -> … }`. The lambda's parameter is read as a value the content may pass WHOLE to
 * an argument of its type (`Modifier.padding(innerPadding)`, `contentPadding = innerPadding`), kept under the author's own name,
 * and written back byte for byte. What is not read is refused by name.
 */
class SlotParameterIngestTest {
  private val header = listOf(
    "package app.screens",
    "",
    "import androidx.compose.runtime.Composable",
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.padding",
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.foundation.lazy.items",
    "import dev.keliver.compose.material3.Scaffold",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
    "import dev.keliver.compose.ui.unit.dp",
    "",
  )

  private fun source(body: String): String =
    (header + "@Composable" + "fun S(b: SBindings) {" + body.trimIndent().prependIndent("  ").lines() + "}" + "" + "interface SBindings {" + "  val title: String" + "}")
      .joinToString("\n") + "\n"

  private val scaffold = """
    Scaffold(topBar = { Text("Bar") }) { innerPadding ->
      Column(Modifier.padding(innerPadding)) {
        Text("Hello")
      }
    }
  """

  private fun recognize(src: String, expectRaw: Boolean = false): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    if (!expectRaw) {
      assertEquals(emptyList(), rec.rawReasons)
      assertEquals(emptyList(), raws(rec.root))
    }
    return rec
  }

  private fun doc(rec: Recognized) = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)

  private fun owner(rec: Recognized) = widgets(rec.root).first { it.type.contains(".Scaffold#") }

  private fun paddingBinds(rec: Recognized): List<PropValue> =
    widgets(rec.root).flatMap { w -> w.modifiers.filterKeys { it.contains("padding") }.values }.filter { it is PropValue.Bind }

  private fun write(src: String, before: UiDocument, after: UiDocument): String =
    (WriteBack.attempt(src, after, fileName = "S.kt", base = before) as? WriteBack.Outcome.Merged)?.text ?: error("write-back refused")

  /** Compiles against stubs of exactly the declarations the screen uses (call shapes, not Compose's types). */
  private fun compiles(text: String): String? = KotlinCompileCheck.errors(
    mapOf(
      "Ui.kt" to """
        package dev.keliver.compose.ui
        interface Modifier { companion object : Modifier }
      """.trimIndent() + "\n",
      "Unit.kt" to "package dev.keliver.compose.ui.unit\nval Int.dp: Int get() = this\n",
      "Layout.kt" to """
        package dev.keliver.compose.foundation.layout
        import dev.keliver.compose.ui.Modifier
        class PaddingValues
        fun Modifier.padding(values: PaddingValues): Modifier = this
        fun Column(modifier: Modifier = Modifier, content: () -> Unit) = content()
      """.trimIndent() + "\n",
      "Lazy.kt" to """
        package dev.keliver.compose.foundation.lazy
        import dev.keliver.compose.foundation.layout.PaddingValues
        class LazyListScope
        fun LazyColumn(contentPadding: PaddingValues = PaddingValues(), content: LazyListScope.() -> Unit) {}
        fun LazyListScope.items(count: Int, content: (Int) -> Unit) {}
      """.trimIndent() + "\n",
      "Material.kt" to """
        package dev.keliver.compose.material3
        import dev.keliver.compose.foundation.layout.PaddingValues
        fun Scaffold(topBar: () -> Unit = {}, content: (PaddingValues) -> Unit) {}
        fun Text(text: String) {}
      """.trimIndent() + "\n",
      "S.kt" to text,
    ),
  )

  @Test fun aNamedParameterIsKeptUnderItsNameAndRoundTrips() {
    val src = source(scaffold)
    val rec = recognize(src)
    assertEquals(PropValue.Lit("s", s = "innerPadding"), owner(rec).props[SLOT_PARAM_PROP_PREFIX + "content"])
    assertEquals(listOf<PropValue>(PropValue.Bind("innerPadding")), paddingBinds(rec))
    val before = doc(rec)
    // Unedited: the file is the same bytes.
    assertEquals(src, write(src, before, before))
    // An edit inside the content, then its undo, byte for byte; the edited file compiles.
    val text = widgets(rec.root).last { it.type.contains(".Text#") }
    val result = before.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "Bye")))
    val edited = write(src, before, result.doc)
    assertEquals(src.replace("Text(\"Hello\")", "Text(\"Bye\")"), edited)
    assertNull(compiles(edited), "the edited file must compile")
    val undone = write(edited, result.doc, result.doc.apply(result.inverse!!).doc)
    assertEquals(src, undone)
  }

  @Test fun aRenamedParameterIsKeptAsWritten() {
    val src = source(scaffold.replace("innerPadding", "pad"))
    val rec = recognize(src)
    assertEquals(PropValue.Lit("s", s = "pad"), owner(rec).props[SLOT_PARAM_PROP_PREFIX + "content"])
    assertEquals(listOf<PropValue>(PropValue.Bind("pad")), paddingBinds(rec))
    assertEquals(src, write(src, doc(rec), doc(rec)))
  }

  @Test fun theImplicitItIsTheParameter() {
    val src = source(
      """
      Scaffold { Column(Modifier.padding(it)) { Text("x") } }
      """,
    )
    val rec = recognize(src)
    assertEquals(PropValue.Lit("s", s = "it"), owner(rec).props[SLOT_PARAM_PROP_PREFIX + "content"])
    assertEquals(listOf<PropValue>(PropValue.Bind("it")), paddingBinds(rec))
    assertEquals(src, write(src, doc(rec), doc(rec)))
  }

  @Test fun anImplicitItThatIsUnusedDoesNotRefuseTextThatSaysIt() {
    val src = source(
      """
      Scaffold { Text("take it easy") }
      """,
    )
    val rec = recognize(src)
    assertEquals(emptyList(), paddingBinds(rec))
    assertEquals(src, write(src, doc(rec), doc(rec)))
  }

  @Test fun anUnusedNamedParameterAndAnUnderscoreRoundTrip() {
    val unused = source(
      """
      Scaffold { _ -> Text("a") }
      Scaffold { pad -> Text("b") }
      """,
    )
    val rec = recognize(unused)
    val owners = widgets(rec.root).filter { it.type.contains(".Scaffold#") }
    assertNull(owners[0].props[SLOT_PARAM_PROP_PREFIX + "content"], "`_` declares nothing to read")
    assertEquals(PropValue.Lit("s", s = "pad"), owners[1].props[SLOT_PARAM_PROP_PREFIX + "content"])
    assertEquals(unused, write(unused, doc(rec), doc(rec)))
  }

  @Test fun contentPaddingTakesTheParameterWhole() {
    val src = source(
      """
      Scaffold { innerPadding ->
        LazyColumn(contentPadding = innerPadding) {
          items(3) { Text("Row") }
        }
      }
      """,
    )
    val rec = recognize(src)
    val lazy = widgets(rec.root).first { it.type.contains(".LazyColumn#") }
    assertEquals(PropValue.Bind("innerPadding"), lazy.props["contentPadding"])
    assertEquals(src, write(src, doc(rec), doc(rec)))
  }

  @Test fun aNestedSlotsParameterShadowsTheOuterOne() {
    val src = source(
      """
      Scaffold { padding ->
        Scaffold { padding -> Column(Modifier.padding(padding)) { Text("in") } }
      }
      """,
    )
    val rec = recognize(src)
    val owners = widgets(rec.root).filter { it.type.contains(".Scaffold#") }
    assertEquals(2, owners.size)
    assertEquals(listOf<PropValue>(PropValue.Bind("padding")), paddingBinds(rec))
    assertEquals(src, write(src, doc(rec), doc(rec)))
  }

  @Test fun theParameterOutsideItsSlotIsNotRead() {
    // After the Scaffold, `innerPadding` is not declared: the ingest does not guess what it names.
    val src = source(
      """
      Scaffold { innerPadding -> Text("a") }
      Column(Modifier.padding(innerPadding)) { Text("b") }
      """,
    )
    val rec = recognize(src, expectRaw = true)
    assertTrue(paddingBinds(rec).isEmpty())
  }

  @Test fun aParameterUsedInsideAnExpressionIsRefusedByName() {
    val src = source(
      """
      Scaffold { innerPadding ->
        Column(Modifier.padding(top = innerPadding.calculateTopPadding())) { Text("a") }
      }
      """,
    )
    val rec = recognize(src, expectRaw = true)
    val why = rec.rawReasons.joinToString("\n")
    assertTrue("slot parameter `innerPadding` is read only as a whole argument" in why || "innerPadding" in why, why)
    assertTrue(paddingBinds(rec).isEmpty())
  }

  @Test fun aParameterOfTheWrongTypeIsRefusedByName() {
    val src = source(
      """
      Scaffold { innerPadding -> Text(innerPadding) }
      """,
    )
    val rec = recognize(src, expectRaw = true)
    assertTrue(rec.rawReasons.any { "slot parameter `innerPadding` is a PaddingValues" in it }, rec.rawReasons.toString())
  }

  @Test fun aTypedAndADestructuredParameterAreRefusedByName() {
    val typed = recognize(
      source("Scaffold { innerPadding: PaddingValues -> Text(\"a\") }"),
      expectRaw = true,
    )
    assertTrue(typed.rawReasons.any { "slot parameter `innerPadding`" in it && "written with a type" in it }, typed.rawReasons.toString())
    val destructured = recognize(
      source("Scaffold { (a, b) -> Text(\"a\") }"),
      expectRaw = true,
    )
    assertTrue(destructured.rawReasons.any { "destructured slot parameter" in it }, destructured.rawReasons.toString())
  }

  @Test fun aParameterNamedLikeTheBindingsIsRefused() {
    val src = source("Scaffold { b -> Column(Modifier.padding(b)) { Text(\"a\") } }")
    val rec = recognize(src, expectRaw = true)
    assertTrue(rec.rawReasons.any { "slot parameter `b`" in it && "Bindings" in it }, rec.rawReasons.toString())
  }

  @Test fun aParameterNamedLikeAClassPropertyOfTheFileIsRefused() {
    // `object Dimens { val padding = 16.dp }`: an edit of the reader would write `Modifier.padding(b.padding)` or read Dimens' value.
    val src = source(scaffold.replace("innerPadding", "padding")) + "\nobject Dimens {\n  val padding = 16\n}\n"
    val rec = recognize(src, expectRaw = true)
    assertTrue(rec.rawReasons.any { "slot parameter `padding`" in it && "class property of this file" in it }, rec.rawReasons.toString())
    assertTrue(paddingBinds(rec).isEmpty())
  }

  @Test fun aParameterNamedLikeABindingsFieldIsRefused() {
    val src = source(scaffold.replace("innerPadding", "padding")).replace("  val title: String", "  val title: String\n  val padding: String")
    val rec = recognize(src, expectRaw = true)
    assertTrue(rec.rawReasons.any { "slot parameter `padding`" in it && "Bindings field" in it }, rec.rawReasons.toString())
  }

  @Test fun aParameterNamedLikeAFieldTheBodyReadsIsRefusedWhenTheBindingsAreElsewhere() {
    val src = source("Scaffold { padding -> Column(Modifier.padding(padding)) { Text(b.padding) } }")
      .substringBefore("interface SBindings")
    val rec = recognize(src, expectRaw = true)
    assertTrue(rec.rawReasons.any { "slot parameter `padding`" in it && "`b.padding`" in it }, rec.rawReasons.toString())
  }

  @Test fun onlyAPaddingSlotsLambdaDeclaresAParameterNameForTheWriteBack() {
    // The Bindings are in another file, with a field called `it`: the `topBar` lambda is no padding slot, so its Text is bound as `b.it`
    // (the implicit `it` of the content lambda, a padding slot, stays a bare name).
    val src = source(
      """
      Scaffold(topBar = { Text("Bar") }) { innerPadding ->
        Column(Modifier.padding(innerPadding)) { Text("x") }
      }
      """,
    ).substringBefore("interface SBindings")
    val rec = recognize(src)
    val before = doc(rec)
    val bar = widgets(rec.root).first { it.type.contains(".Text#") }
    val bound = before.apply(DocOp.SetProp(bar.handle, "text", PropValue.Bind("it")))
    val edited = write(src, before, bound.doc)
    assertTrue("Text(b.it)" in edited, edited)
  }

  @Test fun anItemsBlockInsideASlotHidesTheOuterParameter() {
    // Both read before the slot parameter existed; the inner lambda's `it` / `padding` hides the outer one.
    val implicitIt = source(
      """
      Scaffold {
        LazyColumn {
          items(b.names) { Text("x") }
        }
      }
      """,
    )
    val rec1 = recognize(implicitIt)
    assertEquals(PropValue.Lit("s", s = "it"), owner(rec1).props[SLOT_PARAM_PROP_PREFIX + "content"])
    val named = source(
      """
      Scaffold { padding ->
        LazyColumn(contentPadding = padding) {
          items(b.names) { padding -> Text(padding) }
        }
      }
      """,
    )
    val rec2 = recognize(named)
    val lazy = widgets(rec2.root).first { it.type.contains(".LazyColumn#") }
    assertEquals(PropValue.Bind("padding"), lazy.props["contentPadding"])
    assertEquals(named, write(named, doc(rec2), doc(rec2)))
  }

  // --- the editor: a node that reads the parameter stays under its declaration -------------------------------------------------

  private fun gainedUse(op: (UiDocument, DocNode.Widget) -> DocOp): String? {
    val rec = recognize(source(movable))
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    return problem(rec) { op(it, reader) }
  }

  @Test fun insertingACopiedReaderOutsideTheSlotIsRefusedByName() {
    val why = gainedUse { d, reader -> DocOp.InsertNode(d.root.handle, null, reader.copy(handle = dev.keliver.portal.document.Handle(1000), children = emptyList())) }
    assertNotNull(why)
    assertTrue("`innerPadding`" in why && "outside" in why, why)
  }

  @Test fun insertingACopyInsideTheSlotIsAllowed() {
    val rec = recognize(source(movable))
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    val content = owner(rec).children.filterIsInstance<DocNode.Widget>().first { it.type == "slot:content" }
    assertNull(problem(rec) { DocOp.InsertNode(content.handle, null, reader.copy(handle = dev.keliver.portal.document.Handle(1000), children = emptyList())) })
  }

  @Test fun bindingTheSlotsNameOutsideItIsRefusedByNameForAPropAndAModifier() {
    val rec = recognize(source(movable))
    val after = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "after" }
    val prop = problem(rec) { DocOp.SetProp(after.handle, "text", PropValue.Bind("innerPadding")) }
    assertNotNull(prop)
    assertTrue("`innerPadding`" in prop && "outside" in prop, prop)
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    val key = reader.modifiers.keys.first()
    val outer = widgets(rec.root).first { it.type.contains(".Column#") && it.handle != reader.handle }
    val modifier = problem(rec) { DocOp.SetModifier(outer.handle, key, PropValue.Bind("innerPadding")) }
    assertNotNull(modifier)
    assertTrue("`innerPadding`" in modifier && "outside" in modifier, modifier)
  }

  @Test fun aBatchThatInsertsACopiedReaderOutsideTheSlotIsRefusedByName() {
    val rec = recognize(source(movable))
    val before = doc(rec)
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    val batch = before.applyBatch(
      listOf(DocOp.InsertNode(rec.root.handle, null, reader.copy(handle = dev.keliver.portal.document.Handle(1000), children = emptyList()))),
    )
    val after = batch.result?.doc ?: error("the batch was refused by the document itself")
    val why = DeclarationScope.problem(before, after)
    assertNotNull(why)
    assertTrue("`innerPadding`" in why, why)
  }

  private val movable = """
    Column {
      Scaffold { innerPadding ->
        Column(Modifier.padding(innerPadding)) { Text("a") }
        Text("free")
      }
      Text("after")
    }
  """

  private fun problem(rec: Recognized, move: (UiDocument) -> DocOp): String? {
    val before = doc(rec)
    val result = before.tryApply(move(before)).result ?: return "the document refused the move"
    return DeclarationScope.problem(before, result.doc)
  }

  @Test fun movingAReaderOutOfTheSlotIsRefusedByName() {
    val rec = recognize(source(movable))
    val scaffoldNode = owner(rec)
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    val why = problem(rec) { DocOp.MoveNode(reader.handle, rec.root.handle, null) }
    assertNotNull(why)
    assertTrue("`innerPadding`" in why && "cannot leave that content" in why, why)
    assertNotNull(scaffoldNode)
  }

  @Test fun movingANodeThatDoesNotReadItOutIsAllowed() {
    val rec = recognize(source(movable))
    val free = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "free" }
    assertNull(problem(rec) { DocOp.MoveNode(free.handle, rec.root.handle, null) })
  }

  @Test fun movingAReaderWithinTheSlotIsAllowed() {
    val rec = recognize(source(movable))
    val scaffoldNode = owner(rec)
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    val free = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "free" }
    // Scaffold has several slots: its content is the `slot:content` node.
    val content = scaffoldNode.children.filterIsInstance<DocNode.Widget>().first { it.type == "slot:content" }
    assertNull(problem(rec) { DocOp.MoveNode(reader.handle, content.handle, free.handle) })
  }

  @Test fun movingAReaderUnderANestedDeclarationOfTheSameNameIsRefused() {
    val src = source(
      """
      Column {
        Scaffold { padding ->
          Column(Modifier.padding(padding)) { Text("a") }
          Scaffold { padding -> Text("inner") }
        }
      }
      """,
    )
    val rec = recognize(src)
    val inner = widgets(rec.root).last { it.type.contains(".Scaffold#") }
    val reader = widgets(rec.root).first { it.type.contains(".Column#") && it.modifiers.values.any { v -> v is PropValue.Bind } }
    val innerContent = inner.children.filterIsInstance<DocNode.Widget>().first { it.type == "slot:content" }
    val why = problem(rec) { DocOp.MoveNode(reader.handle, innerContent.handle, null) }
    assertNotNull(why)
    assertTrue("another declaration of `padding`" in why, why)
  }

  @Test fun aCopiedOwnerKeepsItsParametersNameWhenItIsEmitted() {
    val rec = recognize(source(scaffold))
    val written = ComposeEmitter.statement(owner(rec), "", ComposeIngest.catalog(), "b") as ComposeEmitter.Result.Ok
    assertTrue("{ innerPadding ->" in written.text, written.text)
    assertTrue("Modifier.padding(innerPadding)" in written.text, written.text)
  }

  @Test fun theCanvasAndTheCorePropNamesAreEqual() {
    assertEquals("portal.slotParam:", SLOT_PARAM_PROP_PREFIX)
  }

  @Suppress("unused")
  private fun unusedImportGuard(n: DocNode) = n
}
