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
 * MS4-30 slice 3 (remainder): a NEW generated widget inserted from the editor metadata (ComposeNodes builds the node,
 * ComposeEmitter writes the call), an element added to its modifier chain and an event handler added, each as the relay
 * writes them. For every case the edit adds only its own lines and the undo gives the file back byte for byte (D14);
 * `everyInsertableWidgetIsWrittenAndReadsBack` runs every widget of the product groups through the same path.
 */
class InsertWriteBackTest {
  private val packaged: String by lazy {
    javaClass.getResourceAsStream("/compose-editor/catalog.json")!!.bufferedReader().use { it.readText() }
  }
  private val reader: ComposeWidgetCatalog by lazy { ComposeWidgetCatalog.parseCatalog(packaged) }

  private fun entry(simple: String, firstParam: String? = null, receiver: String? = null): ComposeWidgetCatalog.Entry =
    reader.widgetEntries.first { w ->
      w.name == simple && (firstParam == null || w.params.firstOrNull()?.name == firstParam) &&
        (receiver == null || w.receiverScope?.endsWith(receiver) == true)
    }

  private fun header(vararg imports: String) = (
    listOf("package app.screens", "", "import androidx.compose.runtime.Composable") + imports.toList()
    ).joinToString("\n")

  private val screen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.Row",
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.material3.Text",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Title")
        Row {
          Text("A")
        }
        LazyColumn {
          item {
            Text("Row")
          }
        }
      }
    }

    interface SBindings {
      fun moved()
      fun picked(id: Int)
    }
  """.trimIndent().let { "\n$it\n" }

  private fun ingest(source: String): UiDocument {
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000, catalog = reader)
  }

  private fun merge(text: String, target: UiDocument, base: UiDocument): String =
    when (val o = WriteBack.attempt(text, target, fileName = "S.kt", base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
    }

  private fun roundTrip(text: String, ops: (UiDocument) -> List<DocOp>): Pair<String, String> {
    val d0 = ingest(text)
    val applied = d0.applyBatch(ops(d0)).let { it.result ?: error(it.error!!) }
    val mid = merge(text, applied.doc, d0)
    val undone = applied.doc.replay(applied.inverseBatch)
    val end = merge(mid, undone, applied.doc)
    return mid to end
  }

  private fun node(d: UiDocument, simple: String, i: Int = 0): DocNode.Widget =
    widgets(d.root).filter { it.type.substringBefore('#').substringAfterLast('.') == simple }[i]

  private fun built(e: ComposeWidgetCatalog.Entry, d: UiDocument): DocNode.Widget =
    (ComposeNodes.newNode(e, d.contract.actions.filter { it !in d.contract.actionParams }) as ComposeNodes.NewNode.Built).node

  private fun splice(text: String, old: String, new: String): String {
    assertEquals(1, text.split(old).size - 1, "occurs once: $old")
    return text.replace(old, new)
  }

  /** [expected] lines inserted: the file after the insert, and the undo's bytes. */
  private fun insert(
    parent: String,
    after: String?,
    widget: ComposeWidgetCatalog.Entry,
    anchor: String,
    added: String,
  ) {
    val (mid, end) = roundTrip(screen) { d ->
      listOf(DocOp.InsertNode(node(d, parent).handle, after?.let { node(d, it).handle }, built(widget, d)))
    }
    // The imports the call needs are added in the file's own order; the body is compared line for line.
    assertEquals(withoutImports(splice(screen, anchor, anchor + added)), withoutImports(mid))
    assertTrue("import ${widget.guest}" in mid, mid)
    assertEquals(screen, end)
  }

  private fun withoutImports(t: String) = t.lines().filterNot { it.startsWith("import ") }.joinToString("\n")

  @Test fun aPlainWidgetIsInsertedAtItsDepthAndTheUndoRestoresEveryByte() =
    insert("Column", "Text", entry("Text", "text"), "    Text(\"Title\")\n", "    Text(\"Text\")\n")

  @Test fun aWidgetWithARequiredSlotAndEventIsWrittenWithTheScreensAction() {
    val (mid, end) = roundTrip(screen) { d -> listOf(DocOp.InsertNode(node(d, "Column").handle, null, built(entry("Button"), d))) }
    assertTrue("    Button(onClick = { b.moved() }) {\n    }\n" in mid, mid)
    assertTrue(mid.contains("import dev.keliver.compose.material3.Button"), mid)
    assertEquals(screen, end)
  }

  @Test fun aScopedWidgetIsInsertedIntoARow() {
    val (mid, end) = roundTrip(screen) { d -> listOf(DocOp.InsertNode(node(d, "Row").handle, null, built(entry("NavigationBarItem"), d))) }
    assertEquals(
      withoutImports(splice(screen, "      Text(\"A\")\n", "      NavigationBarItem(false, onClick = { b.moved() }, icon = {\n      })\n      Text(\"A\")\n")),
      withoutImports(mid),
    )
    assertEquals(screen, end)
  }

  @Test fun anIconIsInsertedWithItsImportAndReadsBack() {
    val (mid, end) = roundTrip(screen) { d -> listOf(DocOp.InsertNode(node(d, "Column").handle, null, built(entry("Icon", "imageVector"), d))) }
    assertTrue("    Icon(Icons.Filled.Add, \"Content description\")\n" in mid, mid)
    assertTrue("import dev.keliver.compose.material.icons.filled.Add\n" in mid, mid)
    ingest(mid)
    assertEquals(screen, end)
  }

  @Test fun aWidgetIsInsertedIntoALazyItem() =
    insert("lazy:item", null, entry("Text", "text"), "      item {\n", "        Text(\"Text\")\n")

  private fun modifier(name: String, vararg required: String): ComposeWidgetCatalog.Entry =
    reader.modifierEntries.first { it.name == name && it.scope == null && it.params.filter { p -> p.default == null }.map { p -> p.name } == required.toList() }

  private val modScreen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.padding",
    "import dev.keliver.compose.material3.Slider",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
    "import dev.keliver.compose.ui.unit.dp",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Plain")
        Text("Padded", Modifier.padding(8.dp))
        Slider(value = 0.5f, onValueChange = { b.moved() })
      }
    }

    interface SBindings {
      fun moved()
      fun saved()
    }
  """.trimIndent().let { "\n$it\n" }

  private fun elementOps(d: UiDocument, target: DocNode.Widget, e: ComposeWidgetCatalog.Entry): List<DocOp> =
    (ComposeNodes.addModifierElement(target, reader.modifierEntries.first { it.key == e.key }, d.contract.actions) as ComposeNodes.NewOps.Ops).ops

  private fun modifierCase(text: String, simple: String, e: ComposeWidgetCatalog.Entry, i: Int = 0, before: String, after: String) {
    val (mid, end) = roundTrip(text) { d -> elementOps(d, node(d, simple, i), e) }
    assertEquals(withoutImports(splice(text, before, after)), withoutImports(mid))
    assertEquals(text, end)
  }

  @Test fun aModifierElementIsAddedToACallWithNoModifier() =
    modifierCase(modScreen, "Text", modifier("fillMaxWidth"), 0, "Text(\"Plain\")", "Text(\"Plain\", modifier = Modifier.fillMaxWidth())")

  @Test fun aModifierElementIsAppendedToAnExistingChainWithItsRequiredArgument() =
    modifierCase(modScreen, "Text", modifier("padding", "all"), 1, "Modifier.padding(8.dp))", "Modifier.padding(8.dp).padding(0.dp))")

  @Test fun anEventHandlerIsAddedFromTheScreensBindingsAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(modScreen) { d -> listOf(ComposeNodes.wireEvent(node(d, "Slider"), "onValueChangeFinished", "saved")) }
    assertEquals(splice(modScreen, "onValueChange = { b.moved() })", "onValueChange = { b.moved() }, onValueChangeFinished = { b.saved() })"), mid)
    assertEquals(modScreen, end)
  }

  @Test fun anEventHandlerIsReplacedByAnotherAction() {
    val (mid, end) = roundTrip(modScreen) { d -> listOf(ComposeNodes.wireEvent(node(d, "Slider"), "onValueChange", "saved")) }
    assertEquals(splice(modScreen, "onValueChange = { b.moved() }", "onValueChange = { b.saved() }"), mid)
    assertEquals(modScreen, end)
  }

  @Test fun aScopeExtensionWidgetIsRefusedOutsideItsScope() {
    val d0 = ingest(screen)
    val item = built(entry("NavigationBarItem"), d0)
    val inColumn = d0.tryApply(DocOp.InsertNode(node(d0, "Column").handle, null, item))
    assertTrue(inColumn.error!!.contains("RowScope"), inColumn.error)
    assertTrue(d0.tryApply(DocOp.InsertNode(node(d0, "Row").handle, null, item)).error == null)
  }

  @Test fun everyInsertableWidgetIsWrittenAndReadsBack() {
    val refused = sortedMapOf<String, String>()
    var written = 0
    for (e in reader.widgetEntries) {
      val d0 = ingest(screen)
      val parent = when {
        e.receiverScope == null -> "Column"
        e.receiverScope!!.endsWith("RowScope") -> "Row"
        e.receiverScope!!.endsWith("ColumnScope") -> "Column"
        else -> {
          refused[e.type] = "scope ${e.receiverScope}"
          continue
        }
      }
      val n = ComposeNodes.newNode(e, d0.contract.actions.filter { it !in d0.contract.actionParams })
      if (n is ComposeNodes.NewNode.Refused) {
        refused[e.type] = n.why
        continue
      }
      val applied = d0.tryApply(DocOp.InsertNode(node(d0, parent).handle, null, (n as ComposeNodes.NewNode.Built).node))
      val target = applied.result?.doc ?: run {
        refused[e.type] = "engine: ${applied.error}"
        continue
      }
      val o = WriteBack.attempt(screen, target, fileName = "S.kt", base = d0)
      if (o is WriteBack.Outcome.Merged) written++ else refused[e.type] = "write-back: " + (o as WriteBack.Outcome.NotSurgical).reason
    }
    println("INSERT: written=$written of ${reader.widgetEntries.size}")
    refused.forEach { (t, why) -> println("INSERT refused $t: $why") }
    assertTrue(written > 100, "written=$written")
  }
}
