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
import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.EmptyComponentRegistry
import dev.keliver.portal.MapComponentRegistry
import dev.keliver.portal.WidgetNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The canvas scrolls a screen taller than the frame, as the app's route does on a device, unless
 * the screen scrolls itself (a vertical scroller measured inside another one fails).
 */
class CanvasScrollTest {
  private fun n(type: String, vararg children: WidgetNode, props: Map<String, Any?> = emptyMap()) =
    WidgetNode(type, props, children.toList())

  private fun screenScrollsItself(node: WidgetNode) = screenScrollsItself(node, EmptyComponentRegistry)

  @Test fun aPlainScreenIsScrolledByTheCanvas() {
    assertFalse(screenScrollsItself(n("StyledBox", n("Column", n("StyledText"), n("Row")))))
  }

  @Test fun aScreenWithItsOwnVerticalScrollerKeepsIt() {
    assertTrue(screenScrollsItself(n("Column", n("ScrollableColumn"))))
    assertTrue(screenScrollsItself(n("Box", n("LazyVerticalGrid"))))
    assertTrue(screenScrollsItself(n("VerticalPager")))
    assertTrue(screenScrollsItself(n("Column", props = mapOf("overflow" to 1))), "a Column with overflow Scroll")
    assertFalse(screenScrollsItself(n("Column", props = mapOf("overflow" to 0))))
    assertFalse(screenScrollsItself(n("Row", n("HorizontalPager"))), "horizontal scrolling does not count")
  }

  @Test fun aComponentWhoseBodyScrollsCounts() {
    val registry = MapComponentRegistry(
      listOf(
        ComponentSpec("Feed", emptyList(), emptyList(), emptyMap(), body = n("ScrollableColumn")),
        ComponentSpec("Loop", emptyList(), emptyList(), emptyMap(), body = n("Loop"), dependencies = setOf("Loop")),
      ),
    )
    assertTrue(screenScrollsItself(n("Column", n("Feed")), registry))
    assertFalse(screenScrollsItself(n("Column", n("Loop")), registry), "a self-referencing component terminates")
  }

  @Test fun anOpenedComponentSitsInsetOnAStageNothingSelects() {
    val body = selectionTagged(WidgetNode("Column", id = 7))
    val stage = componentStage(body)
    assertEquals(listOf(body), stage.children, "the component's body is drawn whole, inside the stage")
    assertEquals(16.0, stage.props["margin.start"])
    assertEquals(24.0, stage.props["margin.top"], "not flush with the frame's top edge")
    assertTrue("mod.SelectionTag.handle" !in stage.props, "a click on the stage selects nothing")
    assertTrue(stage.id < 0, "the stage's id is no document handle")
  }
}
