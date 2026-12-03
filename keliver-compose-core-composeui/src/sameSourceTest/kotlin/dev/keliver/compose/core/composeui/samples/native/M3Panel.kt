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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedAssistChip
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.ElevatedSuggestionChip
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

/**
 * MS4-16 (review round): the Material 3 part 1 widgets [M3Panel] does not draw, an explicit
 * `*Defaults` colours factory call, and the toggles whose `onCheckedChange` must reach the guest.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3PanelMore(onPick: (String) -> Unit) {
  var iconOn by remember { mutableStateOf(false) }
  var surfaceOn by remember { mutableStateOf(false) }
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      FilledTonalIconButton(onClick = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      OutlinedIconButton(onClick = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      IconToggleButton(checked = iconOn, onCheckedChange = {
        iconOn = it
        onPick("icon:$it")
      }) {
        Icon(Icons.Filled.Search, contentDescription = null)
      }
      FilledTonalIconToggleButton(checked = true, onCheckedChange = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      OutlinedIconToggleButton(checked = false, onCheckedChange = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      ElevatedAssistChip(onClick = {}, label = { Text("Assist") })
      ElevatedFilterChip(selected = true, onClick = {}, label = { Text("Filter") })
      ElevatedButton(
        onClick = {},
        colors = ButtonDefaults.elevatedButtonColors(containerColor = Color(0xFFFFD8E4)),
      ) { Text("Explicit colours") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      ElevatedCard(onClick = {}) { Text("Elevated click", Modifier.padding(12.dp)) }
      OutlinedCard { Text("Outlined plain", Modifier.padding(12.dp)) }
    }
    Surface(selected = true, onClick = {}, Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), tonalElevation = 2.dp) {
      Text("Surface selected", Modifier.padding(12.dp))
    }
    Surface(
      checked = surfaceOn,
      onCheckedChange = {
        surfaceOn = it
        onPick("surface:$it")
      },
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(8.dp),
      tonalElevation = 2.dp,
    ) {
      Text("Surface checked", Modifier.padding(12.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      SmallFloatingActionButton(onClick = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      LargeFloatingActionButton(onClick = {}) { Icon(Icons.Filled.Search, contentDescription = null) }
      ExtendedFloatingActionButton(onClick = {}) { Text("Extended") }
    }
    ExtendedFloatingActionButton(text = { Text("Text and icon") }, icon = { Icon(Icons.Filled.Search, contentDescription = null) }, onClick = {})
  }
}

/** MS4-16: the indeterminate progress indicators, drawn at one clock phase (the test pauses the clock). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3Progress() {
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    LinearProgressIndicator()
    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color(0xFF6750A4))
    CircularProgressIndicator()
    CircularProgressIndicator(color = Color(0xFF6750A4), strokeWidth = 6.dp)
  }
}
