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
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ExposedDropdownMenuAnchorType
import dev.keliver.compose.material3.ExposedDropdownMenuBox
import dev.keliver.compose.material3.ExposedDropdownMenuDefaults
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17h2 (design §40 (5)): Compose's own exposed-dropdown sample, written as it writes it: the field's `trailingIcon` is
 * `ExposedDropdownMenuDefaults.TrailingIcon(expanded)`, its `colors` are `ExposedDropdownMenuDefaults.textFieldColors()`, the items'
 * `contentPadding` is `ExposedDropdownMenuDefaults.ItemContentPadding`, and the menu is sized with `Modifier.exposedDropdownSize`
 * (box A: the default, the anchor's width; box B: `matchAnchorWidth = false`, the items' own width).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ExposedDropdownDefaultsPanel() {
  var expandedA by remember { mutableStateOf(false) }
  var choiceA by remember { mutableStateOf("Apple") }
  var expandedB by remember { mutableStateOf(false) }
  var choiceB by remember { mutableStateOf("Red") }
  Column(Modifier.padding(16.dp)) {
    Text("A $choiceA $expandedA, B $choiceB $expandedB")
    ExposedDropdownMenuBox(expanded = expandedA, onExpandedChange = { expandedA = it }, modifier = Modifier.fillMaxWidth()) {
      TextField(
        value = choiceA,
        onValueChange = { },
        readOnly = true,
        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedA) },
        // Box A passes non-default colours (the wire carries the 38 colour parameters; MS4-17h2 review M1); box B keeps the defaults.
        colors = ExposedDropdownMenuDefaults.textFieldColors(
          focusedContainerColor = Color(0xFFFFE0E0),
          unfocusedContainerColor = Color(0xFFFFE0E0),
          unfocusedTrailingIconColor = Color(0xFF00AA00),
        ),
      )
      ExposedDropdownMenu(expanded = expandedA, onDismissRequest = { expandedA = false }, modifier = Modifier.exposedDropdownSize()) {
        for (option in listOf("Apple", "Banana", "Cherry")) {
          DropdownMenuItem(
            text = { Text(option) },
            onClick = {
              choiceA = option
              expandedA = false
            },
            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
          )
        }
      }
    }
    ExposedDropdownMenuBox(expanded = expandedB, onExpandedChange = { expandedB = it }, modifier = Modifier.fillMaxWidth()) {
      TextField(
        value = choiceB,
        onValueChange = { },
        readOnly = true,
        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedB) },
        colors = ExposedDropdownMenuDefaults.textFieldColors(),
      )
      ExposedDropdownMenu(
        expanded = expandedB,
        onDismissRequest = { expandedB = false },
        matchAnchorWidth = false,
        modifier = Modifier.exposedDropdownSize(matchAnchorWidth = false),
      ) {
        for (option in listOf("Red", "Green")) {
          DropdownMenuItem(
            text = { Text(option) },
            onClick = {
              choiceB = option
              expandedB = false
            },
            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
          )
        }
      }
    }
  }
}
