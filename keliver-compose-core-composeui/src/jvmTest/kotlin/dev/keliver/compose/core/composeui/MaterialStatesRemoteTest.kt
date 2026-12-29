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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.TooltipState
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.material3.DrawerValue as GuestDrawerValue
import dev.keliver.compose.material3.SnackbarDuration as GuestSnackbarDuration
import dev.keliver.compose.material3.SnackbarHostState as GuestSnackbarHostState
import dev.keliver.compose.material3.SnackbarResult as GuestSnackbarResult
import dev.keliver.compose.material3.SwipeToDismissBoxValue as GuestSwipeValue
import dev.keliver.compose.material3.TimePickerState as TimePickerStateOfGuest
import dev.keliver.compose.material3.TopAppBarState as TopAppBarStateOfGuest
import dev.keliver.compose.material3.pulltorefresh.rememberPullToRefreshState as guestPullToRefreshState
import dev.keliver.compose.material3.rememberDatePickerState as guestDatePickerState
import dev.keliver.compose.material3.rememberDrawerState as guestDrawerState
import dev.keliver.compose.material3.rememberModalBottomSheetState as guestSheetState
import dev.keliver.compose.material3.rememberSwipeToDismissBoxState as guestSwipeState
import dev.keliver.compose.material3.rememberTimePickerState as guestTimePickerState
import dev.keliver.compose.material3.rememberTooltipState as guestTooltipState
import dev.keliver.compose.material3.rememberTopAppBarState as guestTopAppBarState
import dev.keliver.compose.material3overlays.composeui.GeneratedRemoteObjects as OverlaysRemoteObjects
import dev.keliver.compose.material3pickers.composeui.GeneratedRemoteObjects as PickersRemoteObjects
import dev.keliver.compose.remote.RemoteCommandException
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * MS4-39: Material 3's host-owned state objects, as G2 config (`core.json`'s `remoteObjects`): `SheetState`,
 * `DrawerState`, `SnackbarHostState`, `DatePickerState`, `TimePickerState`, `TopAppBarState`, `TooltipState`,
 * `SwipeToDismissBoxState` and `PullToRefreshState`. Each is driven both ways (the guest's command reaches the
 * host's real state; the host's own move reaches the guest's observed field) and through a process-death restore,
 * on the generated proxy, the generated host registry and [fakeHost]: their widgets come in MS4-18, so a fake
 * plays the renderer (and draws the real Material 3 widget where the state needs one for its anchors).
 */
class MaterialStatesRemoteTest {
  /** The restore of a state whose factory has a restorable argument. */
  private class Restore(
    /** The factory argument the saved state carries the value in, and the value's JSON text. */
    val key: String,
    val valueText: String,
    /** What the guest's field reads before the host's first report (restored from the saved state). */
    val guestField: Any?,
    val hostRestored: (Any) -> Boolean,
  )

  /** One state class: how to make the guest proxy, draw the real state, and drive both ends. */
  private class Case<G : Any>(
    val make: @Composable () -> G,
    val remote: (G) -> RemoteObject,
    val widget: @Composable (Any) -> Unit,
    /** The observed field the screen reads. */
    val field: (G) -> Any?,
    /** Waits for the host to settle into this value first (a sheet that shows itself), or null. */
    val warm: Any? = null,
    /** A move that is the host's own (the user's), and the field value the guest then reads. */
    val hostMove: (Any, CoroutineScope) -> Unit,
    val afterHostMove: Any?,
    /** The guest's command, awaited or not, and what the host then holds and the guest's field then reads. */
    val awaited: Boolean = true,
    val command: suspend (G) -> Unit,
    val hostHasCommand: (Any) -> Boolean,
    val afterCommand: Any?,
    val restore: Restore? = null,
    /** The host's registry: core's, or the optional group's own for a class that moved there (SIZE_OPTIONS step 3). */
    val hostOf: @Composable (RemoteObjectWire, (RemoteReport) -> Unit) -> Any? = { w, r -> GeneratedRemoteObjects.host(w, r) },
  )

  /** A run of one case: the proxy, the real state, and the host's coroutine scope, once composed. */
  private class Run<G : Any> {
    lateinit var proxy: G
    var real: Any? = null
    var scope: CoroutineScope? = null
  }

  private fun ComposeUiTest.idle() {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.until(what: String, done: () -> Boolean) {
    repeat(300) {
      if (done()) return
      idle()
    }
    assertTrue(done(), what)
  }

  private fun <G : Any> ComposeUiTest.start(case: Case<G>, run: Run<G>, registry: SaveableStateRegistry? = null) {
    fakeHost(
      registry = registry,
      make = { case.make().also { run.proxy = it } },
      remoteOf = case.remote,
      hostOf = case.hostOf,
      widget = { s ->
        run.real = s
        run.scope = rememberCoroutineScope()
        case.widget(s)
      },
    )
  }

  /** The guest's command, until the host's real state shows it. */
  private fun <G : Any> ComposeUiTest.commandRoundTrips(case: Case<G>, run: Run<G>) {
    if (case.awaited) {
      val call = GlobalScope.async(Dispatchers.Unconfined) { case.command(run.proxy) }
      until("the command returned") { call.isCompleted }
      call.getCompleted()
      assertTrue(case.remote(run.proxy).wire.commands.isEmpty(), "an acknowledged command left the wire")
    } else {
      GlobalScope.launch(Dispatchers.Unconfined) { case.command(run.proxy) }
    }
    until("the command ran on the host's real state") { case.hostHasCommand(run.real!!) }
    until("and the guest's field follows") { case.field(run.proxy) == case.afterCommand }
  }

  private fun <G : Any> roundTrips(case: Case<G>) = runComposeUiTest {
    val run = Run<G>()
    start(case, run)
    idle()
    // Host to guest: a field is observed from its first read; then the host's own move reaches the guest.
    case.field(run.proxy)
    until("the field is observed") { case.remote(run.proxy).wire.observed.isNotEmpty() }
    case.warm?.let { warm -> until("the host settled into $warm") { case.field(run.proxy) == warm } }
    case.hostMove(run.real!!, run.scope!!)
    until("the host's move reaches the guest") { case.field(run.proxy) == case.afterHostMove }
    // Guest to host.
    commandRoundTrips(case, run)
  }

  private fun <G : Any> restores(case: Case<G>) {
    val restore = case.restore!!
    var saved: Map<String, List<Any?>> = emptyMap()
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = Run<G>()
      start(case, run, registry)
      idle()
      case.warm?.let { warm ->
        case.field(run.proxy)
        until("the host settled into $warm") { case.field(run.proxy) == warm }
      }
      // The screen reads nothing: the host reports the value once the state has been still.
      case.hostMove(run.real!!, run.scope!!)
      idle()
      mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
      until("the value settled into the saved state") { "\"${restore.key}\":${restore.valueText}" in registry.performSave().toString() }
      saved = registry.performSave()
    }
    // A new process: a new guest from what was saved, and a new host state made from its arguments.
    runComposeUiTest {
      val run = Run<G>()
      start(case, run, SaveableStateRegistry(saved) { true })
      assertEquals(restore.guestField, case.field(run.proxy), "the field reads the restored value before the host's first report")
      idle()
      until("the host's state is created on the restored value") { run.real != null && restore.hostRestored(run.real!!) }
    }
  }

  /** A state with no restorable argument: after a process death the guest and the host start afresh, and still work. */
  private fun <G : Any> startsAfreshAfterProcessDeath(case: Case<G>) {
    var saved: Map<String, List<Any?>> = emptyMap()
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = Run<G>()
      start(case, run, registry)
      idle()
      case.field(run.proxy)
      until("the field is observed") { case.remote(run.proxy).wire.observed.isNotEmpty() }
      case.warm?.let { warm -> until("the host settled into $warm") { case.field(run.proxy) == warm } }
      case.hostMove(run.real!!, run.scope!!)
      until("the host's move reaches the guest") { case.field(run.proxy) == case.afterHostMove }
      saved = registry.performSave()
    }
    runComposeUiTest {
      val run = Run<G>()
      start(case, run, SaveableStateRegistry(saved) { true })
      idle()
      case.field(run.proxy)
      until("the new host state is observed") { case.remote(run.proxy).wire.observed.isNotEmpty() }
      case.warm?.let { warm -> until("the new host settled into $warm") { case.field(run.proxy) == warm } }
      commandRoundTrips(case, run)
    }
  }

  private val sheet = Case(
    make = { guestSheetState() },
    hostOf = { w, r -> OverlaysRemoteObjects.host(w, r) },
    remote = { it.remote },
    widget = { s -> ModalBottomSheet(onDismissRequest = {}, sheetState = s as SheetState) { Box(Modifier.fillMaxWidth().height(200.dp)) } },
    field = { it.isVisible },
    // ModalBottomSheet shows itself when it enters the composition.
    warm = true,
    hostMove = { s, scope -> scope.launch { (s as SheetState).hide() } },
    afterHostMove = false,
    command = { it.show() },
    hostHasCommand = { (it as SheetState).isVisible },
    afterCommand = true,
  )

  private val drawer = Case(
    make = { guestDrawerState(GuestDrawerValue.Closed) },
    remote = { it.remote },
    widget = { s ->
      ModalNavigationDrawer(drawerContent = { ModalDrawerSheet { Box(Modifier.size(100.dp)) } }, drawerState = s as DrawerState) { Box(Modifier.fillMaxSize()) }
    },
    field = { it.currentValue },
    hostMove = { s, scope -> scope.launch { (s as DrawerState).open() } },
    afterHostMove = GuestDrawerValue.Open,
    command = { it.close() },
    hostHasCommand = { (it as DrawerState).currentValue == DrawerValue.Closed },
    afterCommand = GuestDrawerValue.Closed,
    restore = Restore("initialValue", "\"Open\"", GuestDrawerValue.Open) { (it as DrawerState).currentValue == DrawerValue.Open },
  )

  private val datePicker = Case(
    make = { guestDatePickerState() },
    hostOf = { w, r -> PickersRemoteObjects.host(w, r) },
    remote = { it.remote },
    widget = { Box(Modifier.size(1.dp)) },
    field = { it.selectedDateMillis },
    hostMove = { s, _ -> (s as DatePickerState).selectedDateMillis = DAY_1 },
    afterHostMove = DAY_1,
    // A settable field crosses as a command that is not awaited.
    awaited = false,
    command = { it.selectedDateMillis = DAY_2 },
    hostHasCommand = { (it as DatePickerState).selectedDateMillis == DAY_2 },
    afterCommand = DAY_2,
    restore = Restore("initialSelectedDateMillis", "$DAY_1", DAY_1) { (it as DatePickerState).selectedDateMillis == DAY_1 },
  )

  private val timePicker = Case(
    make = { guestTimePickerState() },
    hostOf = { w, r -> PickersRemoteObjects.host(w, r) },
    remote = { it.remote },
    widget = { Box(Modifier.size(1.dp)) },
    field = { it.hour },
    hostMove = { s, _ -> (s as TimePickerState).hour = 17 },
    afterHostMove = 17,
    awaited = false,
    command = { it.hour = 9 },
    hostHasCommand = { (it as TimePickerState).hour == 9 },
    afterCommand = 9,
    restore = Restore("initialHour", "17", 17) { (it as TimePickerState).hour == 17 },
  )

  private val topAppBar = Case(
    make = { guestTopAppBarState() },
    remote = { it.remote },
    widget = { Box(Modifier.size(1.dp)) },
    field = { it.heightOffset },
    hostMove = { s, _ -> (s as TopAppBarState).heightOffset = -40f },
    afterHostMove = -40f,
    awaited = false,
    command = { it.heightOffset = -10f },
    hostHasCommand = { (it as TopAppBarState).heightOffset == -10f },
    afterCommand = -10f,
    restore = Restore("initialHeightOffset", "-40.0", -40f) { (it as TopAppBarState).heightOffset == -40f },
  )

  private val tooltip = Case(
    make = { guestTooltipState() },
    hostOf = { w, r -> OverlaysRemoteObjects.host(w, r) },
    remote = { it.remote },
    widget = { Box(Modifier.size(1.dp)) },
    field = { it.isVisible },
    // `show()` suspends on the host while the tooltip is visible, so the host's move is the user's long press.
    hostMove = { s, scope -> scope.launch { (s as TooltipState).show() } },
    afterHostMove = true,
    awaited = false,
    command = { it.dismiss() },
    hostHasCommand = { !(it as TooltipState).isVisible },
    afterCommand = false,
    restore = Restore("initialIsVisible", "true", true) { (it as TooltipState).isVisible },
  )

  private val swipeToDismiss = Case(
    make = { guestSwipeState() },
    remote = { it.remote },
    widget = { s -> SwipeToDismissBox(state = s as SwipeToDismissBoxState, backgroundContent = {}) { Box(Modifier.size(100.dp)) } },
    // The guest's `reset()` (an awaited command with no arguments) after the user's own swipe; `progress` is 1 at rest, so the value is the field.
    field = { it.currentValue },
    hostMove = { s, scope -> scope.launch { (s as SwipeToDismissBoxState).snapTo(SwipeToDismissBoxValue.EndToStart) } },
    afterHostMove = GuestSwipeValue.EndToStart,
    command = { it.reset() },
    hostHasCommand = { (it as SwipeToDismissBoxState).currentValue == SwipeToDismissBoxValue.Settled },
    afterCommand = GuestSwipeValue.Settled,
  )

  /** The enum members: a command argument and a field that cross by name. */
  private val swipeEnum = Case(
    make = { guestSwipeState() },
    remote = { it.remote },
    widget = { s -> SwipeToDismissBox(state = s as SwipeToDismissBoxState, backgroundContent = {}) { Box(Modifier.size(100.dp)) } },
    field = { it.currentValue },
    hostMove = { s, scope -> scope.launch { (s as SwipeToDismissBoxState).snapTo(SwipeToDismissBoxValue.EndToStart) } },
    afterHostMove = GuestSwipeValue.EndToStart,
    command = { it.snapTo(GuestSwipeValue.StartToEnd) },
    hostHasCommand = { (it as SwipeToDismissBoxState).currentValue == SwipeToDismissBoxValue.StartToEnd },
    afterCommand = GuestSwipeValue.StartToEnd,
  )

  private val pullToRefresh = Case(
    make = { guestPullToRefreshState() },
    remote = { it.remote },
    widget = { Box(Modifier.size(1.dp)) },
    field = { it.distanceFraction },
    hostMove = { s, scope -> scope.launch { (s as PullToRefreshState).snapTo(0.4f) } },
    afterHostMove = 0.4f,
    command = { it.animateToThreshold() },
    hostHasCommand = { (it as PullToRefreshState).distanceFraction == 1f },
    afterCommand = 1f,
  )

  @Test fun sheetStateRoundTripsBothWays() = roundTrips(sheet)

  @Test fun drawerStateRoundTripsBothWays() = roundTrips(drawer)

  @Test fun drawerStateIgnoresAndReportsAnUnknownEnumCommand() = runComposeUiTest {
    val run = Run<dev.keliver.compose.material3.DrawerState>()
    val reports = mutableListOf<RemoteReport>()
    fakeHost(
      make = { guestDrawerState(GuestDrawerValue.Closed).also { run.proxy = it } },
      remoteOf = { it.remote },
      onReport = { reports += it },
      widget = { s ->
        run.real = s
        ModalNavigationDrawer(
          drawerContent = { ModalDrawerSheet { Box(Modifier.size(100.dp)) } },
          drawerState = s as DrawerState,
        ) { Box(Modifier.fillMaxSize()) }
      },
    )
    idle()

    val call = GlobalScope.async(Dispatchers.Unconfined) {
      runCatching {
        run.proxy.remote.call(
          9,
          buildJsonObject { put("targetValue", JsonPrimitive("NewerGuestValue")) },
        )
      }
    }
    until("the unknown enum command is reported") { call.isCompleted }

    assertTrue(call.getCompleted().exceptionOrNull() is RemoteCommandException)
    assertEquals(DrawerValue.Closed, (run.real as DrawerState).currentValue, "the unknown command did not change state")
    assertEquals(1, reports.size)
    assertEquals(1, reports.single().failed.size)
    // The decode's own message, not a caught valueOf exception (which the old code also reported).
    assertEquals(
      "unknown enum entry 'NewerGuestValue' for androidx.compose.material3.DrawerValue",
      reports.single().failed.values.single(),
    )
  }

  @Test fun datePickerStateRoundTripsBothWays() = roundTrips(datePicker)

  @Test fun timePickerStateRoundTripsBothWays() = roundTrips(timePicker)

  @Test fun topAppBarStateRoundTripsBothWays() = roundTrips(topAppBar)

  @Test fun tooltipStateRoundTripsBothWays() = roundTrips(tooltip)

  @Test fun swipeToDismissBoxStateRoundTripsBothWays() = roundTrips(swipeToDismiss)

  @Test fun swipeToDismissBoxStateCrossesItsEnumByName() = roundTrips(swipeEnum)

  @Test fun pullToRefreshStateRoundTripsBothWays() = roundTrips(pullToRefresh)

  @Test fun drawerStateRestoresAfterProcessDeath() = restores(drawer)

  @Test fun datePickerStateRestoresAfterProcessDeath() = restores(datePicker)

  @Test fun timePickerStateRestoresAfterProcessDeath() = restores(timePicker)

  /** What a time picker's two ends hold of `is24Hour`, in a locale of 12 hours and one of 24. */
  private fun ComposeUiTest.startHours(run: Run<TimePickerStateOfGuest>, is24Hour: Boolean?, compose: MutableList<Boolean>, registry: SaveableStateRegistry? = null) {
    fakeHost(
      registry = registry,
      make = { guestTimePickerState(10, 30, is24Hour).also { run.proxy = it } },
      remoteOf = { it.remote },
      hostOf = { w, r -> PickersRemoteObjects.host(w, r) },
      widget = { s ->
        run.real = s
        compose += rememberTimePickerState().is24hour
      },
    )
  }

  private fun inLocales(body: (Locale) -> Unit) {
    val before = Locale.getDefault()
    try {
      listOf(Locale.US, Locale.GERMANY).forEach { locale ->
        Locale.setDefault(locale)
        body(locale)
      }
    } finally {
      Locale.setDefault(before)
    }
  }

  /** Design §45.8: sent, it is the host's; left out, nothing is sent and the host's state has Compose's own default, whatever the phone's setting. */
  @Test fun timePickerStateTakesIs24HourOrLeavesItToCompose() {
    val defaults = mutableSetOf<Boolean>()
    inLocales { locale ->
      for (is24Hour in listOf(true, false, null)) {
        runComposeUiTest {
          val run = Run<TimePickerStateOfGuest>()
          val compose = mutableListOf<Boolean>()
          startHours(run, is24Hour, compose)
          // Before the host's first report: what the guest passed, and `false` when it passed nothing.
          assertEquals(is24Hour ?: false, run.proxy.is24hour, "$locale, $is24Hour: the first read")
          assertEquals(is24Hour?.let { JsonPrimitive(it) }, run.proxy.remote.wire.init["is24Hour"], "$locale, $is24Hour: the wire")
          val expected = is24Hour ?: compose.last().also { defaults += it }
          assertEquals(expected, (run.real as TimePickerState).is24hour, "$locale, $is24Hour: the host's state")
          until("$locale, $is24Hour: the guest reads the host's") { run.proxy.is24hour == expected && run.proxy.remote.wire.observed.isNotEmpty() }
          idle()
          assertEquals(expected, (run.real as TimePickerState).is24hour, "$locale, $is24Hour: and it stays")
        }
      }
    }
    assertEquals(setOf(true, false), defaults, "the two locales have different defaults, so the comparison means something")
  }

  /** Compose's own saver keeps `is24hour`: what was passed comes back, whatever the factory says after the restore. */
  @Test fun timePickerStateRestoresIs24Hour() = inLocales { locale ->
    for (is24Hour in listOf(true, false)) {
      var saved: Map<String, List<Any?>> = emptyMap()
      runComposeUiTest {
        val registry = SaveableStateRegistry(null) { true }
        startHours(Run(), is24Hour, mutableListOf(), registry)
        idle()
        mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
        idle()
        saved = registry.performSave()
      }
      runComposeUiTest {
        val run = Run<TimePickerStateOfGuest>()
        startHours(run, null, mutableListOf(), SaveableStateRegistry(saved) { true })
        assertEquals(is24Hour, run.proxy.is24hour, "$locale: the field before the host's first report")
        assertEquals(is24Hour, (run.real as TimePickerState).is24hour, "$locale: the host's new state")
      }
    }
  }

  @Test fun topAppBarStateRestoresAfterProcessDeath() = restores(topAppBar)

  private fun ComposeUiTest.startAppBar(run: Run<TopAppBarStateOfGuest>, registry: SaveableStateRegistry? = null, make: @Composable () -> TopAppBarStateOfGuest) {
    fakeHost(
      registry = registry,
      make = { make().also { run.proxy = it } },
      remoteOf = { it.remote },
      widget = { s -> run.real = s },
    )
  }

  /** Design §45.8: Compose's three arguments in Compose's order, so a call by position means what it means there. */
  @Test fun topAppBarStateTakesItsLimitFirstAsInCompose() {
    val calls = listOf<Triple<String, @Composable () -> TopAppBarStateOfGuest, TopAppBarState>>(
      Triple("nothing", { guestTopAppBarState() }, TopAppBarState(-Float.MAX_VALUE, 0f, 0f)),
      Triple("by position", { guestTopAppBarState(-100f) }, TopAppBarState(-100f, 0f, 0f)),
      Triple("all three", { guestTopAppBarState(-100f, -40f, -8f) }, TopAppBarState(-100f, -40f, -8f)),
      Triple("by name", { guestTopAppBarState(initialHeightOffset = -40f) }, TopAppBarState(-Float.MAX_VALUE, -40f, 0f)),
      Triple("no limit", { guestTopAppBarState(0f, -40f, -8f) }, TopAppBarState(0f, -40f, -8f)),
    )
    for ((name, make, compose) in calls) {
      runComposeUiTest {
        val run = Run<TopAppBarStateOfGuest>()
        startAppBar(run, make = make)
        // Before the host's first report the guest reads what a new state of Compose's has.
        assertEquals(compose.heightOffsetLimit, run.proxy.heightOffsetLimit, "$name: the first read")
        assertEquals(compose.heightOffset, run.proxy.heightOffset, "$name: the first read")
        assertEquals(compose.collapsedFraction, run.proxy.collapsedFraction, 0f, "$name: the first read")
        assertEquals(compose.overlappedFraction, run.proxy.overlappedFraction, 0f, "$name: the first read")
        val real = run.real as TopAppBarState
        assertEquals(listOf(compose.heightOffsetLimit, compose.heightOffset, compose.contentOffset), listOf(real.heightOffsetLimit, real.heightOffset, real.contentOffset), name)
      }
    }
  }

  /** Compose's own saver keeps the limit: what the app bar measured comes back, whatever the factory says after the restore. */
  @Test fun topAppBarStateRestoresItsLimit() {
    var saved: Map<String, List<Any?>> = emptyMap()

    // One call in the source, as a screen's: what is saved is found by the place of the call.
    fun ComposeUiTest.start(run: Run<TopAppBarStateOfGuest>, registry: SaveableStateRegistry, limit: Float) = startAppBar(run, registry) { guestTopAppBarState(limit) }
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = Run<TopAppBarStateOfGuest>()
      start(run, registry, -100f)
      assertEquals(-100f, run.proxy.heightOffsetLimit)
      until("the host has the guest's state") { run.real != null }
      (run.real as TopAppBarState).heightOffsetLimit = -64f
      (run.real as TopAppBarState).heightOffset = -16f
      until("the guest reads the measured limit") { run.proxy.heightOffsetLimit == -64f && run.proxy.heightOffset == -16f }
      saved = registry.performSave()
    }
    runComposeUiTest {
      val run = Run<TopAppBarStateOfGuest>()
      start(run, SaveableStateRegistry(saved) { true }, -Float.MAX_VALUE)
      assertEquals(-64f, run.proxy.heightOffsetLimit, "the field before the host's first report")
      assertEquals(0.25f, run.proxy.collapsedFraction, "computed from the restored fields")
      assertEquals(-64f, (run.real as TopAppBarState).heightOffsetLimit, "the host's new state")
    }
  }

  /** Compose computes both from `currentValue`, so a new state says which it is from its first frame. */
  @Test fun drawerStateIsOpenOrClosedBeforeTheHostsFirstReport() {
    for (value in GuestDrawerValue.entries) {
      runComposeUiTest {
        val run = Run<dev.keliver.compose.material3.DrawerState>()
        fakeHost(make = { guestDrawerState(value).also { run.proxy = it } }, remoteOf = { it.remote }, widget = { s -> run.real = s })
        assertEquals(value == GuestDrawerValue.Open, run.proxy.isOpen, "$value")
        assertEquals(value == GuestDrawerValue.Closed, run.proxy.isClosed, "$value")
      }
    }
  }

  /** A bundle that does not send it, or sends what is no number, has Compose's default; one above zero is kept at zero, or the next scroll throws. */
  @Test fun topAppBarStateKeepsAHostileLimitOut() {
    val limits = listOf(null, "\"NaN\"", "\"x\"", "null", "{}", "1e999", "-1e999").associateWith { -Float.MAX_VALUE } + ("50.0" to 0f)
    for ((sent, limit) in limits) {
      runComposeUiTest {
        val init = Json.parseToJsonElement(if (sent == null) "{}" else """{"initialHeightOffsetLimit":$sent}""") as JsonObject
        var real: TopAppBarState? = null
        setContent { real = GeneratedRemoteObjects.hostTopAppBarState(RemoteObjectWire("a", 12, init, emptyList(), emptyList())) { } }
        waitForIdle()
        assertEquals(limit, real!!.heightOffsetLimit, "$sent")
        real!!.heightOffset = -10f
        assertEquals(if (limit == 0f) 0f else -10f, real!!.heightOffset, 0f, "$sent")
      }
    }
  }

  @Test fun tooltipStateRestoresAfterProcessDeath() = restores(tooltip)

  @Test fun sheetStateStartsAfreshAfterProcessDeath() = startsAfreshAfterProcessDeath(sheet)

  @Test fun swipeToDismissBoxStateStartsAfreshAfterProcessDeath() = startsAfreshAfterProcessDeath(swipeToDismiss)

  @Test fun pullToRefreshStateStartsAfreshAfterProcessDeath() = startsAfreshAfterProcessDeath(pullToRefresh)

  /** The host state of the snackbar: [SnackbarHost] draws it; the real state is made by `remember { SnackbarHostState() }`. */
  private class SnackbarRun {
    lateinit var proxy: dev.keliver.compose.material3.SnackbarHostState
    var real: SnackbarHostState? = null
  }

  private fun ComposeUiTest.startSnackbar(run: SnackbarRun, registry: SaveableStateRegistry? = null) {
    fakeHost(
      registry = registry,
      make = { remember { GuestSnackbarHostState() }.also { run.proxy = it } },
      remoteOf = { it.remote },
      widget = { s ->
        run.real = s as SnackbarHostState
        SnackbarHost(s)
      },
    )
  }

  private fun ComposeUiTest.snackbarResults(run: SnackbarRun) {
    // The action: the user taps it; the awaited command returns the host's `SnackbarResult`, by name.
    val acted = GlobalScope.async(Dispatchers.Unconfined) { run.proxy.showSnackbar("Saved", actionLabel = "Undo") }
    until("the host shows the snackbar") { run.real?.currentSnackbarData?.visuals?.message == "Saved" }
    assertEquals("Undo", run.real!!.currentSnackbarData!!.visuals.actionLabel)
    run.real!!.currentSnackbarData!!.performAction()
    until("the action returned") { acted.isCompleted }
    assertEquals(GuestSnackbarResult.ActionPerformed, acted.getCompleted())
    // Dismissed by the host.
    val dismissed = GlobalScope.async(Dispatchers.Unconfined) { run.proxy.showSnackbar("Gone") }
    until("the host shows the second snackbar") { run.real?.currentSnackbarData?.visuals?.message == "Gone" }
    run.real!!.currentSnackbarData!!.dismiss()
    until("the dismissal returned") { dismissed.isCompleted }
    assertEquals(GuestSnackbarResult.Dismissed, dismissed.getCompleted())
    // Timed out: Compose's own duration, on the host's clock.
    val timedOut = GlobalScope.async(Dispatchers.Unconfined) { run.proxy.showSnackbar("Later") }
    until("the host shows the third snackbar") { run.real?.currentSnackbarData?.visuals?.message == "Later" }
    mainClock.advanceTimeBy(20_000)
    until("the timeout returned") { timedOut.isCompleted }
    assertEquals(GuestSnackbarResult.Dismissed, timedOut.getCompleted())
    assertNotNull(run.real)
  }

  @Test fun snackbarHostStateShowsAndReturnsTheResultByName() = runComposeUiTest {
    val run = SnackbarRun()
    startSnackbar(run)
    idle()
    snackbarResults(run)
  }

  /**
   * Design §45.8: `showSnackbar(duration = …)` crosses by name and the host's real call gets it (on the test clock: Short is 4 s,
   * Long 10 s); a call with no duration gets Compose's own default (an action: Indefinite, so it stays).
   */
  @Test fun snackbarDurationCrossesAndTheDefaultIsComposes() = runComposeUiTest {
    val run = SnackbarRun()
    startSnackbar(run)
    idle()
    fun shown() = run.real?.currentSnackbarData?.visuals?.message
    val long = GlobalScope.async(Dispatchers.Unconfined) { run.proxy.showSnackbar("Long", withDismissAction = true, duration = GuestSnackbarDuration.Long) }
    until("the host shows the long snackbar") { shown() == "Long" }
    mainClock.advanceTimeBy(6_000) // past Short's 4 s
    assertEquals("Long", shown(), "a Long snackbar is still showing after Short's 4 s")
    mainClock.advanceTimeBy(6_000) // past Long's 10 s
    until("the long snackbar timed out") { long.isCompleted }
    assertEquals(GuestSnackbarResult.Dismissed, long.getCompleted())

    val kept = GlobalScope.async(Dispatchers.Unconfined) { run.proxy.showSnackbar("Kept", actionLabel = "Undo") }
    until("the host shows the snackbar with an action") { shown() == "Kept" }
    mainClock.advanceTimeBy(60_000)
    assertEquals("Kept", shown(), "an action with no duration given is Indefinite, as Compose's default")
    assertTrue(!kept.isCompleted)
    run.real!!.currentSnackbarData!!.performAction()
    until("the action returned") { kept.isCompleted }

    val short = GlobalScope.async(Dispatchers.Unconfined) { run.proxy.showSnackbar("Short", withDismissAction = true, duration = GuestSnackbarDuration.Short) }
    until("the host shows the short snackbar") { shown() == "Short" }
    mainClock.advanceTimeBy(6_000)
    until("the short snackbar timed out") { short.isCompleted }
  }

  @Test fun snackbarHostStateStartsAfreshAfterProcessDeath() {
    var saved: Map<String, List<Any?>> = emptyMap()
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = SnackbarRun()
      startSnackbar(run, registry)
      idle()
      snackbarResults(run)
      saved = registry.performSave()
    }
    // A new process: the queue was the old host's, so nothing is waiting; a new snackbar works.
    runComposeUiTest {
      val run = SnackbarRun()
      startSnackbar(run, SaveableStateRegistry(saved) { true })
      idle()
      until("the host state is made") { run.real != null }
      assertEquals(null, run.real!!.currentSnackbarData, "no snackbar survived the process")
      snackbarResults(run)
    }
  }

  companion object {
    /** Midnight UTC of two days (Compose's date picker keeps only whole days). */
    const val DAY_1 = 1_700_006_400_000L
    const val DAY_2 = 1_700_092_800_000L
  }
}
