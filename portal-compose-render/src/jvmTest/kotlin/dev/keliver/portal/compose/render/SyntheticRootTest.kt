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
import dev.keliver.portal.ingest.Recognizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MS4-30 slice 2 (review M1): a generated screen whose body has several top-level statements is read by the Recognizer
 * under a root it makes up (flagged [DocNode.Widget.synthetic]); the canvas draws that root's children in place, as the
 * device does, and reports nothing for the root itself.
 */
class SyntheticRootTest {
  private fun screen(body: String) = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.material3.Text

    @Composable
    fun S() {
      $body
    }
  """.trimIndent() + "\n"

  private fun ingest(body: String): DocNode.Widget =
    (Recognizer.recognize("app/screens/S.kt", screen(body)) ?: error("no screen")).root as DocNode.Widget

  private fun drawn(n: DocNode): List<Long> = when (n) {
    is DocNode.RawCode -> emptyList()
    is DocNode.Widget -> (if ('#' in n.type) listOf(n.handle.v) else emptyList()) + n.children.flatMap(::drawn)
  }

  private fun draw(root: DocNode): Pair<String, List<String>> {
    val problems = mutableListOf<String>()
    val wire = GuestWire { ComposeCanvas(root, CanvasEnv(problem = { problems += it }, tagNodes = true)) }
    val text = wire.take()
    wire.cancel()
    return text to problems
  }

  @Test fun twoRootWidgetsAreReadUnderAFlaggedRootAndBothAreDrawn() {
    val root = ingest("""Text("one"); Text("two")""")
    assertTrue(root.synthetic, "the recognizer made this root up")
    assertEquals(2, root.children.size)
    val handles = drawn(root)
    assertEquals(2, handles.size, "both Texts are Compose nodes")
    val (wire, problems) = draw(root)
    assertEquals(emptyList(), problems, "the made-up Column is not reported")
    for (h in handles) assertTrue("$EDITOR_NODE_TAG$h" in wire, "node $h is drawn")
  }

  @Test fun aTopLevelLocalAndAColumnDrawTheColumn() {
    val root = ingest("""val unused = 3; Column { Text("inside") }""")
    assertTrue(root.synthetic)
    val column = root.children.filterIsInstance<DocNode.Widget>().single { '#' in it.type }
    val (wire, problems) = draw(root)
    // The local is RawCode (reported by the canvas as it always is), nothing else.
    assertTrue(problems.all { it.startsWith("RawCode is not drawn") }, "$problems")
    assertTrue("$EDITOR_NODE_TAG${column.handle.v}" in wire, "the Column is drawn")
    for (h in drawn(column)) assertTrue("$EDITOR_NODE_TAG$h" in wire, "node $h is drawn")
  }

  @Test fun aSingleRootIsNotFlagged() {
    assertFalse(ingest("""Column { Text("a") }""").synthetic)
  }
}
