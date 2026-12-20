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
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.browser.document
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLSelectElement

/**
 * MS4-30: inserting a widget (or adding a modifier) with a REQUIRED event asks which Bindings action to wire: choosing inserts it
 * wired to that action, cancelling writes nothing, and with no action the insert is refused with the message.
 */
class EditorActionPickerTest {
  private val m3 = "dev.keliver.compose.material3"
  private val layout = "dev.keliver.compose.foundation.layout"
  private val foundation = "dev.keliver.compose.foundation"

  private val catalog = ComposeWidgetCatalog.parseCatalog(
    """
    [{"group":"core","widgets":[
      {"name":"Text","guest":"$m3.Text","tag":10,"params":[{"name":"text","kind":"string","type":"kotlin.String"}]},
      {"name":"Button","guest":"$m3.Button","tag":11,"params":[
        {"name":"onClick","kind":"event"},
        {"name":"content","kind":"slot","scope":"$layout.RowScope"}]}
    ],"modifiers":[
      {"name":"clickable","guest":"$foundation.clickable","tag":3,"params":[{"name":"onClick","kind":"event"}]},
      {"name":"padding","guest":"$layout.padding","tag":2,"params":[{"name":"all","kind":"dp","type":"dev.keliver.compose.ui.unit.Dp"}]}
    ]}]
    """,
  )

  private val button get() = catalog.widgetEntries.first { it.name == "Button" }
  private val text get() = catalog.widgetEntries.first { it.name == "Text" }
  private val clickable get() = catalog.modifierEntries.first { it.name == "clickable" }

  private fun picker(): HTMLElement? = document.querySelector("[data-action-picker]") as? HTMLElement

  private fun dismiss() {
    while (true) (picker() ?: break).remove()
  }

  private fun choose(value: String) {
    val sel = picker()!!.querySelector("select") as HTMLSelectElement
    sel.value = value
    sel.dispatchEvent(org.w3c.dom.events.Event("change"))
  }

  private fun press(label: String) {
    val buttons = picker()!!.querySelectorAll("button")
    (0 until buttons.length).map { buttons.item(it) as HTMLButtonElement }.first { it.textContent == label }.click()
  }

  private fun toasts(): String = document.body?.textContent.orEmpty()

  @Test fun theRequiredEventIsFoundOnlyWhereTheCallCannotLeaveItOut() {
    assertEquals("onClick", dev.keliver.portal.document.ComposeNodes.requiredEvent(button))
    assertNull(dev.keliver.portal.document.ComposeNodes.requiredEvent(text))
  }

  @Test fun choosingAnActionInsertsTheWidgetWiredToIt() {
    dismiss()
    var built: DocNode? = null
    buildComposeNodeWithPicker(button, listOf("moved", "saved"), true) { built = it }
    assertNull(built, "nothing is inserted before the user chooses")
    assertNotNull(picker())
    assertTrue((picker()!!.querySelector("button.primary") as HTMLButtonElement).disabled, "Insert waits for a choice")
    choose("saved")
    press("Insert")
    val node = built as DocNode.Widget
    assertEquals(PropValue.Action("saved"), node.props["onClick"])
    assertNull(picker(), "the picker closes")
  }

  private val chip = dev.keliver.portal.ComponentSpec(
    name = "StatusChip",
    props = emptyList(),
    events = listOf(dev.keliver.portal.ComponentEventSpec("onTap")),
    paramTypes = linkedMapOf("label" to "String", "tint" to "Color", "onTap" to "() -> Unit", "modifier" to "Modifier"),
  )

  @Test fun anAppComponentWithARequiredEventAsksForTheActionAndWritesItsColourAtAPlaceholder() {
    dismiss()
    var built: DocNode? = null
    buildComponentNodeWithPicker(chip, listOf("moved", "saved")) { built = it }
    assertNull(built, "nothing is inserted before the user chooses")
    assertNotNull(picker())
    choose("saved")
    press("Insert")
    val node = built as DocNode.Widget
    assertEquals("StatusChip", node.type)
    assertEquals(PropValue.Action("saved"), node.props["onTap"])
    assertEquals(PropValue.Lit("c", s = "4278190080"), node.props["tint"])
    assertNull(node.props["modifier"])
  }

  @Test fun anAppComponentWithNoActionToWireIsRefused() {
    dismiss()
    var built: DocNode? = null
    buildComponentNodeWithPicker(chip, emptyList()) { built = it }
    assertNull(built)
    assertNull(picker())
    assertTrue("onTap" in toasts(), toasts())
  }

  @Test fun cancellingInsertsNothing() {
    dismiss()
    var built: DocNode? = null
    buildComposeNodeWithPicker(button, listOf("moved"), true) { built = it }
    choose("moved")
    press("Cancel")
    assertNull(built)
    assertNull(picker())
  }

  @Test fun noActionRefusesWithTheMessageAndOpensNoPicker() {
    dismiss()
    var built: DocNode? = null
    buildComposeNodeWithPicker(button, emptyList(), true) { built = it }
    assertNull(built)
    assertNull(picker())
    assertTrue("has no action to call" in toasts(), toasts())
  }

  @Test fun aWidgetWithNoRequiredEventIsInsertedWithoutAsking() {
    dismiss()
    var built: DocNode? = null
    buildComposeNodeWithPicker(text, listOf("moved"), true) { built = it }
    assertNotNull(built)
    assertNull(picker())
  }

  @Test fun aModifierWithARequiredEventUsesThePickerToo() {
    dismiss()
    val node = DocNode.Widget(Handle(2), "$m3.Text#10")
    val sent = mutableListOf<List<DocOp>>()
    addModifierWithPicker(node, clickable, listOf("moved", "saved"), true) { sent += it }
    assertTrue(sent.isEmpty(), "nothing is written before the choice")
    choose("moved")
    press("Insert")
    assertEquals(
      listOf(
        listOf<DocOp>(
          DocOp.SetModifier(Handle(2), "0:clickable#3", PropValue.Lit("b", b = true)),
          DocOp.SetModifier(Handle(2), "0:clickable#3.onClick", PropValue.Action("moved")),
        ),
      ),
      sent,
    )
    sent.clear()
    addModifierWithPicker(node, clickable, listOf("moved"), true) { sent += it }
    press("Cancel")
    assertTrue(sent.isEmpty(), "a cancel writes nothing")
  }
}
