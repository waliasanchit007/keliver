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
package dev.keliver.compose.core.composeui.explicitnull.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.core.composeui.CorpusEntry
import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.AssistChip
import dev.keliver.compose.material3.BottomSheetScaffold
import dev.keliver.compose.material3.DatePicker
import dev.keliver.compose.material3.DateRangePicker
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.FilterChip
import dev.keliver.compose.material3.InputChip
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.OutlinedIconToggleButton
import dev.keliver.compose.material3.SuggestionChip
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberDatePickerState
import dev.keliver.compose.material3.rememberDateRangePickerState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// MS4-08: every parameter whose default only the host knows, left out, given an explicit `null` and given a value. The guest and the
// native copy are the same text with other imports; ExplicitNullTest renders each pair.

// 2026-06-15, a month without today's mark in it (the picker shows the selected date's month).
private const val DAY = 1_781_481_600_000L

private val own = BorderStroke(3.dp, Color(0xFFCC3333))

@Composable
private fun Grip() {
  Box(Modifier.size(40.dp, 12.dp).background(Color(0xFF3366CC)))
}

@Composable
private fun BordersLeftOut() {
  Column {
    AssistChip(onClick = {}, label = { Text("Assist") })
    AssistChip(onClick = {}, label = { Text("Assist off") }, enabled = false)
    FilterChip(selected = false, onClick = {}, label = { Text("Filter") })
    FilterChip(selected = true, onClick = {}, label = { Text("Filter on") })
    InputChip(selected = false, onClick = {}, label = { Text("Input") })
    SuggestionChip(onClick = {}, label = { Text("Suggestion") })
    OutlinedIconToggleButton(checked = false, onCheckedChange = {}) { Text("i") }
    OutlinedIconToggleButton(checked = true, onCheckedChange = {}) { Text("i") }
  }
}

@Composable
private fun BordersGiven(border: BorderStroke?) {
  Column {
    AssistChip(onClick = {}, label = { Text("Assist") }, border = border)
    AssistChip(onClick = {}, label = { Text("Assist off") }, enabled = false, border = border)
    FilterChip(selected = false, onClick = {}, label = { Text("Filter") }, border = border)
    FilterChip(selected = true, onClick = {}, label = { Text("Filter on") }, border = border)
    InputChip(selected = false, onClick = {}, label = { Text("Input") }, border = border)
    SuggestionChip(onClick = {}, label = { Text("Suggestion") }, border = border)
    OutlinedIconToggleButton(checked = false, onCheckedChange = {}, border = border) { Text("i") }
    OutlinedIconToggleButton(checked = true, onCheckedChange = {}, border = border) { Text("i") }
  }
}

/** The explicit null becomes a value while the widget lives: the same widget, a new argument. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerTitleArrives() {
  var named by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { named = true }
  val title: @Composable (() -> Unit)? = if (named) ({ Text("Arrived") }) else null
  DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY), title = title, headline = null)
}

@OptIn(ExperimentalMaterial3Api::class)
internal val explicitNulls: List<CorpusEntry> = listOf(
  CorpusEntry("border#left out") { BordersLeftOut() },
  CorpusEntry("border#null") { BordersGiven(null) },
  CorpusEntry("border#own") { BordersGiven(own) },
  CorpusEntry("DatePicker#left out") { DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY)) },
  CorpusEntry("DatePicker#title null") { DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY), title = null) },
  CorpusEntry("DatePicker#headline null") { DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY), headline = null) },
  CorpusEntry("DatePicker#both null") { DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY), title = null, headline = null) },
  CorpusEntry("DatePicker#own title") { DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY), title = { Text("When") }) },
  CorpusEntry("DatePicker#own both") { DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = DAY), title = { Text("When") }, headline = { Text("A day in June") }) },
  CorpusEntry("DatePicker#title arrives") { DatePickerTitleArrives() },
  CorpusEntry("DateRangePicker#left out") { DateRangePicker(state = rememberDateRangePickerState(initialSelectedStartDateMillis = DAY)) },
  CorpusEntry("DateRangePicker#title null") { DateRangePicker(state = rememberDateRangePickerState(initialSelectedStartDateMillis = DAY), title = null) },
  CorpusEntry("DateRangePicker#headline null") { DateRangePicker(state = rememberDateRangePickerState(initialSelectedStartDateMillis = DAY), headline = null) },
  CorpusEntry("DateRangePicker#own both") { DateRangePicker(state = rememberDateRangePickerState(initialSelectedStartDateMillis = DAY), title = { Text("When") }, headline = { Text("Days in June") }) },
  CorpusEntry("ModalBottomSheet#left out") { ModalBottomSheet(onDismissRequest = {}) { Text("Body") } },
  CorpusEntry("ModalBottomSheet#null") { ModalBottomSheet(onDismissRequest = {}, dragHandle = null) { Text("Body") } },
  CorpusEntry("ModalBottomSheet#own") { ModalBottomSheet(onDismissRequest = {}, dragHandle = { Grip() }) { Text("Body") } },
  CorpusEntry("BottomSheetScaffold#left out") { BottomSheetScaffold(sheetContent = { Text("Sheet") }) { Text("Page") } },
  CorpusEntry("BottomSheetScaffold#null") { BottomSheetScaffold(sheetContent = { Text("Sheet") }, sheetDragHandle = null) { Text("Page") } },
  CorpusEntry("BottomSheetScaffold#own") { BottomSheetScaffold(sheetContent = { Text("Sheet") }, sheetDragHandle = { Grip() }) { Text("Page") } },
)
