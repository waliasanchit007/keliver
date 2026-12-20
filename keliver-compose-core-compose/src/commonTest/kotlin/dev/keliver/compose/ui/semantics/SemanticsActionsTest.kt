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
package dev.keliver.compose.ui.semantics

import dev.keliver.compose.core.compose.ExtraSemanticsImpl
import dev.keliver.compose.internal.splitModifierEvents
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.autofill.FillableData
import dev.keliver.compose.ui.autofill.createFromText
import dev.keliver.compose.ui.state.ToggleableState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-45 slice 2: the guest's half of the semantics actions, with no host and no platform: the words the host sends
 * (position, hash, arguments, then the handle) reach the guest's lambda with its arguments, and the wire text is
 * exact for a hard label. The host's half is core-composeui's SemanticsTest.
 */
class SemanticsActionsTest {
  /** The words of one host event: `-1 - word` each, then the handle (the first lambda of the chain is handle 0). */
  private fun send(events: (Int) -> Unit, vararg words: Int) {
    for (w in words) events(-1 - w)
    events(0)
  }

  private fun string(s: String): IntArray = intArrayOf(s.length) + s.map { it.code }.toIntArray()

  @Test fun onFillDataGetsTheHostsTextAndANonTextKindArrivesWithNoText() {
    val seen = mutableListOf<String?>()
    val split = splitModifierEvents(
      Modifier.semantics {
        fillableData = FillableData.createFromText("typed")!!
        toggleableState = ToggleableState.On
        onFillData {
          seen += it.textValue?.toString()
          true
        }
      },
    )
    val events = checkNotNull(split.events)
    // The entries are in the order set: fillableData 0, toggleableState 1, onFillData 2.
    val hash = semanticsActionHash("onFillData", null)
    send(events, 2, hash, 1, *string("héllo 😀"))
    send(events, 2, hash, 0)
    assertEquals(listOf<String?>("héllo 😀", null), seen)
  }

  @Test fun theWireCarriesFillableDataAndToggleableStateAsEntries() {
    val split = splitModifierEvents(
      Modifier.semantics {
        fillableData = FillableData.createFromText("typed")!!
        toggleableState = ToggleableState.Indeterminate
      },
    )
    var actions = ""
    split.modifier.forEach { if (it is ExtraSemanticsImpl) actions = it.actions }
    val entries = Json.parseToJsonElement(actions).jsonArray.map { it.jsonObject }
    assertEquals(listOf("fillableData", "toggleableState"), entries.map { it.getValue("k").jsonPrimitive.content })
    assertEquals(listOf("typed", "Indeterminate"), entries.map { it.getValue("t").jsonPrimitive.content })
  }

  @Test fun aHardLabelCrossesTheWireExactly() {
    val label = "a\"b\\c\nd\te \u0001 😀 é"
    val split = splitModifierEvents(Modifier.semantics { onClick(label) { true } })
    var actions = ""
    split.modifier.forEach { if (it is ExtraSemanticsImpl) actions = it.actions }
    val entry = Json.parseToJsonElement(actions).jsonArray.single().jsonObject
    assertEquals(label, entry.getValue("l").jsonPrimitive.content)
  }

  @Test fun anEventForAnActionThatIsGoneIsDroppedAndAShiftedPositionFindsItsAction() {
    val log = mutableListOf<String>()
    val split = splitModifierEvents(
      Modifier.semantics {
        pageUp {
          log += "pageUp"
          true
        }
        pageDown {
          log += "pageDown"
          true
        }
      },
    )
    val events = checkNotNull(split.events)
    // The host registered pageDown at position 0 (the list was [pageDown] then): the hash finds it at 1.
    send(events, 0, semanticsActionHash("pageDown", null))
    // An action the guest no longer has: dropped, nothing runs.
    send(events, 0, semanticsActionHash("pageLeft", null))
    // The position and the hash agree: runs.
    send(events, 0, semanticsActionHash("pageUp", null))
    assertEquals(listOf("pageDown", "pageUp"), log)
    assertNotNull(split.modifier)
  }

  @Test fun twoCustomActionsOfOneLabelEachRunByPosition() {
    val log = mutableListOf<String>()
    val split = splitModifierEvents(
      Modifier.semantics {
        customActions = listOf(
          CustomAccessibilityAction("Same") {
            log += "first"
            true
          },
          CustomAccessibilityAction("Same") {
            log += "second"
            true
          },
        )
      },
    )
    val events = checkNotNull(split.events)
    val hash = semanticsActionHash("custom", "Same")
    send(events, 1, hash)
    send(events, 0, hash)
    assertEquals(listOf("second", "first"), log)
  }
}
