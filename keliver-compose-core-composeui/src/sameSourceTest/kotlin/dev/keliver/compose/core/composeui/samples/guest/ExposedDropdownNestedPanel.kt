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
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material.icons.Icons
import dev.keliver.compose.material.icons.filled.ArrowDropDown
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ExposedDropdownMenuAnchorType
import dev.keliver.compose.material3.ExposedDropdownMenuBox
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17h review fix (design §40): the anchor is not the box's direct child, and not first in its chain. Box A wraps its field in a
 * `Column` and writes `Modifier.padding(16.dp).menuAnchor(…)` (the anchor is the padded box, as Compose measures it); box B's
 * anchor is a trailing icon with `menuAnchor(SecondaryEditable)` next to an editable field with `PrimaryEditable`, Compose's own
 * editable pattern. Both find the box's scope as the nearest enclosing one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ExposedDropdownNestedPanel() {
  var expandedA by remember { mutableStateOf(false) }
  var choiceA by remember { mutableStateOf("Apple") }
  var expandedB by remember { mutableStateOf(false) }
  var choiceB by remember { mutableStateOf("Red") }
  Column(Modifier.padding(16.dp)) {
    Text("A $choiceA $expandedA, B $choiceB $expandedB")
    ExposedDropdownMenuBox(expanded = expandedA, onExpandedChange = { expandedA = it }, modifier = Modifier.fillMaxWidth()) {
      Column {
        TextField(
          value = choiceA,
          onValueChange = { },
          readOnly = true,
          modifier = Modifier.padding(16.dp).menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
      }
      ExposedDropdownMenu(expanded = expandedA, onDismissRequest = { expandedA = false }) {
        DropdownMenuItem(text = { Text("Apple") }, onClick = {
          choiceA = "Apple"
          expandedA = false
        })
        DropdownMenuItem(text = { Text("Banana") }, onClick = {
          choiceA = "Banana"
          expandedA = false
        })
      }
    }
    ExposedDropdownMenuBox(expanded = expandedB, onExpandedChange = { expandedB = it }, modifier = Modifier.fillMaxWidth()) {
      TextField(
        value = choiceB,
        onValueChange = { choiceB = it },
        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable).fillMaxWidth(),
        trailingIcon = {
          Icon(Icons.Filled.ArrowDropDown, contentDescription = "drop B", modifier = Modifier.testTag("dropB").menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable))
        },
      )
      ExposedDropdownMenu(expanded = expandedB, onDismissRequest = { expandedB = false }) {
        DropdownMenuItem(text = { Text("Red") }, onClick = {
          choiceB = "Red"
          expandedB = false
        })
        DropdownMenuItem(text = { Text("Green") }, onClick = {
          choiceB = "Green"
          expandedB = false
        })
      }
    }
  }
}
