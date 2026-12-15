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
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.foundation.lazy.itemsIndexed
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.semantics.clearAndSetSemantics
import dev.keliver.compose.ui.semantics.contentDescription
import dev.keliver.compose.ui.semantics.heading
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.portal.document.DocNode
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
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.lazy.LazyColumn
    import dev.keliver.compose.foundation.lazy.LazyRow
    import dev.keliver.compose.foundation.lazy.items
    import dev.keliver.compose.foundation.lazy.itemsIndexed
    import dev.keliver.compose.material3.NavigationBar
    import dev.keliver.compose.material3.NavigationBarItem
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.platform.testTag
    import dev.keliver.compose.ui.semantics.clearAndSetSemantics
    import dev.keliver.compose.ui.semantics.contentDescription
    import dev.keliver.compose.ui.semantics.heading
    import dev.keliver.compose.ui.semantics.semantics

  """.trimIndent()

  /** Reads [body] (a composable `Case`), draws it on the canvas with [binds], and asserts the wire equals [compiled]'s. */
  private fun assertEqualToCompiled(body: String, binds: Map<String, Any?> = emptyMap(), compiled: @Composable () -> Unit) {
    val rec = assertNotNull(Recognizer.recognize("Case.kt", header + "\n" + body, asComponent = true), "the recognizer reads the case")
    assertEquals(emptyList(), rec.rawReasons, "ingest reads the case with no RawCode reason")
    assertEquals(0, rawCount(rec.root), "no RawCode node")
    val problems = mutableListOf<String>()
    val canvas = GuestWire { ComposeCanvas(rec.root, CanvasEnv(bind = { binds[it] }, problem = { problems += it })) }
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
}
