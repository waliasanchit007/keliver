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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DateRangePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.Dialog
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.keliver.compose.core.composeui.windows.guest.AnotherMonth as GuestAnotherMonth
import dev.keliver.compose.core.composeui.windows.guest.FullWidthViewer as GuestFullWidthViewer
import dev.keliver.compose.core.composeui.windows.guest.PlainDialog as GuestPlainDialog
import dev.keliver.compose.core.composeui.windows.guest.Popups as GuestPopups
import dev.keliver.compose.core.composeui.windows.guest.RangeOfWeekdays as GuestRangeOfWeekdays
import dev.keliver.compose.core.composeui.windows.guest.TypedDate as GuestTypedDate
import dev.keliver.compose.core.composeui.windows.guest.WeekdaysOnly as GuestWeekdaysOnly
import dev.keliver.compose.core.composeui.windows.native.AnotherMonth as NativeAnotherMonth
import dev.keliver.compose.core.composeui.windows.native.FullWidthViewer as NativeFullWidthViewer
import dev.keliver.compose.core.composeui.windows.native.PlainDialog as NativePlainDialog
import dev.keliver.compose.core.composeui.windows.native.Popups as NativePopups
import dev.keliver.compose.core.composeui.windows.native.RangeOfWeekdays as NativeRangeOfWeekdays
import dev.keliver.compose.core.composeui.windows.native.TypedDate as NativeTypedDate
import dev.keliver.compose.core.composeui.windows.native.WeekdaysOnly as NativeWeekdaysOnly
import dev.keliver.compose.material3.CivilDate
import dev.keliver.compose.material3.DatePicker as GuestDatePicker
import dev.keliver.compose.material3.DatePickerState as GuestDatePickerState
import dev.keliver.compose.material3.DisplayMode as GuestDisplayMode
import dev.keliver.compose.material3.DropdownMenu as GuestDropdownMenu
import dev.keliver.compose.material3.SelectableDates as GuestSelectableDates
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.rememberDatePickerState as guestDatePickerState
import dev.keliver.compose.material3.rememberDateRangePickerState as guestDateRangePickerState
import dev.keliver.compose.material3pickers.composeui.GeneratedRemoteObjects as PickersRemoteObjects
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.ui.window.Dialog as GuestDialog
import dev.keliver.compose.ui.window.DialogProperties as GuestDialogProperties
import dev.keliver.compose.ui.window.Popup as GuestPopup
import dev.keliver.compose.ui.window.PopupProperties as GuestPopupProperties
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** `Dialog`, `Popup` and the date pickers' arguments: one source on both sides, then what only a guest and a host can get wrong. */
class WindowsAndDatesTest {
  private class Pair(val name: String, val native: @Composable () -> Unit, val guest: @Composable () -> Unit)

  @Test fun oneSourceDrawsWhatNativeComposeDraws() {
    val pairs = listOf(
      Pair("FullWidthViewer", { NativeFullWidthViewer() }, { GuestFullWidthViewer() }),
      Pair("PlainDialog", { NativePlainDialog() }, { GuestPlainDialog() }),
      Pair("Popups", { NativePopups() }, { GuestPopups() }),
      Pair("WeekdaysOnly", { NativeWeekdaysOnly() }, { GuestWeekdaysOnly() }),
      Pair("AnotherMonth", { NativeAnotherMonth() }, { GuestAnotherMonth() }),
      Pair("TypedDate", { NativeTypedDate() }, { GuestTypedDate() }),
      Pair("RangeOfWeekdays", { NativeRangeOfWeekdays() }, { GuestRangeOfWeekdays() }),
    )
    val outcomes = pairs.mapIndexed { i, p -> renderPair(i, CorpusEntry(p.name, p.native), CorpusEntry(p.name, p.guest), artifacts = "windows") }
    for ((p, o) in pairs.zip(outcomes)) {
      assertTrue(o.drew, "${p.name} draws something")
      assertEquals(0, o.pixels, "${p.name}: pixels that differ")
      assertEquals(o.nativeSemantics, o.guestSemantics, "${p.name}: semantics")
    }
    assertEquals(pairs.size, outcomes.map { it.nativeHash }.toSet().size, "each panel is a picture of its own")
  }

  // -- a tap outside -------------------------------------------------------------------------------------------------------

  private fun tapOutside(window: @Composable (onDismiss: () -> Unit) -> Unit): Int {
    var dismissed = 0
    runComposeUiTest {
      val host = guestOnHost { window { dismissed++ } }
      setContent { CorpusTheme { Box(Modifier.fillMaxSize()) { host.root.Render(null) } } }
      waitForIdle()
      onNodeWithText("inside").assertExists()
      onNodeWithText("inside").performTouchInput { click() }
      waitForIdle()
      assertEquals(0, dismissed, "a tap inside dismisses nothing")
      onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(2f, 2f)) }
      waitForIdle()
      host.close()
    }
    return dismissed
  }

  @Test fun aTapOutsideReachesTheGuestUnlessThePropertiesSayNo() {
    val inside: @Composable () -> Unit = { GuestText("inside") }
    assertEquals(1, tapOutside { GuestDialog(onDismissRequest = it) { inside() } }, "Dialog")
    assertEquals(
      0,
      tapOutside { GuestDialog(onDismissRequest = it, properties = GuestDialogProperties(dismissOnClickOutside = false)) { inside() } },
      "Dialog that a tap outside does not dismiss",
    )
    val centre = dev.keliver.compose.ui.Alignment.Center
    val focusable = GuestPopupProperties(focusable = true)
    assertEquals(1, tapOutside { GuestPopup(alignment = centre, onDismissRequest = it, properties = focusable) { inside() } }, "Popup")
    val stays = GuestPopupProperties(focusable = true, dismissOnClickOutside = false)
    assertEquals(0, tapOutside { GuestPopup(alignment = centre, onDismissRequest = it, properties = stays) { inside() } }, "Popup that stays")
  }

  /**
   * Back, as a real window gives it: to the scene's navigation event dispatcher, where Compose's `Dialog` and `Popup` listen (the
   * desktop's window turns Escape into it; a test's scene has no window, so an Escape sent to it closes not even a native dialog).
   */
  private fun pressBack(content: @Composable () -> Unit) = runComposeUiTest {
    val back = DirectNavigationEventInput()
    setContent {
      val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
      DisposableEffect(dispatcher) {
        dispatcher.addInput(back)
        onDispose { dispatcher.removeInput(back) }
      }
      CorpusTheme { Box(Modifier.fillMaxSize()) { content() } }
    }
    waitForIdle()
    onNodeWithText("inside").assertExists()
    runOnIdle { back.backCompleted() }
    waitForIdle()
  }

  private fun guestBack(window: @Composable (onDismiss: () -> Unit) -> Unit): Int {
    var dismissed = 0
    val host = guestOnHost { window { dismissed++ } }
    pressBack { host.root.Render(null) }
    host.close()
    return dismissed
  }

  @Test fun backReachesTheGuestUnlessThePropertiesSayNo() {
    var native = 0
    pressBack { Dialog(onDismissRequest = { native++ }) { Text("inside") } }
    assertEquals(1, native, "native Compose, the control")

    val inside: @Composable () -> Unit = { GuestText("inside") }
    assertEquals(1, guestBack { GuestDialog(onDismissRequest = it) { inside() } }, "Dialog")
    assertEquals(
      0,
      guestBack { GuestDialog(onDismissRequest = it, properties = GuestDialogProperties(dismissOnBackPress = false)) { inside() } },
      "Dialog that back does not dismiss",
    )
    assertEquals(1, guestBack { GuestPopup(onDismissRequest = it, properties = GuestPopupProperties(focusable = true)) { inside() } }, "Popup")
    val stays = GuestPopupProperties(focusable = true, dismissOnBackPress = false)
    assertEquals(0, guestBack { GuestPopup(onDismissRequest = it, properties = stays) { inside() } }, "Popup that stays")
  }

  /**
   * `DropdownMenu`'s default `properties` is internal to Compose: a screen that leaves it out sends nothing, and the host leaves it out
   * too. A value the screen writes is always sent, also one whose fields are today's default.
   */
  @Test fun aMenusPropertiesAreSentOnlyWhenTheScreenWritesThem() {
    fun sent(menu: @Composable () -> Unit): Boolean {
      val host = guestOnHost { menu() }
      val wire = host.wire.joinToString("\n")
      host.close()
      return "focusable" in wire
    }
    assertFalse(sent { GuestDropdownMenu(expanded = true, onDismissRequest = {}) { GuestText("inside") } }, "left out")
    val today = GuestPopupProperties(focusable = true)
    assertTrue(sent { GuestDropdownMenu(expanded = true, onDismissRequest = {}, properties = today) { GuestText("inside") } }, "written")
  }

  // -- the dates that cannot be picked -------------------------------------------------------------------------------------

  private fun day(year: Int, month: Int, day: Int): Long = (CivilDate.epochDayOfMonth(year * 12 + month - 1) + day - 1) * CivilDate.MILLIS_PER_DAY

  private fun isWeekday(utcTimeMillis: Long): Boolean = (utcTimeMillis.floorDiv(CivilDate.MILLIS_PER_DAY) + 3).mod(7) < 5

  private inner class Weekdays(private val from: Long = Long.MIN_VALUE) : GuestSelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= from && isWeekday(utcTimeMillis)
    override fun isSelectableYear(year: Int): Boolean = year != 2024
  }

  /** The guest's proxy and the host's real state of one picker. */
  private class Run {
    lateinit var proxy: GuestDatePickerState
    var real: DatePickerState? = null

    /** Every different answer that crossed, in order. */
    val answers = mutableListOf<JsonElement>()
  }

  private fun ComposeUiTest.start(
    run: Run,
    registry: SaveableStateRegistry? = null,
    draw: @Composable (DatePickerState) -> Unit = {},
    make: @Composable () -> GuestDatePickerState,
  ) = fakeHost(
    registry = registry,
    make = {
      make().also { state ->
        run.proxy = state
        state.remote.wire.init["selectableDates"]?.let { if (run.answers.lastOrNull() != it) run.answers += it }
      }
    },
    remoteOf = { it.remote },
    hostOf = { w, r -> PickersRemoteObjects.host(w, r) },
    widget = { s ->
      run.real = s as DatePickerState
      draw(s)
    },
  )

  private fun ComposeUiTest.idle(times: Int = 3) = repeat(times) {
    Snapshot.sendApplyNotifications()
    waitForIdle()
  }

  @Test fun theHostAnswersAsTheGuestAndNeverYesTooEarly() = runComposeUiTest {
    val rule = Weekdays()
    val run = Run()
    mainClock.autoAdvance = false
    start(run) { guestDatePickerState(initialDisplayedMonthMillis = day(2023, 4, 1), yearRange = 1990..2060, selectableDates = rule) }
    val days = (CivilDate.epochDayOfMonth(1990 * 12) until CivilDate.epochDayOfMonth(2061 * 12)).map { it * CivilDate.MILLIS_PER_DAY }
    fun expected(millis: Long) = rule.isSelectableYear(CivilDate.of(millis).year) && rule.isSelectableDate(millis)
    fun yes(millis: Long) = run.real!!.selectableDates.isSelectableDate(millis)
    // The first frame already has the months around the one shown.
    for (millis in day(2022, 5, 1)..day(2024, 3, 31) step CivilDate.MILLIS_PER_DAY) assertEquals(expected(millis), yes(millis), "$millis at once")
    assertFalse(yes(day(1995, 3, 1)), "a Wednesday nobody has answered for yet")
    assertEquals((1990..2060).filter { it != 2024 }, (1980..2070).filter { run.real!!.selectableDates.isSelectableYear(it) }, "the years at once")
    repeat(100) {
      mainClock.advanceTimeByFrame()
      if (it % 10 == 0) assertEquals(emptyList(), days.filter { millis -> yes(millis) && !expected(millis) }, "frame $it: never a wrong yes")
    }
    assertEquals(days.filter(::expected), days.filter(::yes), "all answered")
    assertTrue(run.answers.size in 2..8, "a handful of messages for 852 months: ${run.answers.size}")
  }

  @Test fun aChangedRuleIsTakenAsInCompose() = runComposeUiTest {
    val run = Run()
    var from by mutableIntStateOf(1)
    var native: DatePickerState? = null
    fakeRuleHost(run, { from }) { native = it }
    idle()
    val first = run.real
    fun check() {
      for (d in listOf(day(2023, 4, 3), day(2023, 4, 12), day(2023, 4, 15), day(2023, 4, 28))) {
        assertEquals(native!!.selectableDates.isSelectableDate(d), run.real!!.selectableDates.isSelectableDate(d), "from $from: $d")
      }
    }
    check()
    assertTrue(run.real!!.selectableDates.isSelectableDate(day(2023, 4, 3)))
    from = 10
    idle()
    check()
    assertFalse(run.real!!.selectableDates.isSelectableDate(day(2023, 4, 3)), "the new rule refuses it")
    assertSame(first, run.real, "the state is the one there was")
  }

  private fun ComposeUiTest.fakeRuleHost(run: Run, from: () -> Int, native: (DatePickerState) -> Unit) = start(
    run,
    draw = {
      val start = day(2023, 4, from())
      native(
        rememberDatePickerState(
          initialSelectedDateMillis = day(2023, 4, 20),
          selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= start && isWeekday(utcTimeMillis)
          },
        ),
      )
    },
  ) {
    // Remembered, because this harness reads the state's wire in the scope that makes the rule, which no screen can do.
    val rule = remember(from()) { Weekdays(from = day(2023, 4, from())) }
    guestDatePickerState(initialSelectedDateMillis = day(2023, 4, 20), selectableDates = rule)
  }

  /** Compose's own sample writes `selectableDates = object : SelectableDates { … }` with no `remember`: another instance each composition. */
  @Test fun aRuleThatIsNotRememberedDoesNotRecomposeTheScreenForever() {
    var compositions = 0
    var title by mutableStateOf("one")
    val host = guestOnHost {
      compositions++
      GuestText(title)
      GuestDatePicker(
        state = guestDatePickerState(
          initialDisplayedMonthMillis = day(2023, 4, 1),
          yearRange = 2020..2026,
          selectableDates = object : GuestSelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = isWeekday(utcTimeMillis)
          },
        ),
      )
    }
    var frame = 0L
    fun frames(count: Int) = repeat(count) {
      Snapshot.sendApplyNotifications()
      host.pump(++frame * 16_000_000L)
    }

    // The months of each answer that crossed: one character each.
    fun months() = Regex("""\\*"s\\*":\\*"([^"\\]+)""").findAll(host.wire.joinToString("\n")).map { it.groupValues[1].length }.toList()
    try {
      frames(30)
      assertEquals(1, compositions, "the answers recompose the picker, not the screen")
      assertEquals(7 * 12, months().last(), "every month is answered")
      val before = months().size
      title = "two"
      frames(30)
      assertEquals(2, compositions, "one more for the title")
      // Nothing says the new instance is the same rule: it is asked about the months around the one shown first, and never lends an old yes.
      assertEquals(24, months()[before], "the new instance starts with what it was asked itself")
      assertEquals(7 * 12, months().last())
    } finally {
      host.close()
    }
  }

  /**
   * A screen that recomposes all the time (a clock) with a rule written in the call, whose newest instance refuses a date far from the month
   * shown: an instance never says yes for a month it was not asked about, however many instances came before it.
   */
  @Test fun aNewRuleNeverGivesAnOldRulesYes() = runComposeUiTest {
    var closed by mutableIntStateOf(2100)
    var tick by mutableIntStateOf(0)
    val far = day(2060, 5, 5)
    val run = Run()
    mainClock.autoAdvance = false
    start(run) {
      val until = remember(tick, closed) { closed }
      val rule = remember(tick, closed) {
        object : GuestSelectableDates {
          override fun isSelectableDate(utcTimeMillis: Long): Boolean = CivilDate.of(utcTimeMillis).year < until
        }
      }
      guestDatePickerState(initialDisplayedMonthMillis = day(2023, 4, 1), yearRange = 1990..2070, selectableDates = rule)
    }
    repeat(100) { mainClock.advanceTimeByFrame() }
    assertTrue(run.real!!.selectableDates.isSelectableDate(far), "every month is answered")
    closed = 2050
    repeat(20) {
      tick++
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
      mainClock.advanceTimeByFrame()
      assertFalse(run.real!!.selectableDates.isSelectableDate(far), "tick $it: the rule on screen refuses it")
      assertTrue(run.real!!.selectableDates.isSelectableDate(day(2023, 4, 3)), "tick $it: the month shown is answered at once")
    }
  }

  /** As in Compose, whose calendar reads the rule while it composes: a rule may read state, and is one instance all the while. */
  @Test fun aRuleThatReadsStateIsAskedAgainWhenTheStateChanges() = runComposeUiTest {
    var from by mutableIntStateOf(1)
    var closed by mutableStateOf(false)
    val rule = object : GuestSelectableDates {
      // `closed` is read for one month only, which is asked long after the picker's first composition.
      override fun isSelectableDate(utcTimeMillis: Long): Boolean =
        if (utcTimeMillis < day(1990, 2, 1)) !closed else utcTimeMillis >= day(2023, 4, from)
    }
    val run = Run()
    start(run) { guestDatePickerState(initialDisplayedMonthMillis = day(2023, 4, 1), yearRange = 1990..2030, selectableDates = rule) }
    fun yes(millis: Long) = run.real!!.selectableDates.isSelectableDate(millis)
    idle()
    assertTrue(yes(day(2023, 4, 3)) && yes(day(2023, 4, 12)) && yes(day(1990, 1, 9)))
    from = 10
    idle()
    assertFalse(yes(day(2023, 4, 3)), "refused since the state changed")
    assertTrue(yes(day(2023, 4, 12)) && yes(day(1990, 1, 9)))
    closed = true
    idle()
    assertFalse(yes(day(1990, 1, 9)), "a month asked after the first composition")
  }

  @Test fun theModeCrossesBothWaysAndTheRangeIsRead() = runComposeUiTest {
    val run = Run()
    start(run) { guestDatePickerState(yearRange = 1990..1991, initialDisplayMode = GuestDisplayMode.Input) }
    idle()
    assertEquals(DisplayMode.Input, run.real!!.displayMode)
    assertEquals(1990..1991, run.real!!.yearRange)
    assertEquals(1990..1991, run.proxy.yearRange)
    assertEquals(GuestDisplayMode.Input, run.proxy.displayMode)
    idle()
    run.real!!.displayMode = DisplayMode.Picker
    idle(6)
    assertEquals(GuestDisplayMode.Picker, run.proxy.displayMode, "the user's switch reaches the guest")
    run.proxy.displayMode = GuestDisplayMode.Input
    idle(6)
    assertEquals(DisplayMode.Input, run.real!!.displayMode, "the guest's reaches the host")
  }

  @Test fun aRangeWithoutTodayOpensOnItsNearestMonth() = runComposeUiTest {
    val run = Run()
    start(run, draw = { DatePicker(it) }) { guestDatePickerState(yearRange = 1990..1991) }
    idle()
    assertEquals(day(1991, 12, 1), run.real!!.displayedMonthMillis)
  }

  @Test fun theArgumentsSurviveAProcessDeath() {
    var saved: Map<String, List<Any?>> = emptyMap()
    // One lambda for both processes: `rememberSaveable` finds its value by the place in the code.
    var years = 2020..2025
    val make: @Composable () -> GuestDatePickerState = {
      guestDatePickerState(initialDisplayedMonthMillis = day(years.first, 4, 1), yearRange = years)
    }
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = Run()
      start(run, registry, make = make)
      idle()
      run.real!!.displayedMonthMillis = day(2024, 2, 1)
      run.real!!.displayMode = DisplayMode.Input
      idle()
      mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
      idle()
      saved = registry.performSave()
    }
    runComposeUiTest {
      val run = Run()
      years = 2029..2031
      start(run, SaveableStateRegistry(saved) { true }, make = make)
      idle()
      assertEquals(2020..2025, run.real!!.yearRange)
      assertEquals(day(2024, 2, 1), run.real!!.displayedMonthMillis)
      assertEquals(DisplayMode.Input, run.real!!.displayMode)
    }
  }

  @Test fun theGuestRefusesWhatComposeRefuses() {
    fun refused(make: @Composable () -> Unit) {
      assertFailsWith<IllegalArgumentException> { guestOnHost { make() } }
    }
    refused { guestDatePickerState(initialSelectedDateMillis = day(2023, 4, 1), yearRange = 2024..2025) }
    refused { guestDatePickerState(initialDisplayedMonthMillis = day(2023, 4, 1), yearRange = 2024..2025) }
    refused { guestDateRangePickerState(initialSelectedEndDateMillis = day(2023, 4, 1)) }
    refused { guestDateRangePickerState(initialSelectedStartDateMillis = day(2023, 4, 2), initialSelectedEndDateMillis = day(2023, 4, 1)) }
  }

  /** What no guest of this version sends: each is left out and reported, and none makes a refused date selectable. */
  @Test fun anArgumentTheHostCannotUseIsReportedAndHarmless() {
    val reported = mutableListOf<String>()
    val sink = WireMismatches.sink
    fun host(type: Int, init: String, reports: Int = 1, check: (Any) -> Unit) = runComposeUiTest {
      WireMismatches.reset()
      reported.clear()
      val wire = RemoteObjectWire("d", type, Json.parseToJsonElement(init) as JsonObject, emptyList(), emptyList())
      var real: Any? = null
      setContent { real = PickersRemoteObjects.host(wire) { } }
      idle()
      check(real!!)
      // After the check: an unreadable rule is reported once somebody asks it, which a picker does as it is drawn.
      assertEquals(reports, reported.size, "$init: $reported")
      // A report can reach the log of a release app: the argument's name, never the date or what else stood there.
      val values = Regex("""\d{4,}|Wheel|weekdays|"all"""").findAll(init).map { it.value.trim('"') }.toList()
      assertTrue(values.none { value -> reported.any { value in it } }, "$init: $reported")
    }
    WireMismatches.sink = { reported += it }
    try {
      val monday = day(2023, 4, 3)
      host(1, """{"initialSelectedDateMillis":${day(1800, 1, 1)}}""") { assertEquals(null, (it as DatePickerState).selectedDateMillis) }
      host(1, """{"initialSelectedDateMillis":${Long.MAX_VALUE}}""") { assertEquals(null, (it as DatePickerState).selectedDateMillis) }
      host(1, """{"initialDisplayMode":"Wheel"}""") { assertEquals(DisplayMode.Picker, (it as DatePickerState).displayMode) }
      for (range in listOf("[2030,2029]", "[0,2147483647]", "\"all\"")) {
        host(1, """{"yearRange":$range}""") {
          assertFalse((it as DatePickerState).selectableDates.isSelectableDate(monday), "$range: the guest may have refused the year")
        }
      }
      host(1, """{"selectableDates":{"rule":"weekdays"}}""") { assertFalse((it as DatePickerState).selectableDates.isSelectableDate(monday)) }
      // The start and the end it leaves alone; an end with no start; an end before its start, which keeps the start.
      host(2, """{"initialSelectedStartDateMillis":"x","initialSelectedEndDateMillis":$monday}""", reports = 2) {
        assertEquals(null, (it as DateRangePickerState).selectedEndDateMillis)
      }
      host(2, """{"initialSelectedEndDateMillis":$monday}""") { assertEquals(null, (it as DateRangePickerState).selectedEndDateMillis) }
      host(2, """{"initialSelectedStartDateMillis":$monday,"initialSelectedEndDateMillis":${day(2023, 4, 2)}}""") {
        assertEquals(monday to null, (it as DateRangePickerState).selectedStartDateMillis to it.selectedEndDateMillis)
      }
    } finally {
      WireMismatches.sink = sink
      WireMismatches.reset()
    }
  }
}
