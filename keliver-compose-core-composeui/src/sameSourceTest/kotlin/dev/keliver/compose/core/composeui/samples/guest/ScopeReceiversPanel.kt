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
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.MultiChoiceSegmentedButtonRow
import dev.keliver.compose.material3.MultiChoiceSegmentedButtonRowScope
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.SegmentedButton
import dev.keliver.compose.material3.SegmentedButtonDefaults
import dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow
import dev.keliver.compose.material3.Text

/**
 * MS4-17b: the widgets that are extensions of their parent's scope, on one screen: a single-choice segmented row whose
 * selection the screen holds, a multi-choice row (one of its buttons drawn by a function of the screen's own that extends
 * the row's scope), and a navigation bar with three items. A tap on a segment, a toggle or an item reaches the screen.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScopeReceiversPanel() {
  val options = listOf("Day", "Week", "Month")
  var selected by remember { mutableIntStateOf(0) }
  var bold by remember { mutableStateOf(false) }
  var italic by remember { mutableStateOf(true) }
  var item by remember { mutableIntStateOf(0) }
  Column {
    SingleChoiceSegmentedButtonRow {
      options.forEachIndexed { index, label ->
        SegmentedButton(
          selected = selected == index,
          onClick = { selected = index },
          shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
        ) { Text(label) }
      }
    }
    MultiChoiceSegmentedButtonRow {
      SegmentedButton(
        checked = bold,
        onCheckedChange = { bold = it },
        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
      ) { Text("Bold") }
      ItalicButton(italic) { italic = it }
    }
    Text("segment $selected, bold $bold, italic $italic, item $item")
    NavigationBar {
      NavigationBarItem(selected = item == 0, onClick = { item = 0 }, icon = { Text("H") }, label = { Text("Home") })
      NavigationBarItem(selected = item == 1, onClick = { item = 1 }, icon = { Text("S") }, label = { Text("Search") })
      NavigationBarItem(selected = item == 2, onClick = { item = 2 }, icon = { Text("P") }, alwaysShowLabel = false, label = { Text("Profile") })
    }
  }
}

/** A screen's own function that extends the row's scope: its button is still a direct child of the row. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
private fun MultiChoiceSegmentedButtonRowScope.ItalicButton(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  SegmentedButton(
    checked = checked,
    onCheckedChange = onCheckedChange,
    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
  ) { Text("Italic") }
}
