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
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MS4-30 follow-up (owner decision 8): an app component's instance is drawn by expanding the component's body with the
 * instance's arguments, tagged with the instance; what cannot be expanded is a labelled placeholder.
 */
class CanvasComponentTest {
  private val box = "dev.keliver.compose.foundation.layout.Box#1"
  private val column = "dev.keliver.compose.foundation.layout.Column#4"
  private val text = "dev.keliver.compose.material3.Text#7"

  private fun lit(s: String) = PropValue.Lit("s", s = s)

  private fun w(h: Long, type: String, props: Map<String, PropValue> = emptyMap(), children: List<DocNode> = emptyList()) =
    DocNode.Widget(Handle(h), type, props, emptyMap(), children)

  private fun text(h: Long, value: PropValue) = w(h, text, mapOf("text" to value))

  private fun instance(h: Long, name: String, vararg args: Pair<String, PropValue>, children: List<DocNode> = emptyList()) =
    w(h, name, args.toMap(), children)

  /** `Badge(label)`: a Box around a Text reading the parameter. */
  private val badge = CanvasComponent(
    name = "Badge",
    body = w(-10, box, children = listOf(text(-11, PropValue.Bind("label")))),
    params = setOf("label"),
    defaults = mapOf("label" to "Default"),
  )

  /** `Card(title)`: a Column holding a Badge that reads the Card's parameter (a nested component). */
  private val card = CanvasComponent(
    name = "Card",
    body = w(-20, column, children = listOf(instance(-21, "Badge", "label" to PropValue.Bind("title")))),
    params = setOf("title"),
  )

  private val components = listOf(badge, card).associateBy { it.name }

  private fun env(problems: MutableList<String> = mutableListOf(), tags: Boolean = false, extra: List<CanvasComponent> = emptyList()): CanvasEnv {
    val all = components + extra.associateBy { it.name }
    return CanvasEnv(problem = { problems += it }, tagNodes = tags, component = { all[it] })
  }

  private fun wire(root: DocNode, env: CanvasEnv): String {
    val g = GuestWire { ComposeCanvas(root, env) }
    return g.take().also { g.cancel() }
  }

  private fun badgeInline(label: String) = w(-1, box, children = listOf(text(-2, lit(label))))

  private fun tagCount(wire: String, handle: Long) = Regex(Regex.escape("$EDITOR_NODE_TAG$handle") + "(?![0-9])").findAll(wire).count()

  @Test fun anInstanceDrawsWhatItsBodyDrawsWithTheArgument() {
    val problems = mutableListOf<String>()
    val actual = wire(w(1, column, children = listOf(instance(100, "Badge", "label" to lit("Hi")))), env(problems))
    val expected = wire(w(1, column, children = listOf(badgeInline("Hi"))), env())
    assertEquals(expected, actual)
    assertEquals(emptyList(), problems)
  }

  @Test fun aComponentUsedTwiceDrawsEachWithItsOwnArgument() {
    val screen = w(1, column, children = listOf(instance(100, "Badge", "label" to lit("A")), instance(101, "Badge", "label" to lit("B"))))
    val expected = w(1, column, children = listOf(badgeInline("A"), badgeInline("B")))
    assertEquals(wire(expected, env()), wire(screen, env()))
  }

  @Test fun anArgumentThatIsABindingReadsTheCallersValue() {
    val screen = w(1, column, children = listOf(instance(100, "Badge", "label" to PropValue.Bind("subtitle"))))
    val bound = CanvasEnv(bind = { if (it == "subtitle") "From screen" else null }, component = { components[it] })
    assertEquals(wire(w(1, column, children = listOf(badgeInline("From screen"))), env()), wire(screen, bound))
  }

  @Test fun anOmittedArgumentTakesTheSignaturesDefault() {
    val screen = w(1, column, children = listOf(instance(100, "Badge")))
    assertEquals(wire(w(1, column, children = listOf(badgeInline("Default"))), env()), wire(screen, env()))
  }

  @Test fun aNestedComponentGetsTheOuterInstancesArgument() {
    val screen = w(1, column, children = listOf(instance(100, "Card", "title" to lit("Deep"))))
    val expected = w(1, column, children = listOf(w(-20, column, children = listOf(badgeInline("Deep")))))
    assertEquals(wire(expected, env()), wire(screen, env()))
  }

  @Test fun everyDrawnWidgetOfAnInstanceCarriesTheInstancesTag() {
    val screen = w(1, column, children = listOf(instance(100, "Card", "title" to lit("Deep")), instance(101, "Badge", "label" to lit("B"))))
    val text = wire(screen, env(tags = true))
    // Card: its Column, the nested Badge's Box and Text carry the OUTER instance (100); the Badge instance 101 has two.
    assertEquals(3, tagCount(text, 100))
    assertEquals(2, tagCount(text, 101))
    for (inner in listOf(-10L, -11L, -20L, -21L)) assertEquals(0, tagCount(text, inner), "the body's own node $inner is not a selection target")
    assertEquals(1, tagCount(text, 1), "the screen's own Column keeps its own tag")
  }

  @Test fun theInstancesContentFillsTheComponentsSlotWithItsOwnTags() {
    val frame = CanvasComponent(
      name = "Frame",
      body = w(-30, box, children = listOf(w(-31, "Slot", mapOf("name" to lit("content"))))),
      slot = "content",
    )
    val screen = w(1, column, children = listOf(instance(100, "Frame", children = listOf(text(7, lit("Inside"))))))
    val text = wire(screen, env(tags = true, extra = listOf(frame)))
    assertEquals(1, tagCount(text, 100), "the Box is the instance's")
    assertEquals(1, tagCount(text, 7), "the slotted Text keeps its own handle: a click selects it, not the instance")
    assertEquals(wire(w(1, column, children = listOf(w(-1, box, children = listOf(text(-2, lit("Inside")))))), env()), wire(screen, env(extra = listOf(frame))))
  }

  @Test fun aComponentWithNoBodyIsAPlaceholderAtTheInstanceWithItsReason() {
    val opaque = CanvasComponent(name = "Opaque", body = null, reason = "body contains code outside the portal grammar (opaque)")
    val problems = mutableListOf<String>()
    val text = wire(w(1, column, children = listOf(instance(100, "Opaque"))), env(problems, tags = true, extra = listOf(opaque)))
    assertTrue("▢ Opaque: body contains code outside the portal grammar (opaque)" in text, "the box says what it is")
    assertEquals(2, tagCount(text, 100), "its box and its label are the instance")
    assertEquals(listOf("Opaque is an app component drawn as a placeholder: body contains code outside the portal grammar (opaque)"), problems)
  }

  @Test fun aComponentThatContainsItselfIsAPlaceholderNotALoop() {
    val loop = CanvasComponent(name = "Loop", body = w(-40, column, children = listOf(instance(-41, "Loop"))))
    val problems = mutableListOf<String>()
    val text = wire(w(1, column, children = listOf(instance(100, "Loop"))), env(problems, extra = listOf(loop)))
    assertTrue("▢ Loop: a component that contains itself" in text)
    assertEquals(1, problems.size)
  }

  @Test fun aNameThatIsNoComponentIsStillAMissingWidget() {
    val problems = mutableListOf<String>()
    wire(w(1, column, children = listOf(instance(100, "Unknown"))), env(problems))
    assertEquals(listOf("Unknown is not a widget of the generated catalog"), problems)
    assertFalse(problems.any { "placeholder" in it })
  }

  @Test fun aBodyEventRunsTheInstancesActionWithTheRightArgument() {
    val fired = mutableListOf<Pair<String, Any?>>()
    val tap = CanvasComponent(name = "Tap", body = w(-50, box), events = setOf("onTap", "onPick"))
    val instance = instance(100, "Tap", "onTap" to PropValue.Action("restock"), "onPick" to PropValue.Action("open", "it"))
    val outer = CanvasEnv(action = { n, a -> fired += n to a }, component = { if (it == "Tap") tap else null })
    val inside = outer.inComponent(ComponentFrame(100, instance, tap, outer, emptyMap(), ScopeChain.Empty, listOf("Tap")))
    inside.action("onTap", null)
    inside.action("onPick", 5)
    inside.action("elsewhere", "x")
    assertEquals(listOf<Pair<String, Any?>>("restock" to null, "open" to 5, "elsewhere" to "x"), fired)
  }
}
