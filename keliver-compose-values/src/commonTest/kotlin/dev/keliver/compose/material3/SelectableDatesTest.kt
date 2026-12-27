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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.material3

import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** What the guest asks its `SelectableDates`, and what the host reads from the answer: never yes to a day the guest did not say yes to. */
class SelectableDatesTest {
  private val reported = mutableListOf<String>()
  private val sink = WireMismatches.sink

  @BeforeTest fun collectReports() {
    WireMismatches.reset()
    WireMismatches.sink = { reported += it }
  }

  @AfterTest fun restoreSink() {
    WireMismatches.reset()
    WireMismatches.sink = sink
  }

  private fun day(year: Int, month: Int, day: Int): Long = (CivilDate.epochDayOfMonth(year * 12 + month - 1) + day - 1) * CivilDate.MILLIS_PER_DAY

  private fun viaJson(answer: SelectableDatesAnswer): SelectableDatesAnswer =
    Json.decodeFromString(SelectableDatesAnswerCodec, Json.encodeToString(SelectableDatesAnswerCodec, answer))

  /** Mondays to Fridays, in years that are not 2027 (1970-01-01 was a Thursday). */
  private val weekdays = object : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = (utcTimeMillis.floorDiv(CivilDate.MILLIS_PER_DAY) + 3).mod(7) < 5
    override fun isSelectableYear(year: Int) = year != 2027
  }

  @Test fun theCalendarIsTheGregorianOne() {
    // Every day of 1896..2104: each is the day after the one before it, and months have the lengths the calendar gives them.
    var expectedYear = 1896
    var expectedMonth = 1
    var expectedDay = 1
    for (epochDay in CivilDate.epochDayOfMonth(1896 * 12)..CivilDate.epochDayOfMonth(2104 * 12 + 11) + 30) {
      val date = CivilDate.ofEpochDay(epochDay)
      assertEquals(listOf(expectedYear, expectedMonth, expectedDay), listOf(date.year, date.month, date.day))
      if (date.day == 1) assertEquals(epochDay, CivilDate.epochDayOfMonth(date.monthIndex))
      val leap = expectedYear % 4 == 0 && (expectedYear % 100 != 0 || expectedYear % 400 == 0)
      val length = when (expectedMonth) {
        2 -> if (leap) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
      }
      if (expectedDay < length) {
        expectedDay++
      } else {
        expectedDay = 1
        expectedMonth = expectedMonth % 12 + 1
        if (expectedMonth == 1) expectedYear++
      }
    }
    assertEquals(0L, CivilDate.epochDayOfMonth(1970 * 12))
    // 2020-01-04 (Google's DatePickerSample), one millisecond before and at midnight, and a day before 1970.
    assertEquals(4, CivilDate.of(1_578_096_000_000).day)
    assertEquals(3, CivilDate.of(1_578_095_999_999).day)
    assertEquals(listOf(1969, 12, 31), CivilDate.of(-1).let { listOf(it.year, it.month, it.day) })
  }

  @Test fun everyAnswerIsTheGuestsAndTheWireKeepsIt() {
    val questions = SelectableDatesQuestions(weekdays, 2025..2028, shownMonth = 2026 * 12 + 5)
    while (!questions.isDone) questions.askMore(7)
    questions.publish()
    assertEquals(48, questions.answered)
    val answer = viaJson(questions.answer)
    assertEquals(questions.answer, answer)
    for (epochDay in CivilDate.epochDayOfMonth(2025 * 12) until CivilDate.epochDayOfMonth(2029 * 12)) {
      val millis = epochDay * CivilDate.MILLIS_PER_DAY
      val year = CivilDate.of(millis).year
      assertEquals(weekdays.isSelectableYear(year) && weekdays.isSelectableDate(millis), answer.isSelectableDate(millis), "day $epochDay")
    }
    assertEquals(listOf(2025, 2026, 2028), (2020..2030).filter { answer.isSelectableYear(it) })
  }

  @Test fun aMonthNotAskedAboutYetIsNotSelectable() {
    val every = object : SelectableDates {}
    val questions = SelectableDatesQuestions(every, 1900..2100, shownMonth = 2026 * 12)
    assertFalse(questions.answer.isSelectableDate(day(2026, 1, 10)), "nothing is asked yet")
    questions.askMore(2)
    assertFalse(questions.answer.isSelectableDate(day(2026, 1, 10)), "the answer is not published yet")
    questions.publish()
    // The month shown, one after it and the two before it.
    assertTrue(questions.answer.isSelectableDate(day(2025, 11, 1)))
    assertTrue(questions.answer.isSelectableDate(day(2026, 2, 28)))
    assertFalse(questions.answer.isSelectableDate(day(2025, 10, 31)))
    assertFalse(questions.answer.isSelectableDate(day(2026, 3, 1)))
    assertTrue(questions.answer.isSelectableYear(1900), "the years are answered at once")
  }

  /** Compose asks a month when the user opens it; the guest asks ahead, so a rule that cannot answer for a far month must not end the app. */
  @Test fun aRuleThatThrowsForAMonthNobodyOpenedAnswersNoAndIsReportedOnce() {
    val shown = 2026 * 12 + 5
    val throwing = object : SelectableDates {
      override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        check(utcTimeMillis < day(2026, 9, 10)) { "no prices for $utcTimeMillis" }
        return true
      }
      override fun isSelectableYear(year: Int): Boolean = if (year == 2020) error("no calendar for $year") else true
    }
    val questions = SelectableDatesQuestions(throwing, 2020..2027, shown)
    while (!questions.isDone) questions.askMore(5)
    questions.publish()
    val answer = questions.answer
    assertTrue(answer.isSelectableDate(day(2026, 6, 30)) && answer.isSelectableDate(day(2021, 1, 1)))
    assertFalse(answer.isSelectableDate(day(2026, 9, 1)), "the whole month: Compose could not show it")
    assertFalse(answer.isSelectableDate(day(2027, 3, 3)))
    assertFalse(answer.isSelectableYear(2020) || answer.isSelectableDate(day(2020, 5, 5)))
    assertEquals(1, reported.size, "once for all the months, whose messages differ: $reported")
    assertTrue("IllegalStateException" in reported.single(), reported.single())
    assertFalse("no calendar" in reported.single(), "the app's own text: ${reported.single()}")
  }

  /** For the month on screen it is as in Compose: the calendar would throw while it composes, and so does the app's composition. */
  @Test fun aRuleThatThrowsForTheMonthShownThrows() {
    val shown = 2026 * 12 + 5
    val date = object : SelectableDates {
      override fun isSelectableDate(utcTimeMillis: Long): Boolean = error("a bug")
    }
    assertFailsWith<IllegalStateException> { SelectableDatesQuestions(date, 2020..2030, shown).askMore(1) }
    val year = object : SelectableDates {
      override fun isSelectableYear(year: Int): Boolean = if (year == 2026) error("a bug") else true
    }
    assertFailsWith<IllegalStateException> { SelectableDatesQuestions(year, 2020..2030, shown) }
    assertEquals(emptyList(), reported)
  }

  @Test fun aRuleHasNoAnswerButItsOwn() {
    val shown = 2026 * 12 + 5
    val rule = object : SelectableDates {
      override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= day(2026, 6, 10)
    }
    val asked = SelectableDatesQuestions(rule, 2020..2030, shown)
    assertEquals(0, asked.answer.months.size, "before it is asked")
    assertFalse(asked.answer.isSelectableDate(day(2026, 6, 10)))
    asked.askMore(1)
    asked.publish()
    assertFalse(asked.answer.isSelectableDate(day(2026, 6, 9)))
    assertTrue(asked.answer.isSelectableDate(day(2026, 6, 10)))
    assertFalse(asked.answer.isSelectableDate(day(2030, 1, 1)), "not asked yet")
  }

  @Test fun aRangeWithoutYearsAndAVeryLongOneAreBounded() {
    val none = SelectableDatesQuestions(weekdays, 2030..2029, shownMonth = 2026 * 12)
    none.askMore(10)
    assertTrue(none.isDone)
    assertEquals(SelectableDatesAnswer(emptyList(), 0, emptyList()), none.answer)
    var asked = 0
    val counting = object : SelectableDates {
      override fun isSelectableYear(year: Int): Boolean = true.also { asked++ }
    }
    SelectableDatesQuestions(counting, 0..Int.MAX_VALUE, shownMonth = 2026 * 12)
    assertEquals(1001, asked)
    // A shown month outside the range: the nearest one in it is asked first.
    val later = SelectableDatesQuestions(object : SelectableDates {}, 2030..2031, shownMonth = 2026 * 12)
    later.askMore(1)
    later.publish()
    assertTrue(later.answer.isSelectableDate(day(2030, 1, 31)))
  }

  @Test fun anAnswerThisSideCannotReadIsNoDateAndIsReported() {
    val yes = """{"y":[2026,2026],"m":24312,"d":[2147483647],"s":"0"}"""
    assertTrue(Json.decodeFromString(SelectableDatesAnswerCodec, yes).isSelectableDate(day(2026, 1, 1)))
    assertEquals(emptyList(), reported)
    for (unreadable in listOf(
      """{"y":[2026,2026],"m":24312,"d":[2147483647],"s":"0","not":[5]}""",
      """{"y":[2026,2026],"m":24312,"d":[2147483647],"s":"1"}""",
      """{"y":[2026],"m":24312,"d":[2147483647],"s":"0"}""",
      """{"y":[2026,2026],"m":24312,"d":[-1],"s":"0"}""",
      "\"all\"",
    )) {
      WireMismatches.reset()
      reported.clear()
      val answer = Json.decodeFromString(SelectableDatesAnswerCodec, unreadable)
      assertEquals(SelectableDatesAnswer.None, answer, unreadable)
      assertFalse(answer.isSelectableDate(day(2026, 1, 1)) || answer.isSelectableYear(2026), unreadable)
      assertEquals(1, reported.size, unreadable)
    }
  }
}
