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
package dev.keliver.portal.document

import dev.keliver.portal.ComponentEventSpec
import dev.keliver.portal.ComponentSlotSpec
import dev.keliver.portal.ComponentSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** MS4-30: the node a new app-component instance starts as ([ComposeNodes.newComponentNode]). */
class ComponentNodeTest {
  private val chip = ComponentSpec(
    name = "StatusChip",
    props = emptyList(),
    events = listOf(ComponentEventSpec("onTap")),
    paramTypes = linkedMapOf(
      "label" to "String",
      "count" to "Int",
      "on" to "Boolean",
      "tint" to "Color",
      "pad" to "Dp",
      "size" to "TextUnit",
      "shape" to "Shape",
      "ratio" to "Double",
      "accent" to "Color",
      "onTap" to "() -> Unit",
      "modifier" to "Modifier",
    ),
    defaults = mapOf("accent" to "4278190080"),
  )

  private fun built(spec: ComponentSpec = chip, chosen: String? = "go") =
    assertIs<ComposeNodes.NewNode.Built>(ComposeNodes.newComponentNode(spec, listOf("go"), chosenAction = chosen)).node

  @Test fun eachRequiredParameterStartsAtAPlaceholderOfItsKind() {
    val n = built()
    assertEquals(PropValue.Lit("s", s = "Label"), n.props["label"])
    assertEquals(PropValue.Lit("i", i = 0), n.props["count"])
    assertEquals(PropValue.Lit("b", b = false), n.props["on"])
    assertEquals(PropValue.Lit("c", s = "4278190080"), n.props["tint"])
    assertEquals(PropValue.Lit("c", s = "0"), n.props["pad"])
    assertEquals(PropValue.Lit("c", s = "\"14sp\""), n.props["size"])
    assertEquals(PropValue.Lit("c", s = "\"rect\""), n.props["shape"])
    assertEquals(PropValue.Lit("d", d = 0.0), n.props["ratio"])
    assertEquals(PropValue.Action("go"), n.props["onTap"])
  }

  @Test fun noOptionalParameterAndNoModifierIsWritten() {
    val n = built()
    assertNull(n.props["accent"])
    assertNull(n.props["modifier"])
    assertTrue(n.modifiers.isEmpty())
    assertEquals("StatusChip", n.type)
  }

  @Test fun aRequiredEventIsNeverWiredWithoutAChoice() {
    assertEquals("onTap", ComposeNodes.requiredEvent(chip))
    val none = assertIs<ComposeNodes.NewNode.Refused>(ComposeNodes.newComponentNode(chip, listOf("go")))
    assertTrue("onTap" in none.why && "go" in none.why, none.why)
    val noActions = assertIs<ComposeNodes.NewNode.Refused>(ComposeNodes.newComponentNode(chip, emptyList()))
    assertTrue("no action" in noActions.why, noActions.why)
    val wrong = assertIs<ComposeNodes.NewNode.Refused>(ComposeNodes.newComponentNode(chip, listOf("go"), chosenAction = "other"))
    assertTrue("other" in wrong.why, wrong.why)
  }

  @Test fun anEventThatTakesAValueIsRefused() {
    val spec = chip.copy(events = listOf(ComponentEventSpec("onPick", paramType = "Int")), paramTypes = chip.paramTypes - "onTap" + ("onPick" to "(Int) -> Unit"))
    val refused = assertIs<ComposeNodes.NewNode.Refused>(ComposeNodes.newComponentNode(spec, listOf("go"), chosenAction = "go"))
    assertTrue("onPick" in refused.why && "Int" in refused.why, refused.why)
  }

  @Test fun aParameterOfATypeWithNoPlaceholderIsRefusedByName() {
    val spec = chip.copy(paramTypes = chip.paramTypes + ("rows" to "List<Row>"))
    val refused = assertIs<ComposeNodes.NewNode.Refused>(ComposeNodes.newComponentNode(spec, listOf("go"), chosenAction = "go"))
    assertTrue("rows" in refused.why, refused.why)
  }

  @Test fun aRequiredSlotIsTheNodesOwnEmptyChildren() {
    val spec = ComponentSpec("Panel", emptyList(), emptyList(), linkedMapOf("title" to "String", "content" to "@Composable () -> Unit"), slots = listOf(ComponentSlotSpec("content")))
    val n = built(spec, null)
    assertEquals(emptyList(), n.children)
    assertEquals(setOf("title"), n.props.keys)
  }
}
