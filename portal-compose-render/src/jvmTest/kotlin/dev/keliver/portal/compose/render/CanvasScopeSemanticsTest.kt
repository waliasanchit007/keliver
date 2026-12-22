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

import androidx.compose.runtime.Composable
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.foundation.lazy.itemsIndexed
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.SegmentedButton
import dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.semantics.clearAndSetSemantics
import dev.keliver.compose.ui.semantics.contentDescription
import dev.keliver.compose.ui.semantics.heading
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.ingest.Recognizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * MS4-30 slice 4's equality cases, which no corpus sample reaches: each is source text read by portal-ingest and drawn by
 * [ComposeCanvas], and the protocol it sends must equal its compiled twin's (the same source as guest code). The cases are
 * lazy lists (`item`, `items` and `itemsIndexed` bound to a list, `LazyItemScope` modifiers), the scope chain (a
 * scope-receiving widget under a scope-extension wrapper) and the hand semantics modifiers (tag 511).
 */
class CanvasScopeSemanticsTest {
  private val header = """
    package dev.keliver.portal.compose.render.cases

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.animation.AnimatedVisibility
    import dev.keliver.compose.foundation.layout.Box
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.lazy.LazyColumn
    import dev.keliver.compose.foundation.lazy.LazyRow
    import dev.keliver.compose.foundation.lazy.items
    import dev.keliver.compose.foundation.lazy.itemsIndexed
    import dev.keliver.compose.foundation.shape.CircleShape
    import dev.keliver.compose.material3.NavigationBar
    import dev.keliver.compose.material3.NavigationBarItem
    import dev.keliver.compose.material3.SegmentedButton
    import dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.platform.testTag
    import dev.keliver.compose.ui.semantics.clearAndSetSemantics
    import dev.keliver.compose.ui.semantics.contentDescription
    import dev.keliver.compose.ui.semantics.heading
    import dev.keliver.compose.ui.semantics.semantics

  """.trimIndent()

  /** Reads [body] (a composable `Case`), draws it on the canvas with [binds], and asserts the wire equals [compiled]'s. */
  private fun assertEqualToCompiled(
    body: String,
    binds: Map<String, Any?> = emptyMap(),
    edit: (DocNode) -> DocNode = { it },
    compiled: @Composable () -> Unit,
  ) {
    val rec = assertNotNull(Recognizer.recognize("Case.kt", header + "\n" + body, asComponent = true), "the recognizer reads the case")
    assertEquals(emptyList(), rec.rawReasons, "ingest reads the case with no RawCode reason")
    assertEquals(0, rawCount(rec.root), "no RawCode node")
    val root = edit(rec.root)
    val problems = mutableListOf<String>()
    val canvas = GuestWire { ComposeCanvas(root, testEnv(bind = { binds[it] }, problem = { problems += it })) }
    val actual = try {
      canvas.take()
    } finally {
      canvas.cancel()
    }
    assertEquals(emptyList(), problems, "the canvas draws the case with nothing reported")
    val twin = GuestWire { compiled() }
    val expected = try {
      twin.take()
    } finally {
      twin.cancel()
    }
    assertTrue(expected.length > 20, "the compiled twin sent something")
    assertEquals(expected, actual, "the canvas sends the compiled twin's protocol")
  }

  private fun rawCount(n: DocNode): Int = (if (n is DocNode.RawCode) 1 else 0) + ((n as? DocNode.Widget)?.children.orEmpty().sumOf { rawCount(it) })

  @Test fun lazyColumnItemAndItemsBoundToAList() = assertEqualToCompiled(
    """
    @Composable
    fun Case(rows: List<String>) {
      LazyColumn {
        item { Text("header") }
        items(rows) { row -> Text(row) }
      }
    }
    """.trimIndent(),
    binds = mapOf("rows" to listOf("a", "b", "c")),
  ) {
    LazyColumn {
      item { Text("header") }
      items(listOf("a", "b", "c")) { row -> Text(row) }
    }
  }

  @Test fun lazyRowItemsIndexedBoundToAList() = assertEqualToCompiled(
    """
    @Composable
    fun Case(rows: List<String>) {
      LazyRow {
        itemsIndexed(rows) { index, row -> Text(row) }
      }
    }
    """.trimIndent(),
    binds = mapOf("rows" to listOf("x", "y")),
  ) {
    LazyRow {
      itemsIndexed(listOf("x", "y")) { _, row -> Text(row) }
    }
  }

  @Test fun lazyItemScopeModifiers() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      LazyColumn {
        item { Text("wide", Modifier.fillParentMaxWidth()) }
        item { Text("tall", Modifier.fillParentMaxHeight()) }
      }
    }
    """.trimIndent(),
  ) {
    LazyColumn {
      item { Text("wide", Modifier.fillParentMaxWidth()) }
      item { Text("tall", Modifier.fillParentMaxHeight()) }
    }
  }

  @Test fun scopeReceivingWidgetUnderAScopeExtensionWrapper() = assertEqualToCompiled(
    """
    @Composable
    fun Case(onPick: () -> Unit) {
      NavigationBar {
        AnimatedVisibility(visible = true) {
          NavigationBarItem(selected = true, onClick = onPick, icon = { Text("H") }, label = { Text("Home") })
        }
      }
    }
    """.trimIndent(),
    binds = mapOf("onPick" to {}),
  ) {
    NavigationBar {
      AnimatedVisibility(visible = true) {
        NavigationBarItem(selected = true, onClick = {}, icon = { Text("H") }, label = { Text("Home") })
      }
    }
  }

  @Test fun testTagSemanticsAndClearAndSetSemantics() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      Column {
        Text("a", Modifier.testTag("t"))
        Text("b", Modifier.semantics { contentDescription = "described"; heading() })
        Text("c", Modifier.clearAndSetSemantics { contentDescription = "cleared" })
      }
    }
    """.trimIndent(),
  ) {
    Column {
      Text("a", Modifier.testTag("t"))
      Text(
        "b",
        Modifier.semantics {
          contentDescription = "described"
          heading()
        },
      )
      Text("c", Modifier.clearAndSetSemantics { contentDescription = "cleared" })
    }
  }

  /** NF5 B4c: a row marked `revealsPrepared(kind)` draws as the same row without the marker (the marker has no pixels). */
  @Test fun aRevealsPreparedMarkerDrawsAsIfItWereNotThere() = assertEqualToCompiled(
    """
    import dev.keliver.compose.foundation.clickable
    import dev.keliver.compose.foundation.layout.Row
    import dev.keliver.nav.core.revealsPrepared

    @Composable
    fun Case(onOpen: () -> Unit) {
      Row(Modifier.clickable { onOpen() }.revealsPrepared(OrderKind)) { Text("row") }
    }
    """.trimIndent(),
    binds = mapOf("onOpen" to {}),
  ) {
    Row(Modifier.clickable {}) { Text("row") }
  }

  /** M1: a literal `item(key = …)` is passed to the guest, which sends it on the wire as the compiled screen does. */
  @Test fun aLiteralItemKeyIsSentOnTheWire() = assertEqualToCompiled(
    """
    @Composable
    fun Case() {
      LazyColumn {
        item(key = "x") { Text("keyed") }
        item(key = 7) { Text("int keyed") }
      }
    }
    """.trimIndent(),
  ) {
    LazyColumn {
      item(key = "x") { Text("keyed") }
      item(key = 7) { Text("int keyed") }
    }
  }

  /** M1: a key the canvas cannot evaluate is reported with its cause (the corpus counts it), and the list is still drawn. */
  @Test fun aKeyTheCanvasCannotEvaluateIsReported() {
    val (problems, _) = draw(
      """
      @Composable
      fun Case(rows: List<String>) {
        LazyColumn {
          item(key = rows.size) { Text("n") }
          items(rows, key = { it }) { row -> Text(row) }
        }
      }
      """.trimIndent(),
      mapOf("rows" to listOf("a", "b")),
    )
    assertEquals(2, problems.size, problems.toString())
    assertTrue(problems.all { it.startsWith("a lazy") && "is code the ED0 canvas does not evaluate" in it }, problems.toString())
  }

  /**
   * L3: `itemsIndexed`'s index is bound. Ingest reads no Int in a template and the canvas reads only Boolean and emptiness
   * conditions, so the text is bound to `index` in the document (an editor's binding edit) and the twin prints it.
   */
  @Test fun itemsIndexedBindsTheIndex() = assertEqualToCompiled(
    """
    @Composable
    fun Case(rows: List<String>) {
      LazyColumn {
        itemsIndexed(rows) { index, row -> Text(row) }
      }
    }
    """.trimIndent(),
    binds = mapOf("rows" to listOf("p", "q", "r")),
    edit = { root -> mapWidgets(root) { w -> if (w.type.startsWith(textPrefix)) w.copy(props = w.props + ("text" to PropValue.Bind("index"))) else w } },
  ) {
    LazyColumn {
      itemsIndexed(listOf("p", "q", "r")) { index, _ -> Text(index.toString()) }
    }
  }

  /** L1: a `SingleChoiceSegmentedButtonRow { SegmentedButton }`, whose receiver is the row's own scope. */
  @Test fun segmentedButtonInItsRow() = assertEqualToCompiled(
    """
    @Composable
    fun Case(onPick: () -> Unit) {
      SingleChoiceSegmentedButtonRow {
        SegmentedButton(selected = true, onClick = onPick, shape = CircleShape) { Text("One") }
      }
    }
    """.trimIndent(),
    binds = mapOf("onPick" to {}),
  ) {
    SingleChoiceSegmentedButtonRow {
      SegmentedButton(selected = true, onClick = {}, shape = CircleShape) { Text("One") }
    }
  }

  /** L2: a scope-receiving widget no slot encloses is reported, and draws nothing. */
  @Test fun aNavigationBarItemAtTheRootIsReportedAndDrawsNothing() {
    // Ingest refuses the item outside a Row from source, so the document is an editor's move: the item taken out of its bar.
    val (problems, wire) = draw(
      """
      @Composable
      fun Case(onPick: () -> Unit) {
        NavigationBar {
          NavigationBarItem(selected = true, onClick = onPick, icon = { Text("H") })
        }
      }
      """.trimIndent(),
      mapOf("onPick" to {}),
    ) { root -> findWidget(root) { it.type.startsWith("dev.keliver.compose.material3.NavigationBarItem#") } }
    assertTrue(problems.any { "NavigationBarItem needs a RowScope receiver; no enclosing slot gives one" in it }, problems.toString())
    val empty = GuestWire { }
    val expected = try {
      empty.take()
    } finally {
      empty.cancel()
    }
    assertEquals(expected, wire, "nothing is drawn")
  }

  /** M2: a layout scope behind an inner one of the same marker is not a receiver (`Column { Box { Text(Modifier.weight) } }` does not compile). */
  @Test fun anOuterLayoutScopeBehindAnInnerOneIsNotFound() {
    // Ingest refuses `weight` inside a Box from source; an editor move can produce it: the weighted Text dragged into the Box.
    val (problems, _) = draw(movedWeightedText) { root -> intoTheBox(root) }
    assertTrue(problems.any { "is not drawn" in it && "outside its scope" in it }, problems.toString())
  }

  /** M2's control: the same modifier left directly in the `Column` resolves its `ColumnScope`. */
  @Test fun aColumnWeightDirectlyInTheColumnDraws() {
    val (problems, _) = draw(movedWeightedText)
    assertEquals(emptyList(), problems)
  }

  private val movedWeightedText = """
    @Composable
    fun Case() {
      Column {
        Text("w", Modifier.weight(1f))
        Box { Text("b") }
      }
    }
  """.trimIndent()

  /** The Column's first child (the weighted Text) moved into the Box that follows it. */
  private fun intoTheBox(root: DocNode): DocNode = mapWidgets(root) { w ->
    if (w.type.startsWith("dev.keliver.compose.foundation.layout.Column#")) {
      val box = w.children[1] as DocNode.Widget
      w.copy(children = listOf(box.copy(children = listOf(w.children[0]))))
    } else {
      w
    }
  }

  private val textPrefix = "dev.keliver.compose.material3.Text#"

  /** [root] with [f] applied to every widget, children first. */
  private fun mapWidgets(root: DocNode, f: (DocNode.Widget) -> DocNode.Widget): DocNode = when (root) {
    is DocNode.Widget -> f(root.copy(children = root.children.map { mapWidgets(it, f) }))
    else -> root
  }

  private fun findWidget(root: DocNode, p: (DocNode.Widget) -> Boolean): DocNode {
    if (root is DocNode.Widget) {
      if (p(root)) return root
      for (c in root.children) findWidget(c, p).let { if (it !== notFound) return it }
    }
    return notFound
  }

  private val notFound: DocNode = DocNode.RawCode(dev.keliver.portal.document.Handle(-1), "not found")

  /** Reads [body], draws it (the document [edit]ed first) with [binds]: the problems reported, and the wire. */
  private fun draw(body: String, binds: Map<String, Any?> = emptyMap(), edit: (DocNode) -> DocNode = { it }): Pair<List<String>, String> {
    val rec = assertNotNull(Recognizer.recognize("Case.kt", header + "\n" + body, asComponent = true), "the recognizer reads the case")
    assertEquals(emptyList(), rec.rawReasons, "ingest reads the case with no RawCode reason")
    val root = edit(rec.root)
    assertTrue(root !== notFound, "the edit found its node")
    val problems = mutableListOf<String>()
    val canvas = GuestWire { ComposeCanvas(root, testEnv(bind = { binds[it] }, problem = { problems += it })) }
    val wire = try {
      canvas.take()
    } finally {
      canvas.cancel()
    }
    return problems to wire
  }
}
