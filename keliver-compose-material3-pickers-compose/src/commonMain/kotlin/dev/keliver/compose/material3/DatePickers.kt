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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteRestore
import dev.keliver.compose.remote.RemoteValues
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.time.Clock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull

// The factories of the date pickers' states, by hand (`handWrittenFactories` in material3-pickers.json): their `selectableDates` is a
// guest interface the host cannot call, so its answers are worked out ahead and sent (`SelectableDatesAnswer`). The proxies, their tags
// and the host's dispatchers are generated.

/**
 * Compose's `rememberDatePickerState`. The state itself lives on the host. [selectableDates] is asked here, ahead of the host: first for
 * a year on each side of the month shown, then, a few months a frame, for the rest of [yearRange]. A day that has no answer yet is drawn
 * disabled. As in Compose, the other arguments count when the state is made, a new [selectableDates] is taken by the state there is (asked
 * again from the month shown, at each composition that brings another instance, so `remember` one that has much to work out), a rule that
 * reads state is asked again when that state changes, a preset date
 * outside [yearRange] is refused, and the state is saved: the date, the month shown, the mode and the range survive a process death (the
 * host's app must persist the guest's saved state).
 */
@Composable
public fun rememberDatePickerState(
  initialSelectedDateMillis: Long? = null,
  initialDisplayedMonthMillis: Long? = initialSelectedDateMillis,
  yearRange: IntRange = DatePickerDefaults.YearRange,
  initialDisplayMode: DisplayMode = DisplayMode.Picker,
  selectableDates: SelectableDates = DatePickerDefaults.AllDates,
): DatePickerState {
  val remote = rememberDates(DATE, listOf(initialSelectedDateMillis), initialDisplayedMonthMillis, yearRange, initialDisplayMode, selectableDates)
  return remember(remote) { DatePickerState(remote) }
}

/**
 * Compose's `rememberDateRangePickerState`: [rememberDatePickerState] for a first and a last date. As in Compose, an end needs a start
 * that is not after it.
 */
@Composable
public fun rememberDateRangePickerState(
  initialSelectedStartDateMillis: Long? = null,
  initialSelectedEndDateMillis: Long? = null,
  initialDisplayedMonthMillis: Long? = initialSelectedStartDateMillis,
  yearRange: IntRange = DatePickerDefaults.YearRange,
  initialDisplayMode: DisplayMode = DisplayMode.Picker,
  selectableDates: SelectableDates = DatePickerDefaults.AllDates,
): DateRangePickerState {
  val selection = listOf(initialSelectedStartDateMillis, initialSelectedEndDateMillis)
  val remote = rememberDates(RANGE, selection, initialDisplayedMonthMillis, yearRange, initialDisplayMode, selectableDates)
  return remember(remote) { DateRangePickerState(remote) }
}

/** What differs between the two states: the class's name and tag, its fields' tags, and the host factory's name of each selected date. */
private class DateStateKind(
  val name: String,
  val type: Int,
  val selection: List<Pair<String, Int>>,
  val displayedMonth: Int,
  val displayMode: Int,
  val yearRange: Int,
)

private val DATE = DateStateKind(
  name = "DatePickerState",
  type = DatePickerStateTags.TYPE,
  selection = listOf("initialSelectedDateMillis" to DatePickerStateTags.selectedDateMillis),
  displayedMonth = DatePickerStateTags.displayedMonthMillis,
  displayMode = DatePickerStateTags.displayMode,
  yearRange = DatePickerStateTags.yearRange,
)

private val RANGE = DateStateKind(
  name = "DateRangePickerState",
  type = DateRangePickerStateTags.TYPE,
  selection = listOf(
    "initialSelectedStartDateMillis" to DateRangePickerStateTags.selectedStartDateMillis,
    "initialSelectedEndDateMillis" to DateRangePickerStateTags.selectedEndDateMillis,
  ),
  displayedMonth = DateRangePickerStateTags.displayedMonthMillis,
  displayMode = DateRangePickerStateTags.displayMode,
  yearRange = DateRangePickerStateTags.yearRange,
)

@Composable
private fun rememberDates(
  kind: DateStateKind,
  selection: List<Long?>,
  displayedMonthMillis: Long?,
  yearRange: IntRange,
  displayMode: DisplayMode,
  selectableDates: SelectableDates,
): RemoteObject {
  val restore = rememberSaveable(saver = RemoteRestore.Saver) { RemoteRestore() }
  val dates = remember {
    GuestDates(kind, restore.saved ?: JsonObject(emptyMap()), selection, displayedMonthMillis, yearRange, displayMode).also {
      restore.saved = null
      restore.live = it::saved
    }
  }
  dates.ask(selectableDates)?.let { questions -> LaunchedEffect(questions) { dates.askTheRest(questions) } }
  return dates.remote
}

/** Months on each side: before the picker is first drawn, and then in each frame (at most 62 questions a month pair). */
private const val MONTHS_AT_ONCE = 12
private const val MONTHS_A_FRAME = 6

/** One state's arguments, and the questions its `SelectableDates` is asked. [restored] wins over the arguments, as in Compose. */
private class GuestDates(
  private val kind: DateStateKind,
  restored: JsonObject,
  selection: List<Long?>,
  displayedMonthMillis: Long?,
  yearRange: IntRange,
  displayMode: DisplayMode,
) : RememberObserver {
  private val years: IntRange = RemoteValues.intRange(restored[YEAR_RANGE]) ?: yearRange

  /** The month the host shows when no month is named: today's (the host asks its own clock, so nothing is sent for it). */
  private val unnamedMonth: JsonElement? =
    if (displayedMonthMillis == null) JsonPrimitive(monthStart(Clock.System.now().toEpochMilliseconds())) else null

  val remote: RemoteObject = RemoteObject(
    id = RemoteObject.nextId(),
    type = kind.type,
    name = kind.name,
    restore = kind.selection.map { it.second } + kind.displayedMonth + kind.displayMode,
    init = { arguments(this) },
  )

  private var asked: SelectableDates = DatePickerDefaults.AllDates

  /** What the newest `SelectableDates` is asked; null for Compose's own, which every date and year passes. */
  private var newest: SelectableDatesQuestions? = null

  /**
   * [newest], for [arguments], which the picker's widget reads. The composition that writes it must not read it: a rule made at each
   * composition (as Compose's sample does) would then recompose its screen for ever.
   */
  private var questions: SelectableDatesQuestions? by mutableStateOf(null)

  // A rule may read state (a "from" date the user picked), as Compose's calendar lets it: a change asks it again, whichever month read it.
  private val reads = SnapshotStateObserver { it() }
  private val onRead: (Any) -> Unit = { changes++ }
  private var changes by mutableIntStateOf(0)
  private var changesAsked = 0

  init {
    reads.start()
    if (restored.isEmpty()) {
      // Compose's own checks: the app's mistake is told here, where the app is, and not on the host.
      for (date in selection) if (date != null) requireYear(date, years) { "The provided initial date's year ($it) is out of the years range of $years." }
      if (displayedMonthMillis != null) requireYear(displayedMonthMillis, years) { "The initial display month's year ($it) is out of the years range of $years." }
      if (selection.size == 2 && selection[1] != null) {
        require(selection[0] != null && selection[0]!! <= selection[1]!!) { "The provided end date needs a start date that is not after it." }
      }
    }
    for ((i, field) in kind.selection.withIndex()) {
      val (name, tag) = field
      remote.seed(tag, restored[name] ?: selection[i]?.let(::JsonPrimitive) ?: JsonNull)
    }
    remote.seed(kind.displayedMonth, restored[DISPLAYED_MONTH] ?: unnamedMonth ?: JsonPrimitive(monthStart(displayedMonthMillis!!)))
    remote.seed(kind.displayMode, restored[DISPLAY_MODE] ?: JsonPrimitive(displayMode.toString()))
    remote.seed(kind.yearRange, RemoteValues.encode(years))
  }

  /**
   * Takes a new rule as Compose's factory does, and asks it at once about the months around the one shown. A new instance that answers as
   * the one before it keeps the other months' answers meanwhile; after a change of the state a rule read, they are dropped.
   */
  fun ask(dates: SelectableDates): SelectableDatesQuestions? {
    val now = changes
    if (dates == asked && now == changesAsked) return newest
    val before = newest.takeIf { now == changesAsked }
    asked = dates
    changesAsked = now
    reads.clear()
    newest = if (dates == DatePickerDefaults.AllDates) {
      null
    } else {
      val shown = (remote.peek(kind.displayedMonth) as? JsonPrimitive)?.longOrNull ?: 0L
      observed { SelectableDatesQuestions(dates, years, CivilDate.of(shown).monthIndex, before).also { it.askMore(MONTHS_AT_ONCE) } }.also { it.publish() }
    }
    questions = newest
    return newest
  }

  /** The months after the first ones: a few a frame, told to the host each time their number has doubled (a handful of messages). */
  suspend fun askTheRest(questions: SelectableDatesQuestions) {
    var told = questions.answered
    while (!questions.isDone) {
      withFrameNanos { }
      observed { questions.askMore(MONTHS_A_FRAME) }
      if (questions.isDone || questions.answered >= 2 * told) {
        questions.publish()
        told = questions.answered
      }
    }
  }

  /** Runs [block], which asks the rule, and remembers the state it read (a scope of its own: a batch does not forget the earlier ones'). */
  private fun <T : Any> observed(block: () -> T): T {
    var result: T? = null
    reads.observeReads(Any(), onRead) { result = block() }
    return result!!
  }

  override fun onRemembered() = Unit

  override fun onForgotten() = stop()

  override fun onAbandoned() = stop()

  private fun stop() {
    reads.stop()
    reads.clear()
  }

  // The answer's wire form, kept with the answer it is of: the property is written again for every command and every field read.
  private var sent: Pair<SelectableDatesAnswer, JsonElement>? = null

  /** The host factory's arguments, with the newest value known of each field. An argument that is Compose's default is not sent. */
  private fun arguments(r: RemoteObject): JsonObject = buildJsonObject {
    for ((name, tag) in kind.selection) put(name, r.peek(tag) ?: JsonNull)
    r.peek(kind.displayedMonth)?.takeIf { it != unnamedMonth }?.let { put(DISPLAYED_MONTH, it) }
    if (years != DatePickerDefaults.YearRange) put(YEAR_RANGE, RemoteValues.encode(years))
    r.peek(kind.displayMode)?.takeIf { it != PICKER }?.let { put(DISPLAY_MODE, it) }
    questions?.answer?.let { answer ->
      val form = sent?.takeIf { it.first === answer }?.second ?: SelectableDatesAnswerCodec.toJson(answer).also { sent = answer to it }
      put("selectableDates", form)
    }
  }

  /** What is saved for a process death, under the arguments' names. */
  fun saved(): JsonObject = buildJsonObject {
    for ((name, tag) in kind.selection) remote.peek(tag)?.let { put(name, it) }
    remote.peek(kind.displayedMonth)?.let { put(DISPLAYED_MONTH, it) }
    remote.peek(kind.displayMode)?.let { put(DISPLAY_MODE, it) }
    put(YEAR_RANGE, RemoteValues.encode(years))
  }

  private inline fun requireYear(millis: Long, years: IntRange, message: (Int) -> String) {
    val year = CivilDate.of(millis).year
    require(year in years) { message(year) }
  }

  private companion object {
    const val DISPLAYED_MONTH = "initialDisplayedMonthMillis"
    const val DISPLAY_MODE = "initialDisplayMode"
    const val YEAR_RANGE = "yearRange"
    val PICKER = JsonPrimitive(DisplayMode.Picker.toString())

    fun monthStart(millis: Long): Long = CivilDate.epochDayOfMonth(CivilDate.of(millis).monthIndex) * CivilDate.MILLIS_PER_DAY
  }
}
