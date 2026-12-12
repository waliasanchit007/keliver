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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ExposedDropdownMenuAnchorType
import dev.keliver.compose.material3.ExposedDropdownMenuBox
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17h (design §40): a read-only field that opens a menu of choices, as Compose's own sample writes it: the field is the menu's
 * anchor (`Modifier.menuAnchor`, a member of the box's scope), the menu a member of the same scope (`ExposedDropdownMenu`, no
 * import). The box reports a tap on the field (`onExpandedChange`) and a tap on an item reaches its `onClick`; the screen
 * counts both, so a test sees them reach the guest.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ExposedDropdownPanel() {
  var expanded by remember { mutableStateOf(false) }
  var choice by remember { mutableStateOf("Apple") }
  var changes by remember { mutableIntStateOf(0) }
  Column(Modifier.padding(16.dp)) {
    Text("choice $choice, changes $changes, expanded $expanded")
    Box(Modifier.size(10.dp, 24.dp))
    ExposedDropdownMenuBox(
      expanded = expanded,
      onExpandedChange = {
        changes++
        expanded = it
      },
      modifier = Modifier.fillMaxWidth(),
    ) {
      TextField(
        value = choice,
        onValueChange = { },
        readOnly = true,
        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
      )
      ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(text = { Text("Apple") }, onClick = {
          choice = "Apple"
          expanded = false
        })
        DropdownMenuItem(text = { Text("Banana") }, onClick = {
          choice = "Banana"
          expanded = false
        })
        DropdownMenuItem(text = { Text("Cherry") }, onClick = {
          choice = "Cherry"
          expanded = false
        })
      }
    }
  }
}
