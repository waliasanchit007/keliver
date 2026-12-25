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
package dev.keliver.compose.material3pickers.composeui

import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DateRangePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePickerState
import dev.keliver.compose.remote.RemoteObjectWire
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/*
 * NF5 (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 5; MS4-36 slice 2b): the origin of each picker the group's
 * `frameRules.origins` records. A generated renderer keeps the host state it resolved and answers `FrameOrigin.atOrigin` with
 * `atFrameOrigin(wire)` of it; the replay builds a FRESH state from the stored wire. A picker's preset (a selected date, an
 * hour and minute) is the guest's data, and `Shell` keeps the handle's wire, so a picker is recorded only with no preset:
 * nothing selected, the first display mode, hour and minute 0, and no command on the wire. The first value of a state the
 * user changed is not a preset, but a user's input before the recording ends it already (`input`).
 */

/** No command on the wire, and each of [initKeys] absent, null or [noPreset] ("0" for an hour). A null wire is a defaulted handle. */
private fun RemoteObjectWire?.hasNoPreset(vararg initKeys: String, noPreset: String? = null): Boolean =
  this == null || commands.isEmpty() &&
    initKeys.all { key ->
      val value = init[key]
      value == null || value is JsonNull || (value is JsonPrimitive && value.content == noPreset)
    }

/**
 * A date picker with no date selected, in its picker mode. A month to show and the answers of the guest's `SelectableDates` (which days
 * are taken) are the guest's data too, and a range of years of its own is left out with them.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun DatePickerState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  selectedDateMillis == null && displayMode == DisplayMode.Picker && wire.hasNoPreset("initialSelectedDateMillis", *DATES)

private val DATES = arrayOf("initialDisplayedMonthMillis", "yearRange", "initialDisplayMode", "selectableDates")

/** A range picker with neither end selected, in its picker mode. */
@OptIn(ExperimentalMaterial3Api::class)
internal fun DateRangePickerState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  selectedStartDateMillis == null &&
    selectedEndDateMillis == null &&
    displayMode == DisplayMode.Picker &&
    wire.hasNoPreset("initialSelectedStartDateMillis", "initialSelectedEndDateMillis", *DATES)

/** A time picker at 00:00 (its defaults), that the guest did not preset to another time. */
@OptIn(ExperimentalMaterial3Api::class)
internal fun TimePickerState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  hour == 0 && minute == 0 && wire.hasNoPreset("initialHour", "initialMinute", noPreset = "0")
