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
package dev.keliver.compose.core.composeui.windows.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.DatePicker
import dev.keliver.compose.material3.DateRangePicker
import dev.keliver.compose.material3.DisplayMode
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.SelectableDates
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberDatePickerState
import dev.keliver.compose.material3.rememberDateRangePickerState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.window.Dialog
import dev.keliver.compose.ui.window.DialogProperties
import dev.keliver.compose.ui.window.Popup
import dev.keliver.compose.ui.window.PopupProperties

/** A photo viewer: a dialog as wide and as tall as the window. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun FullWidthViewer() {
  Text("the page")
  Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Box(Modifier.fillMaxSize().background(Color(0xFF102030)), contentAlignment = Alignment.Center) {
      Text("Photo 3 of 9", color = Color.White)
    }
  }
}

/** The same content in a dialog of the platform's own width. */
@Composable
fun PlainDialog() {
  Dialog(onDismissRequest = {}) {
    Box(Modifier.fillMaxWidth().height(120.dp).background(Color(0xFFFFE0B2))) { Text("Discard the draft?") }
  }
}

/** Two popups: one moved from its corner, one that may leave the window. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun Popups() {
  Box(Modifier.padding(40.dp).size(200.dp, 120.dp).background(Color(0xFFE0E0E0))) {
    Text("the anchor")
    Popup(alignment = Alignment.BottomEnd, offset = IntOffset(12, -8)) {
      Box(Modifier.size(60.dp, 30.dp).background(Color(0xFFCC6633)))
    }
    Popup(alignment = Alignment.TopStart, offset = IntOffset(-70, 40), properties = PopupProperties(focusable = true, clippingEnabled = false)) {
      Box(Modifier.size(60.dp, 30.dp).background(Color(0xFF33AA66))) { Text("new") }
    }
  }
}

private const val DAY = 86_400_000L
private const val APRIL_12_2023 = 19_459 * DAY
private const val APRIL_20_2023 = 19_467 * DAY
private const val FEBRUARY_1_2024 = 19_754 * DAY

/** Mondays to Fridays (1970-01-01 was a Thursday) of three years. */
@OptIn(ExperimentalMaterial3Api::class)
private object Weekdays : SelectableDates {
  override fun isSelectableDate(utcTimeMillis: Long): Boolean = (utcTimeMillis.floorDiv(DAY) + 3).mod(7) < 5

  override fun isSelectableYear(year: Int): Boolean = year in 2022..2024
}

/** A month whose weekends cannot be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekdaysOnly() {
  DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = APRIL_12_2023, selectableDates = Weekdays))
}

/** The last month that may be shown, which is not the selected date's. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnotherMonth() {
  DatePicker(
    state = rememberDatePickerState(
      initialSelectedDateMillis = APRIL_12_2023,
      initialDisplayedMonthMillis = FEBRUARY_1_2024,
      yearRange = 2023..2024,
    ),
  )
}

/** The date as text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TypedDate() {
  DatePicker(state = rememberDatePickerState(initialSelectedDateMillis = APRIL_12_2023, initialDisplayMode = DisplayMode.Input))
}

/** A range over a weekend that cannot be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RangeOfWeekdays() {
  DateRangePicker(
    state = rememberDateRangePickerState(
      initialSelectedStartDateMillis = APRIL_12_2023,
      initialSelectedEndDateMillis = APRIL_20_2023,
      yearRange = 2022..2024,
      selectableDates = Weekdays,
    ),
  )
}
