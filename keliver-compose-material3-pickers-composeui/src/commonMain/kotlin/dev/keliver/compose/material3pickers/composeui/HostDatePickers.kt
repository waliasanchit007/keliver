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
@file:OptIn(ExperimentalMaterial3Api::class, KeliverGeneratedApi::class)

package dev.keliver.compose.material3pickers.composeui

import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DateRangePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.compose.material3.CivilDate
import dev.keliver.compose.material3.SelectableDatesAnswer
import dev.keliver.compose.material3.SelectableDatesAnswerCodec
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteValues
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import kotlin.time.Clock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

// The host's side of the date pickers' hand-written factories (material3-pickers.json's `handWrittenFactories`; the guest's is
// DatePickers.kt): the real state from the arguments the guest sent. Compose's factories throw for a date outside the range of years; the
// guest makes those checks where the app is, so here an argument that breaks them is reported and left out.

/** The real `DatePickerState` for [wire]. */
@Composable
internal fun rememberHostDatePickerState(wire: RemoteObjectWire): DatePickerState {
  val a = remember(wire.id) { HostDateArguments(wire.init) }
  return rememberDatePickerState(
    initialSelectedDateMillis = a.date("initialSelectedDateMillis"),
    initialDisplayedMonthMillis = a.displayedMonth,
    yearRange = a.years,
    initialDisplayMode = a.displayMode,
    selectableDates = hostSelectableDates(wire, a),
  )
}

/** The real `DateRangePickerState` for [wire]. */
@Composable
internal fun rememberHostDateRangePickerState(wire: RemoteObjectWire): DateRangePickerState {
  val a = remember(wire.id) { HostDateArguments(wire.init) }
  val start = a.date("initialSelectedStartDateMillis")
  return rememberDateRangePickerState(
    initialSelectedStartDateMillis = start,
    initialSelectedEndDateMillis = a.endAfter(start, "initialSelectedEndDateMillis"),
    initialDisplayedMonthMillis = a.displayedMonth,
    yearRange = a.years,
    initialDisplayMode = a.displayMode,
    selectableDates = hostSelectableDates(wire, a),
  )
}

/** The factory's arguments as the guest first sent them; as in Compose, they count when the state is made. */
private class HostDateArguments(private val init: JsonObject) {
  private val sentYears: IntRange? = init["yearRange"]?.let { json ->
    RemoteValues.intRange(json)?.takeIf { !it.isEmpty() && it.first in YEARS && it.last in YEARS } ?: unreadable("yearRange", json)
  }

  /** Whether the guest sent a range of years this host cannot use: it may have refused any year, so none is selectable. */
  val yearsUnreadable: Boolean = sentYears == null && init["yearRange"] != null
  val years: IntRange = sentYears ?: DatePickerDefaults.YearRange

  val displayMode: DisplayMode = when (val mode = (init["initialDisplayMode"] as? JsonPrimitive)?.content) {
    null, "Picker" -> DisplayMode.Picker
    "Input" -> DisplayMode.Input
    else -> unreadable("initialDisplayMode", JsonPrimitive(mode)) ?: DisplayMode.Picker
  }

  /** The month to show; null is today's, which Compose finds itself. A range without today opens on its nearest month. */
  val displayedMonth: Long? = date("initialDisplayedMonthMillis") ?: run {
    val now = CivilDate.of(Clock.System.now().toEpochMilliseconds()).year
    when {
      now < years.first -> CivilDate.epochDayOfMonth(years.first * 12) * CivilDate.MILLIS_PER_DAY
      now > years.last -> CivilDate.epochDayOfMonth(years.last * 12 + 11) * CivilDate.MILLIS_PER_DAY
      else -> null
    }
  }

  /** The date argument [name], or null: none, not a number, or a year outside [years]. */
  fun date(name: String): Long? {
    val json = init[name]
    if (json == null || json is JsonNull) return null
    val millis = (json as? JsonPrimitive)?.longOrNull
    // Before the calendar's arithmetic, so a number of any size is only compared.
    return millis?.takeIf { it in MILLIS && CivilDate.of(it).year in years } ?: unreadable(name, json)
  }

  /** The date argument [name] as the end of a range from [start]: Compose refuses an end without a start, and one before it. */
  fun endAfter(start: Long?, name: String): Long? {
    val end = date(name) ?: return null
    return end.takeIf { start != null && start <= it } ?: unreadable(name, JsonPrimitive(end))
  }

  private fun <T> unreadable(name: String, json: JsonElement): T? {
    WireMismatches.report("a date picker's $name '${json.toString().take(40)}' cannot be used by this host; it is left out")
    return null
  }

  private companion object {
    /** The years a calendar can be made for (Compose counts a range's months in an Int, and formats four digits). */
    val YEARS = 1..9999
    val MILLIS = CivilDate.epochDayOfMonth(12) * CivilDate.MILLIS_PER_DAY until CivilDate.epochDayOfMonth(10_000 * 12) * CivilDate.MILLIS_PER_DAY
  }
}

/** What the guest answered so far. A new answer is a new instance, which Compose's factory gives the state it already made. */
@Composable
private fun hostSelectableDates(wire: RemoteObjectWire, a: HostDateArguments): SelectableDates {
  val json = wire.init["selectableDates"]
  return remember(json, a) {
    when {
      a.yearsUnreadable -> AnsweredDates(SelectableDatesAnswer.None)
      json == null -> DatePickerDefaults.AllDates
      else -> AnsweredDates(Json.decodeFromJsonElement(SelectableDatesAnswerCodec, json))
    }
  }
}

/** The guest's `SelectableDates` on the host: only what it said yes to. */
private class AnsweredDates(private val answer: SelectableDatesAnswer) : SelectableDates {
  override fun isSelectableDate(utcTimeMillis: Long): Boolean = answer.isSelectableDate(utcTimeMillis)
  override fun isSelectableYear(year: Int): Boolean = answer.isSelectableYear(year)
}
