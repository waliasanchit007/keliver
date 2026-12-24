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
package dev.keliver.compose.core.composeui.clickmodifiers.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.LocalIndication
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.combinedClickable
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.selection.selectable
import dev.keliver.compose.foundation.selection.toggleable
import dev.keliver.compose.foundation.selection.triStateToggleable
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.ripple
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.semantics.Role
import dev.keliver.compose.ui.state.ToggleableState
import dev.keliver.compose.ui.unit.dp

/**
 * What everyday screens write on a click (`ClickModifiersTest`): `clickable` with a label and a role, with no ripple and an interaction source it
 * only passes on, and `selectable`, `toggleable` and `triStateToggleable` with a `role`. The guest copy differs from the native one in its imports only.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ClicksPanel() {
  var labelled by remember { mutableIntStateOf(0) }
  var plain by remember { mutableIntStateOf(0) }
  var noRipple by remember { mutableIntStateOf(0) }
  var withSource by remember { mutableIntStateOf(0) }
  var selected by remember { mutableStateOf(false) }
  var on by remember { mutableStateOf(false) }
  var tri by remember { mutableStateOf(ToggleableState.Off) }
  var combined by remember { mutableStateOf("") }
  var clickOnly by remember { mutableIntStateOf(0) }
  var comboNoRipple by remember { mutableStateOf("") }
  val source = remember { MutableInteractionSource() }
  Column {
    Row {
      Box1("labelled", Modifier.clickable(onClickLabel = "Open details", role = Role.Button) { labelled++ })
      Box1("plain", Modifier.clickable { plain++ })
      Box1("noRipple", Modifier.clickable(interactionSource = null, indication = null) { noRipple++ })
      Box1("withSource", Modifier.clickable(interactionSource = source, indication = null, onClickLabel = "Pick", role = Role.Tab) { withSource++ })
    }
    Row {
      Box1("selectable", Modifier.selectable(selected = selected, role = Role.RadioButton) { selected = true })
      Box1("toggleable", Modifier.toggleable(value = on, role = Role.Switch) { on = it })
      Box1(
        "tri",
        Modifier.triStateToggleable(
          state = tri,
          role = Role.Checkbox,
        ) { tri = if (tri == ToggleableState.Off) ToggleableState.On else ToggleableState.Off },
      )
      Box1("selectableNoRipple", Modifier.selectable(selected = selected, interactionSource = null, indication = null, role = Role.Tab) { selected = !selected })
    }
    Row {
      Box1(
        "combined",
        Modifier.combinedClickable(
          onClickLabel = "Open",
          role = Role.Button,
          onLongClickLabel = "More",
          onLongClick = { combined += "L" },
          onDoubleClick = { combined += "D" },
        ) { combined += "C" },
      )
      Box1("comboClickOnly", Modifier.combinedClickable { clickOnly++ })
      Box1(
        "comboNoRipple",
        Modifier.combinedClickable(interactionSource = source, indication = null, onLongClick = { comboNoRipple += "L" }) { comboNoRipple += "C" },
      )
    }
    Row {
      Box1(
        "rippled",
        Modifier.clickable(interactionSource = null, indication = ripple(bounded = false, radius = 30.dp, color = MaterialTheme.colorScheme.error)) {},
      )
      Box1("themed", Modifier.clickable(interactionSource = null, indication = LocalIndication.current) {})
      Box1("toggleNoRipple", Modifier.toggleable(value = on, interactionSource = null, indication = null, role = Role.Switch) { on = it })
      Box1(
        "triNoRipple",
        Modifier.triStateToggleable(
          state = tri,
          interactionSource = null,
          indication = null,
          role = Role.Checkbox,
        ) { tri = if (tri == ToggleableState.Off) ToggleableState.On else ToggleableState.Off },
      )
      Box1("disabled", Modifier.combinedClickable(enabled = false, onLongClick = { combined += "x" }) { combined += "y" })
    }
    Text("counts$labelled $plain $noRipple $withSource $selected $on $tri $combined $clickOnly $comboNoRipple", modifier = Modifier.testTag("counts"))
  }
}

@Composable
private fun Box1(tag: String, modifier: Modifier = Modifier) {
  Box(Modifier.size(40.dp).background(Color.LightGray).testTag(tag).then(modifier)) {}
}
