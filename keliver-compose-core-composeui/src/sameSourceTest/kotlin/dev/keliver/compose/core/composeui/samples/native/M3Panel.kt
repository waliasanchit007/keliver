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
package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ElevatedSuggestionChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * MS4-16: Material 3 part 1 on one screen: buttons of every kind, icon buttons, chips, cards,
 * surfaces, list items, dividers and a badge. [onPick] reports which button was tapped.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3Panel(onPick: (String) -> Unit) {
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Button(onClick = { onPick("filled") }) { Text("Filled") }
      ElevatedButton(onClick = { onPick("elevated") }) { Text("Elevated") }
      FilledTonalButton(onClick = { onPick("tonal") }) { Text("Tonal") }
      OutlinedButton(onClick = { onPick("outlined") }) { Text("Outlined") }
      TextButton(onClick = { onPick("text") }) { Text("Text") }
      Button(onClick = {}, enabled = false) { Text("Disabled") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      IconButton(onClick = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      FilledIconButton(onClick = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      FilledIconToggleButton(checked = true, onCheckedChange = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      BadgedBox(badge = { Badge { Text("3") } }) { Icon(Icons.Filled.Search, contentDescription = null) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      AssistChip(onClick = { onPick("assist") }, label = { Text("Assist") }, leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) })
      FilterChip(selected = true, onClick = { onPick("filter") }, label = { Text("Filter") })
      FilterChip(selected = false, onClick = {}, label = { Text("Off") })
      InputChip(selected = false, onClick = {}, label = { Text("Input") })
      SuggestionChip(onClick = {}, label = { Text("Suggest") })
      ElevatedSuggestionChip(onClick = {}, label = { Text("Elevated") })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Card { Text("Card", Modifier.padding(12.dp)) }
      ElevatedCard { Text("Elevated", Modifier.padding(12.dp)) }
      OutlinedCard(onClick = { onPick("outlinedCard") }) { Text("Outlined", Modifier.padding(12.dp)) }
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), tonalElevation = 3.dp) {
      Text("Surface", Modifier.padding(12.dp))
    }
    ListItem(
      headlineContent = { Text("Headline") },
      supportingContent = { Text("Supporting text") },
      leadingContent = { Icon(Icons.Filled.Search, contentDescription = null) },
      trailingContent = { Text("12") },
    )
    HorizontalDivider()
    Row(Modifier.height(24.dp)) {
      Text("Left")
      VerticalDivider(Modifier.padding(horizontal = 8.dp))
      Text("Right")
    }
  }
}
