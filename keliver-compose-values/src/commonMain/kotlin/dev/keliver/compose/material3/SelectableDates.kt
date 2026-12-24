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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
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
 * guest code, and the host never waits for it: the guest asks it ahead, first for the months around the one on screen, then for the
 * rest of the picker's years, and sends the answers. A day that has no answer yet is drawn disabled, never selectable by mistake.
 *
 * As in Compose, a picker's state takes the instance of the newest composition, so a rule may change (a "from" date the user picked); it
 * is asked again then.
 */
@Stable
public interface SelectableDates {
  /** Whether the day that starts at [utcTimeMillis] (UTC) can be picked. */
  public fun isSelectableDate(utcTimeMillis: Long): Boolean = true

  /** Whether [year] can be picked; no day of a year that cannot is selectable. */
  public fun isSelectableYear(year: Int): Boolean = true
}

/** `DatePickerDefaults.AllDates`: every date and year. The guest sends nothing for it. */
internal object AllSelectableDates : SelectableDates {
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
 * What a guest's [SelectableDates] answered so far, for the host: the selectable [years] of the picker's range, and one mask per month
 * from [firstMonth] (a month's index is `year * 12 + month - 1`), whose bit `n` is day `n + 1`. A month outside has no answer yet: none
 * of its days is selectable.
 *
 * Wire: `{"y":[first,last,…],"m":firstMonth,"d":[mask,…],"s":"0010"}`: the years as inclusive pairs, the distinct masks, and one
 * character per month, the mask at the character's place after `0`. A form this side cannot read, or one with a name it does not know,
 * is an answer in which nothing is selectable (reported): never a date that the guest refused.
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
    val date = CivilDate.of(utcTimeMillis)
    val mask = months.getOrNull(date.monthIndex - firstMonth) ?: return false
    return (mask ushr (date.day - 1)) and 1 == 1
  }

  override fun equals(other: Any?): Boolean =
    other is SelectableDatesAnswer && other.firstMonth == firstMonth && other.years == years && other.months == months

  override fun hashCode(): Int = 31 * (31 * years.hashCode() + firstMonth) + months.hashCode()

  override fun toString(): String = "SelectableDatesAnswer(years=$years, firstMonth=$firstMonth, months=${months.size})"

  public companion object {
    /** Nothing is selectable: what the host shows for an answer it cannot read. */
    public val None: SelectableDatesAnswer = SelectableDatesAnswer(emptyList(), 0, emptyList())
  }
}

@KeliverGeneratedApi
public object SelectableDatesAnswerCodec : JsonCodec<SelectableDatesAnswer>("dev.keliver.compose.SelectableDates") {
  override fun harmless(): SelectableDatesAnswer = SelectableDatesAnswer.None

  override fun toJson(value: SelectableDatesAnswer): JsonElement {
    val masks = value.months.distinct()
    val place = masks.withIndex().associate { (i, mask) -> mask to FIRST_PLACE + i }
    return JsonObject(
      mapOf(
        "y" to JsonArray(value.years.flatMap { listOf(JsonPrimitive(it.first), JsonPrimitive(it.last)) }),
        "m" to JsonPrimitive(value.firstMonth),
        "d" to JsonArray(masks.map { JsonPrimitive(it) }),
        "s" to JsonPrimitive(value.months.joinToString("") { place.getValue(it).toString() }),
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
      months = o.getValue("s").jsonPrimitive.content.map { masks[it - FIRST_PLACE] },
    )
  }

  private val FIELDS = setOf("y", "m", "d", "s")
  private const val FIRST_PLACE = '0'
}

/**
 * Asks a guest's [dates] ahead of the host: every year of [years] at once, and the months from [shownMonth] outwards ([askMore]). [answer]
 * is what the host is told, and it is Compose state. Years more than [REACH] away from the one shown are never asked about, so none of
 * their days is selectable (Compose's own range is 1900..2100).
 *
 * A rule that throws: for the month shown it throws here, in the app's composition, as Compose's calendar would. For any other month, which
 * Compose would ask only once the user opens it, the answer is no and is reported once; so it stays if the user opens that month.
 *
 * [previous]: what the rule before this one was asked. A rule written without `remember` is another instance at each composition with the
 * same answers, so as long as every new answer is the previous one the months not asked yet keep theirs, and no day is disabled for a
 * moment. The first answer that differs shows another rule: then the months it was not asked about have no answer.
 */
@KeliverGeneratedApi
public class SelectableDatesQuestions(
  private val dates: SelectableDates,
  years: IntRange,
  shownMonth: Int,
  previous: SelectableDatesQuestions? = null,
) {
  private val years: IntRange = shownMonth.floorDiv(12).let { maxOf(years.first, it - REACH)..minOf(years.last, it + REACH) }
  private val all: IntRange = if (this.years.isEmpty()) IntRange.EMPTY else this.years.first * 12..this.years.last * 12 + 11
  private val shown = if (all.isEmpty()) 0 else shownMonth.coerceIn(all)
  private val selectableYears: Set<Int> = this.years.filterTo(HashSet()) { year -> orNo(year == shown.floorDiv(12)) { dates.isSelectableYear(year) } }
  private val months = ArrayDeque<Int>()

  // The months asked about are [first] until [end].
  private var first = shown
  private var end = first

  /** The previous rule's answers, while this one's are the same. */
  private var kept: SelectableDatesAnswer? =
    previous?.current()?.takeIf { shown - it.firstMonth in it.months.indices && it.years == selectableYears.sorted().asRanges() }

  /** The answers so far, as [publish] last gave them. */
  public var answer: SelectableDatesAnswer by mutableStateOf(current())
    private set

  /** Whether every month of the range has its answer. */
  public val isDone: Boolean get() = all.isEmpty() || (first == all.first && end == all.last + 1)

  /** How many months have an answer. */
  public val answered: Int get() = months.size

  /** Asks about [count] more months after the ones asked about, and [count] before them. */
  public fun askMore(count: Int) {
    if (all.isEmpty()) return
    val before = kept
    repeat(count) {
      if (end <= all.last) months.addLast(ask(end++))
      if (first > all.first) months.addFirst(ask(--first))
    }
    // Another rule after all: the host must not go on with the old one's answers.
    if (kept !== before) publish()
  }

  /** Gives the host the answers so far. */
  public fun publish() {
    answer = current()
  }

  private fun current(): SelectableDatesAnswer {
    val years = selectableYears.sorted().asRanges()
    val kept = kept ?: return SelectableDatesAnswer(years, first, months.toList())
    // Both hold the month shown, so together they have no gap.
    val from = minOf(first, kept.firstMonth)
    val until = maxOf(end, kept.firstMonth + kept.months.size)
    return SelectableDatesAnswer(years, from, (from until until).map { months.getOrNull(it - first) ?: kept.months[it - kept.firstMonth] })
  }

  private fun ask(monthIndex: Int): Int {
    val mask = maskOf(monthIndex)
    val before = kept?.let { it.months.getOrNull(monthIndex - it.firstMonth) }
    if (before != null && before != mask) kept = null
    return mask
  }

  private fun maskOf(monthIndex: Int): Int {
    if (monthIndex.floorDiv(12) !in selectableYears) return 0
    val start = CivilDate.epochDayOfMonth(monthIndex)
    val days = (CivilDate.epochDayOfMonth(monthIndex + 1) - start).toInt()
    var mask = 0
    val answered = orNo(monthIndex == shown) {
      for (day in 0 until days) if (dates.isSelectableDate((start + day) * CivilDate.MILLIS_PER_DAY)) mask = mask or (1 shl day)
      true
    }
    return if (answered) mask else 0
  }

  /** The rule's answer to [question]; no if it throws, unless it was asked about what is [onScreen]. */
  private inline fun orNo(onScreen: Boolean, question: () -> Boolean): Boolean = try {
    question()
  } catch (e: Throwable) {
    if (onScreen) throw e
    WireMismatches.reportOnce(dates::class) {
      "a date picker's SelectableDates threw ($e) for a month that is not on screen: a guest's rule is asked ahead of the user. That month cannot be picked"
    }
    false
  }

  private fun List<Int>.asRanges(): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    for (year in this) if (ranges.lastOrNull()?.last == year - 1) ranges += ranges.removeAt(ranges.lastIndex).first..year else ranges += year..year
    return ranges
  }

  private companion object {
    const val REACH = 500
  }
}

/** A date of the proleptic Gregorian calendar, which is the calendar Compose's date pickers use; no time zone. */
@KeliverGeneratedApi
public class CivilDate(public val year: Int, public val month: Int, public val day: Int) {
  /** Months since year 0: `year * 12 + month - 1`. */
  public val monthIndex: Int get() = year * 12 + month - 1

  public companion object {
    public const val MILLIS_PER_DAY: Long = 86_400_000L

    // Days are counted in years that begin in March, so the leap day is a year's last (the standard civil-calendar arithmetic).
    private const val DAYS_PER_ERA = 146_097
    private const val EPOCH_SHIFT = 719_468

    /** The date [utcTimeMillis] falls on, in UTC. */
    public fun of(utcTimeMillis: Long): CivilDate = ofEpochDay(utcTimeMillis.floorDiv(MILLIS_PER_DAY))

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
  }
}
