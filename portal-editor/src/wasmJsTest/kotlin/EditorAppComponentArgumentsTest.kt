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
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement

/**
 * MS4-30: an instance of an app component with Compose-typed parameters is inspected with the generated inspector's own
 * controls, committing `SetProp` on the instance.
 */
class EditorAppComponentArgumentsTest {
  private val chip = ComponentSpec(
    name = "StatusChip",
    props = emptyList(),
    events = emptyList(),
    paramTypes = linkedMapOf("label" to "String", "color" to "Color", "pad" to "Dp", "modifier" to "Modifier"),
    defaults = mapOf("pad" to "4"),
  )

  private val instance = DocNode.Widget(
    Handle(7),
    "StatusChip",
    props = mapOf("label" to PropValue.Lit("s", s = "New"), "color" to PropValue.Lit("c", s = "4294198070"), "pad" to PropValue.Lit("c", s = "8")),
  )

  private fun rows(sent: MutableList<List<DocOp>>): HTMLElement {
    val host = document.createElement("div") as HTMLElement
    appComponentComposeRows(host, instance, chip, ComposeInspectorEnv(null, instance) { sent += it })
    return host
  }

  @Test fun onlyTheComposeTypedParametersGetRows() {
    val host = rows(mutableListOf())
    val text = host.textContent.orEmpty()
    assertTrue("Compose arguments" in text, text)
    assertTrue("color" in text && "pad" in text, text)
    assertTrue("label" !in text && "modifier" !in text, "a String parameter keeps the legacy row; the modifier is the instance's chain: $text")
  }

  @Test fun editingADpArgumentSendsASetPropOnTheInstance() {
    val sent = mutableListOf<List<DocOp>>()
    val host = rows(sent)
    val dp = (0 until host.querySelectorAll("input.num").length).map { host.querySelectorAll("input.num").item(it) as HTMLInputElement }
      .single { it.value == "8" }
    dp.value = "12"
    dp.dispatchEvent(org.w3c.dom.events.Event("change"))
    assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(7), "pad", PropValue.Lit("c", s = "12")))), sent)
  }
}
