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
import dev.keliver.compose.foundation.text.input.clearText
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField

/**
 * MS4-17 (review of #383, M2): a field on a `TextFieldState` that is hidden while the guest clears the state. Guest
 * only (no same-source pair): natively `clearText` is an extension function, the guest's is a member.
 */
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
    // Review N2: a clear queued while the field was shown, then hidden, must not replay over a later hidden edit.
    Button(onClick = {
      state.clearText()
      editing = false
    }) { Text("Cancel") }
    Button(onClick = {
      state.setTextAndPlaceCursorAtEnd("Ada")
      editing = true
    }) { Text("Fill") }
  }
}
