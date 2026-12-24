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
package dev.keliver.compose.material3

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.material3.SelectableDates`: which dates and years a date picker lets the user pick. It is
 * guest code, and the host never waits for it: the guest asks it ahead, for the months around the one on screen and for the years of
 * the picker's range, and sends the answers. A day that has no answer yet is drawn disabled, never selectable by mistake.
 *
 * As in Compose, it answers from what it was made with: a rule that changes (a "from" date the user picked) is a new instance.
 */
@Stable
public interface SelectableDates {
  /** Whether the day that starts at [utcTimeMillis] (UTC) can be picked. */
  public fun isSelectableDate(utcTimeMillis: Long): Boolean = true

  /** Whether [year] can be picked; no day of a year that cannot is selectable. */
  public fun isSelectableYear(year: Int): Boolean = true
}

/** `DatePickerDefaults.AllDates`: every date and year. The guest sends nothing for it. */
@KeliverGeneratedApi
public object AllSelectableDates : SelectableDates {
  override fun toString(): String = "DatePickerDefaults.AllDates"
}

/** The guest mirror of `androidx.compose.material3.DisplayMode`: a date picker's calendar, or its text field. */
@Immutable
@JvmInline
public value class DisplayMode internal constructor(internal val value: Int) {
  override fun toString(): String = when (this) {
    Picker -> "Picker"
    Input -> "Input"
    else -> "Unknown"
  }

  public companion object {
    /** The calendar. */
    public val Picker: DisplayMode = DisplayMode(0)

    /** The date as text. */
    public val Input: DisplayMode = DisplayMode(1)

    /** The mode of that name; null for one this side does not know. */
    @KeliverGeneratedApi
    public fun named(name: String?): DisplayMode? = listOf(Picker, Input).firstOrNull { it.toString() == name }
  }
}

/**
 * What a guest's [SelectableDates] answered, for the host: the selectable [years] of the picker's range, and one mask per month from
 * [firstMonth] (a month's index is `year * 12 + month - 1`), whose bit `n` is day `n + 1`. A month outside, or [UNANSWERED], has no
 * answer yet: none of its days is selectable.
 *
 * Wire: `{"y":[first,last,…],"m":firstMonth,"d":[mask,…],"s":"0011-"}`: the years as inclusive pairs, the distinct masks, and one
 * character per month: `-` is unanswered, else the mask at the character's place after `0`. A form this side cannot read, or one with
 * a name it does not know, is an answer in which nothing is selectable (reported): never a date that the guest refused.
 *
 * @form selectable-dates v1
 */
@KeliverGeneratedApi
@Immutable
@Serializable(with = SelectableDatesAnswerCodec::class)
public class SelectableDatesAnswer(
  public val years: List<IntRange>,
  public val firstMonth: Int,
  public val months: List<Int>,
) {
  public fun isSelectableYear(year: Int): Boolean = years.any { year in it }

  /** Whether the day [utcTimeMillis] falls on was answered with yes. */
  public fun isSelectableDate(utcTimeMillis: Long): Boolean {
    val date = CivilDate.ofEpochDay(utcTimeMillis.floorDiv(MILLIS_PER_DAY))
    val mask = months.getOrNull(date.monthIndex - firstMonth) ?: return false
    return mask != UNANSWERED && (mask ushr (date.day - 1)) and 1 == 1
  }

  override fun equals(other: Any?): Boolean =
    other is SelectableDatesAnswer && other.firstMonth == firstMonth && other.years == years && other.months == months

  override fun hashCode(): Int = 31 * (31 * years.hashCode() + firstMonth) + months.hashCode()

  public companion object {
    /** A month whose days the guest has not been asked about. */
    public const val UNANSWERED: Int = -1

    /** Nothing is selectable: what the host shows for an answer it cannot read. */
    public val None: SelectableDatesAnswer = SelectableDatesAnswer(emptyList(), 0, emptyList())
  }
}

@KeliverGeneratedApi
public object SelectableDatesAnswerCodec : JsonCodec<SelectableDatesAnswer>("dev.keliver.compose.SelectableDates") {
  override fun harmless(): SelectableDatesAnswer = SelectableDatesAnswer.None

  override fun toJson(value: SelectableDatesAnswer): JsonElement {
    val masks = value.months.filter { it != SelectableDatesAnswer.UNANSWERED }.distinct()
    val place = masks.withIndex().associate { (i, mask) -> mask to FIRST_PLACE + i }
    return JsonObject(
      mapOf(
        "y" to JsonArray(value.years.flatMap { listOf(JsonPrimitive(it.first), JsonPrimitive(it.last)) }),
        "m" to JsonPrimitive(value.firstMonth),
        "d" to JsonArray(masks.map { JsonPrimitive(it) }),
        "s" to JsonPrimitive(value.months.map { place[it] ?: NO_ANSWER }.joinToString("")),
      ),
    )
  }

  override fun fromJson(json: JsonElement): SelectableDatesAnswer {
    val o = json.jsonObject
    require(o.keys == FIELDS) { "fields ${o.keys}" }
    val years = o.getValue("y").jsonArray.map { it.jsonPrimitive.int }
    require(years.size % 2 == 0) { "years" }
    val masks = o.getValue("d").jsonArray.map { it.jsonPrimitive.int }
    require(masks.all { it >= 0 }) { "a mask" }
    return SelectableDatesAnswer(
      years = years.chunked(2) { (first, last) -> first..last },
      firstMonth = o.getValue("m").jsonPrimitive.int,
      months = o.getValue("s").jsonPrimitive.content.map { if (it == NO_ANSWER) SelectableDatesAnswer.UNANSWERED else masks[it - FIRST_PLACE] },
    )
  }

  private val FIELDS = setOf("y", "m", "d", "s")
  private const val NO_ANSWER = '-'
  private const val FIRST_PLACE = '0'
}

/** A date of the proleptic Gregorian calendar, which is the calendar Compose's date pickers use; no time zone. */
@KeliverGeneratedApi
public class CivilDate(public val year: Int, public val month: Int, public val day: Int) {
  /** Months since year 0: `year * 12 + month - 1`. */
  public val monthIndex: Int get() = year * 12 + month - 1

  public companion object {
    // Days are counted in years that begin in March, so the leap day is a year's last (the standard civil-calendar arithmetic).
    private const val DAYS_PER_ERA = 146_097
    private const val EPOCH_SHIFT = 719_468

    public fun ofEpochDay(epochDay: Long): CivilDate {
      val z = epochDay + EPOCH_SHIFT
      val era = z.floorDiv(DAYS_PER_ERA.toLong())
      val dayOfEra = (z - era * DAYS_PER_ERA).toInt()
      val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
      val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
      val shifted = (5 * dayOfYear + 2) / 153
      val month = if (shifted < 10) shifted + 3 else shifted - 9
      val year = (yearOfEra + era * 400).toInt() + if (month <= 2) 1 else 0
      return CivilDate(year, month, dayOfYear - (153 * shifted + 2) / 5 + 1)
    }

    /** The first day of the month with this [monthIndex], as days since 1970-01-01. */
    public fun epochDayOfMonth(monthIndex: Int): Long {
      val month = monthIndex.mod(12) + 1
      val year = monthIndex.floorDiv(12) - if (month <= 2) 1 else 0
      val era = year.floorDiv(400)
      val yearOfEra = year - era * 400
      val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5
      val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
      return era.toLong() * DAYS_PER_ERA + dayOfEra - EPOCH_SHIFT
    }

    /** The month [utcTimeMillis] falls in. */
    public fun monthIndexOf(utcTimeMillis: Long): Int = ofEpochDay(utcTimeMillis.floorDiv(MILLIS_PER_DAY)).monthIndex
  }
}

@KeliverGeneratedApi
public const val MILLIS_PER_DAY: Long = 86_400_000L
