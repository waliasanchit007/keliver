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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.material3.Checkbox
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.RadioButton
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Switch
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.TriStateCheckbox
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.state.ToggleableState
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17: Material 3 part 2 on one screen: a checkbox, a tri-state checkbox, a switch, a radio button, a slider and
 * two text fields on a `TextFieldState`. [onEvent] reports each change (`"check:true"`, `"slider:0.5"`).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3InputsPanel(onEvent: (String) -> Unit) {
  var checked by remember { mutableStateOf(false) }
  var switched by remember { mutableStateOf(true) }
  var selected by remember { mutableStateOf(false) }
  var slider by remember { mutableStateOf(0.25f) }
  val name = rememberTextFieldState("Ada")
  val note = rememberTextFieldState()
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Checkbox(checked = checked, onCheckedChange = {
        checked = it
        onEvent("check:$it")
      })
      Text("Check")
      TriStateCheckbox(state = ToggleableState.Indeterminate, onClick = { onEvent("tri") })
      Text("Tri")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Switch(checked = switched, onCheckedChange = {
        switched = it
        onEvent("switch:$it")
      })
      Text("Switch")
      RadioButton(selected = selected, onClick = {
        selected = !selected
        onEvent("radio")
      })
      Text("Radio")
    }
    Slider(value = slider, onValueChange = {
      slider = it
      onEvent("slider:$it")
    }, modifier = Modifier.fillMaxWidth(), onValueChangeFinished = { onEvent("slider-finished") })
    TextField(state = name, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
    Text("Hello, ${name.text}")
    OutlinedTextField(state = note, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
  }
}
