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
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField

/**
 * MS4-17 (fix round): the `String` text fields, whose text the host reconciles with the guest's ([transform] is the
 * guest's own rule: an uppercase, a filter), and a `TextFieldState` field that is hidden while the guest edits the
 * state.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3StringFields(transform: (String) -> String) {
  var text by remember { mutableStateOf("") }
  var outlined by remember { mutableStateOf("") }
  var basic by remember { mutableStateOf("") }
  Column {
    TextField(value = text, onValueChange = { text = transform(it) }, label = { Text("Plain") })
    Text("Typed: $text")
    Button(onClick = { text = "" }) { Text("Reset") }
    OutlinedTextField(value = outlined, onValueChange = { outlined = transform(it) }, label = { Text("Outlined") })
    Text("Outlined: $outlined")
    BasicTextField(value = basic, onValueChange = { basic = transform(it) })
    Text("Basic: $basic")
  }
}

/** A field on a `TextFieldState` that is hidden: the guest clears the state while no field is composed for it. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3HiddenField(onEvent: (String) -> Unit) {
  val state = rememberTextFieldState("Draft")
  var editing by remember { mutableStateOf(true) }
  Column {
    if (editing) TextField(state = state) else Text("Collapsed: ${state.text}")
    Button(onClick = { editing = false }) { Text("Collapse") }
    Button(onClick = {
      state.clearText()
      onEvent("cleared")
    }) { Text("Reset") }
    Button(onClick = { editing = true }) { Text("Edit") }
  }
}
