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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, ExperimentalKeliverNavApi::class, KeliverFrameWidgetApi::class, ExperimentalKeliverBackApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DismissibleDrawerSheet
import androidx.compose.material3.DismissibleNavigationDrawer
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SearchBar
import androidx.compose.material3.Text
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.keliver.compose.BackHandler as GuestBackHandler
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverOwnBackDispatcher
import dev.keliver.compose.core.compose.ExtraRetained
import dev.keliver.compose.core.compose.ExtraRetainedEntry
import dev.keliver.compose.material3.AlertDialog as GuestAlertDialog
import dev.keliver.compose.material3.BasicAlertDialog as GuestBasicAlertDialog
import dev.keliver.compose.material3.DatePickerDialog as GuestDatePickerDialog
import dev.keliver.compose.material3.DismissibleDrawerSheet as GuestDismissibleDrawerSheet
import dev.keliver.compose.material3.DismissibleNavigationDrawer as GuestDismissibleNavigationDrawer
import dev.keliver.compose.material3.DockedSearchBar as GuestDockedSearchBar
import dev.keliver.compose.material3.DrawerValue as GuestDrawerValue
import dev.keliver.compose.material3.DropdownMenu as GuestDropdownMenu
import dev.keliver.compose.material3.ExposedDropdownMenuBox as GuestExposedDropdownMenuBox
import dev.keliver.compose.material3.ModalBottomSheet as GuestModalBottomSheet
import dev.keliver.compose.material3.ModalDrawerSheet as GuestModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer as GuestModalNavigationDrawer
import dev.keliver.compose.material3.SearchBar as GuestSearchBar
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.TimePickerDialog as GuestTimePickerDialog
import dev.keliver.compose.material3.rememberDrawerState as guestRememberDrawerState
import dev.keliver.compose.material3.rememberModalBottomSheetState as guestRememberModalBottomSheetState
import dev.keliver.compose.ui.window.Dialog as GuestDialog
import dev.keliver.compose.ui.window.DialogProperties as GuestDialogProperties
import dev.keliver.compose.ui.window.Popup as GuestPopup
import dev.keliver.compose.ui.window.PopupProperties as GuestPopupProperties
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavHostFrame
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalContentShown
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * U86: back inside a window, against native Compose: the newest enabled `BackHandler` inside the window has it first, then the window's own
 * `onDismissRequest`, and never the screen below while the window is open. The presses go to the scene's navigation event dispatcher, where
 * Compose's own windows listen off Android; on Android a dialog has a dispatcher of its own, which only a device shows.
 */
class WindowBackTest {
  /** One window on both sides; the content is in the slot the guest's and the native function share. */
  private class Case(
    val name: String,
    val native: @Composable (onDismiss: () -> Unit, content: @Composable () -> Unit) -> Unit,
    val guest: @Composable (onDismiss: () -> Unit, content: @Composable () -> Unit) -> Unit,
    val expected: List<String> = listOf("inner", "outer", "dismiss", "screen"),
  )

  private val cases = listOf(
    Case("Dialog", { d, c -> Dialog(d, DialogProperties()) { c() } }, { d, c -> GuestDialog(d) { c() } }),
    Case(
      "Popup",
      { d, c -> Popup(onDismissRequest = d, properties = PopupProperties(focusable = true)) { c() } },
      { d, c -> GuestPopup(onDismissRequest = d, properties = GuestPopupProperties(focusable = true)) { c() } },
    ),
    Case("AlertDialog", { d, c -> AlertDialog(d, confirmButton = {}, text = c) }, { d, c -> GuestAlertDialog(d, confirmButton = {}, text = c) }),
    Case("BasicAlertDialog", { d, c -> BasicAlertDialog(d) { c() } }, { d, c -> GuestBasicAlertDialog(d) { c() } }),
    Case("ModalBottomSheet", { d, c -> ModalBottomSheet(d) { c() } }, { d, c -> GuestModalBottomSheet(d) { c() } }),
    Case("DropdownMenu", { d, c -> DropdownMenu(true, d) { c() } }, { d, c -> GuestDropdownMenu(true, d) { c() } }),
    // The box around the menu has a `BackHandler(enabled = expanded) { onExpandedChange(false) }` of its own, newer than everything in the
    // menu: in Compose back closes the menu first, whatever is in it. The box is the real one on the host, so the guest's is the same.
    Case(
      "ExposedDropdownMenu",
      { d, c -> ExposedDropdownMenuBox(true, { d() }) { ExposedDropdownMenu(true, d, matchAnchorWidth = false) { c() } } },
      { d, c -> GuestExposedDropdownMenuBox(true, { d() }) { ExposedDropdownMenu(true, d, matchAnchorWidth = false) { c() } } },
      expected = listOf("dismiss", "screen", "screen", "screen"),
    ),
    Case("DatePickerDialog", { d, c -> DatePickerDialog(d, {}) { c() } }, { d, c -> GuestDatePickerDialog(d, {}) { c() } }),
    Case("TimePickerDialog", { d, c -> TimePickerDialog(d, {}, {}) { c() } }, { d, c -> GuestTimePickerDialog(d, {}, {}) { c() } }),
  )

  @Composable
  private fun NativeBack(enabled: Boolean = true, onBack: () -> Unit) =
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = enabled, onBackCompleted = onBack)

  /** [count] presses on [content], and [after] each of them. [shown] runs before them, once the content is on screen. */
  private fun press(count: Int, after: ComposeUiTest.() -> Unit, shown: (() -> Unit)? = null, content: @Composable () -> Unit) = runComposeUiTest {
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
    after()
    if (shown != null) {
      runOnIdle(shown)
      waitForIdle()
      after()
    }
    onNodeWithText("inside").assertExists()
    repeat(count) {
      runOnIdle { back.backCompleted() }
      waitForIdle()
      after()
    }
  }

  /** The screen's dispatcher: the guest's handlers outside a window, behind ONE handler of the host's, as Treehouse's bridge has them. */
  private class ScreenBack : OnBackPressedDispatcher {
    val callbacks = mutableListOf<OnBackPressedCallback>()

    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
      callbacks += onBackPressedCallback
      return object : Cancellable {
        override fun cancel() {
          callbacks -= onBackPressedCallback
        }
      }
    }

    fun press() {
      callbacks.lastOrNull { it.isEnabled }?.handleOnBackPressed()
    }
  }

  private fun nativeLog(count: Int, shown: (() -> Unit)? = null, screen: @Composable (MutableList<String>) -> Unit): List<String> {
    val log = mutableListOf<String>()
    press(count, {}, shown) {
      NativeBack { log += "screen" }
      screen(log)
    }
    return log
  }

  /** A host's own back on the dispatcher the platform's handlers are on, as Android's activity has it: the newest enabled one takes a press. */
  private class PlatformBack : HostBackDispatcher {
    lateinit var dispatcher: NavigationEventDispatcher

    /** The presses that went to a callback added here. */
    var taken = 0
      private set

    override fun onBackPressed() = error("no press is passed on in these tests")

    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
      val handler = object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, isBackEnabled = true) {
        override fun onBackCompleted() {
          taken++
          onBackPressedCallback.handleOnBackPressed()
        }
      }
      dispatcher.addHandler(handler)
      return object : Cancellable {
        override fun cancel() = handler.remove()
      }
    }
  }

  /** [late]: what the guest composes after a press does not reach the host before the next one. [covered]: something else is on show over it. */
  private fun guestLog(
    count: Int,
    late: Boolean = false,
    hostBack: HostBackDispatcher? = null,
    covered: () -> Boolean = { false },
    shown: (() -> Unit)? = null,
    screen: @Composable (MutableList<String>) -> Unit,
  ): List<String> {
    val log = mutableListOf<String>()
    val screenBack = ScreenBack()
    val host = guestOnHost(backDispatcher = screenBack) {
      GuestBackHandler { log += "screen" }
      screen(log)
    }
    fun sync() = repeat(4) {
      Snapshot.sendApplyNotifications()
      host.pump()
    }
    var first = true
    press(
      count,
      {
        if (first || !late) {
          repeat(2) {
            sync()
            waitForIdle()
          }
        } else {
          Snapshot.sendApplyNotifications()
          host.takeBatch() // composed by the guest, never applied by the host
        }
        first = false
      },
      shown,
    ) {
      NativeBack { screenBack.press() }
      if (hostBack is PlatformBack) hostBack.dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
      CompositionLocalProvider(
        LocalHostBackDispatcher provides hostBack,
        LocalRevealBackDispatcher provides hostBack,
        LocalContentShown provides !covered(),
      ) { host.root.Render(null) }
    }
    host.close()
    return log
  }

  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun NativeInside(log: MutableList<String>) {
    var outer by remember { mutableStateOf(true) }
    var inner by remember { mutableStateOf(true) }
    NativeBack(outer) {
      log += "outer"
      outer = false
    }
    Text("inside")
    NativeBack(inner) {
      log += "inner"
      inner = false
    }
  }

  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun GuestInside(log: MutableList<String>) {
    var outer by remember { mutableStateOf(true) }
    var inner by remember { mutableStateOf(true) }
    GuestBackHandler(outer) {
      log += "outer"
      outer = false
    }
    GuestText("inside")
    GuestBackHandler(inner) {
      log += "inner"
      inner = false
    }
  }

  private fun native(case: Case, count: Int = 4) = nativeLog(count) { log ->
    var open by remember { mutableStateOf(true) }
    if (open) {
      case.native({
        log += "dismiss"
        open = false
      }) { NativeInside(log) }
    }
  }

  private fun guest(case: Case, count: Int = 4) = guestLog(count) { log ->
    var open by remember { mutableStateOf(true) }
    if (open) {
      case.guest({
        log += "dismiss"
        open = false
      }) { GuestInside(log) }
    }
  }

  @Test fun theHandlersInsideThenTheWindowThenTheScreen() {
    for (case in cases) {
      val native = native(case)
      assertEquals(case.expected, native, "${case.name}: native Compose, the control")
      assertEquals(native, guest(case), case.name)
    }
  }

  /** A window back does not dismiss: its handlers have it, and then nobody does (the screen is behind the window). */
  @Test fun aWindowBackDoesNotDismissStillHasItsHandlers() {
    val stays = listOf(
      Case(
        "Dialog",
        { d, c -> Dialog(d, DialogProperties(dismissOnBackPress = false)) { c() } },
        { d, c -> GuestDialog(d, GuestDialogProperties(dismissOnBackPress = false)) { c() } },
      ),
      // Not focusable, as a Popup is by default: it takes no back of its own.
      Case("Popup", { d, c -> Popup(onDismissRequest = d) { c() } }, { d, c -> GuestPopup(onDismissRequest = d) { c() } }),
    )
    for (case in stays) {
      val native = native(case)
      assertEquals(listOf("inner", "outer"), native.take(2), "${case.name}: native Compose, the control")
      assertEquals(false, "dismiss" in native, "${case.name}: native Compose, the control")
      assertEquals(native, guest(case), case.name)
    }
  }

  /** Nested dialogs: back is the top one's alone, its handlers and its dismissal, before the one under it. */
  @Test fun aDialogInADialog() {
    val native = nativeLog(5) { log ->
      var first by remember { mutableStateOf(true) }
      var second by remember { mutableStateOf(true) }
      if (first) {
        Dialog(
          {
            log += "first dismissed"
            first = false
          },
          DialogProperties(),
        ) {
          var on by remember { mutableStateOf(true) }
          NativeBack(on) {
            log += "in the first"
            on = false
          }
          Text("inside")
          if (second) {
            Dialog(
              {
                log += "second dismissed"
                second = false
              },
              DialogProperties(),
            ) {
              var top by remember { mutableStateOf(true) }
              NativeBack(top) {
                log += "in the second"
                top = false
              }
              Text("on top")
            }
          }
        }
      }
    }
    assertEquals(listOf("in the second", "second dismissed", "in the first", "first dismissed", "screen"), native, "native Compose, the control")
    val guest = guestLog(5) { log ->
      var first by remember { mutableStateOf(true) }
      var second by remember { mutableStateOf(true) }
      if (first) {
        GuestDialog({
          log += "first dismissed"
          first = false
        }) {
          var on by remember { mutableStateOf(true) }
          GuestBackHandler(on) {
            log += "in the first"
            on = false
          }
          GuestText("inside")
          if (second) {
            GuestDialog({
              log += "second dismissed"
              second = false
            }) {
              var top by remember { mutableStateOf(true) }
              GuestBackHandler(top) {
                log += "in the second"
                top = false
              }
              GuestText("on top")
            }
          }
        }
      }
    }
    assertEquals(native, guest)
  }

  // -- Material's other widgets with a back handler of their own -------------------------------------------------------------

  /** Two presses: the first closes the widget, the second is the screen's. The log has what the screen reads of its state, too. */
  private fun closesOnce(name: String, expected: List<String>, native: @Composable (MutableList<String>) -> Unit, guest: @Composable (MutableList<String>) -> Unit) {
    val control = nativeLog(2, screen = native)
    assertEquals(expected, control, "$name: native Compose, the control")
    assertEquals(control, guestLog(2, screen = guest), name)
  }

  /**
   * The handler is in the SHEET and closes the sheet's state, which must be the drawer's (design §32.1): with a state for each, the first
   * back closed what nobody saw and the second left the screen under an open drawer.
   */
  @Test fun backClosesAModalDrawerThenLeavesTheScreen() = closesOnce(
    "ModalNavigationDrawer",
    listOf("closed false", "closed true", "screen"),
    { log ->
      val drawer = rememberDrawerState(DrawerValue.Open)
      LaunchedEffect(drawer.isClosed) { log += "closed ${drawer.isClosed}" }
      ModalNavigationDrawer(drawerState = drawer, drawerContent = { ModalDrawerSheet(drawer) { Text("inside") } }) { Text("page") }
    },
    { log ->
      val drawer = guestRememberDrawerState(GuestDrawerValue.Open)
      LaunchedEffect(drawer.isClosed) { log += "closed ${drawer.isClosed}" }
      GuestModalNavigationDrawer(drawerState = drawer, drawerContent = { GuestModalDrawerSheet(drawer) { GuestText("inside") } }) { GuestText("page") }
    },
  )

  @Test fun backClosesADismissibleDrawerThenLeavesTheScreen() = closesOnce(
    "DismissibleNavigationDrawer",
    listOf("closed false", "closed true", "screen"),
    { log ->
      val drawer = rememberDrawerState(DrawerValue.Open)
      LaunchedEffect(drawer.isClosed) { log += "closed ${drawer.isClosed}" }
      DismissibleNavigationDrawer(drawerState = drawer, drawerContent = { DismissibleDrawerSheet(drawer) { Text("inside") } }) { Text("page") }
    },
    { log ->
      val drawer = guestRememberDrawerState(GuestDrawerValue.Open)
      LaunchedEffect(drawer.isClosed) { log += "closed ${drawer.isClosed}" }
      GuestDismissibleNavigationDrawer(drawerState = drawer, drawerContent = { GuestDismissibleDrawerSheet(drawer) { GuestText("inside") } }) { GuestText("page") }
    },
  )

  /** Opened by the screen (a menu button), as an app does: the sheet follows, and back closes it. */
  @Test fun backClosesADrawerTheScreenOpened() = closesOnce(
    "ModalNavigationDrawer, opened by the screen",
    listOf("closed false", "closed true", "screen"),
    { log ->
      val drawer = rememberDrawerState(DrawerValue.Closed)
      val closed = drawer.isClosed
      LaunchedEffect(Unit) { drawer.open() }
      LaunchedEffect(closed) { if (!closed || log.isNotEmpty()) log += "closed $closed" }
      ModalNavigationDrawer(drawerState = drawer, drawerContent = { ModalDrawerSheet(drawer) { Text("inside") } }) { Text("page") }
    },
    { log ->
      val drawer = guestRememberDrawerState(GuestDrawerValue.Closed)
      val closed = drawer.isClosed
      LaunchedEffect(Unit) { drawer.open() }
      LaunchedEffect(closed) { if (!closed || log.isNotEmpty()) log += "closed $closed" }
      GuestModalNavigationDrawer(drawerState = drawer, drawerContent = { GuestModalDrawerSheet(drawer) { GuestText("inside") } }) { GuestText("page") }
    },
  )

  // -- a `BackHandler` of the app's in the content of such a widget is newer than the widget's own, so it goes first (KNOWN_BUGS U90) --

  /** Four presses with the two handlers of [NativeInside] in the widget's content; the widget says when its own back has closed it. */
  private fun handlersInside(
    name: String,
    open: Boolean,
    expected: List<String>,
    native: @Composable (open: Boolean, log: (String) -> Unit, content: @Composable () -> Unit) -> Unit,
    guest: @Composable (open: Boolean, log: (String) -> Unit, content: @Composable () -> Unit) -> Unit,
    openLater: Boolean = false,
  ) {
    fun run(presses: (shown: (() -> Unit)?, opened: State<Boolean>) -> List<String>): List<String> {
      val opened = mutableStateOf(open)
      return presses(if (openLater) ({ opened.value = true }) else null, opened)
    }
    val control = run { shown, opened -> nativeLog(4, shown) { log -> native(opened.value, { log += it }) { NativeInside(log) } } }
    assertEquals(expected, control, "$name: native Compose, the control")
    assertEquals(control, run { shown, opened -> guestLog(4, shown = shown) { log -> guest(opened.value, { log += it }) { GuestInside(log) } } }, name)
  }

  @Composable
  private fun NativeModalDrawer(open: Boolean, log: (String) -> Unit, content: @Composable () -> Unit) {
    val drawer = rememberDrawerState(if (open) DrawerValue.Open else DrawerValue.Closed)
    var was by remember { mutableStateOf(false) }
    val say by rememberUpdatedState(log)
    LaunchedEffect(drawer.isOpen) {
      if (was && !drawer.isOpen) say("closed")
      was = drawer.isOpen
    }
    ModalNavigationDrawer(drawerState = drawer, drawerContent = { ModalDrawerSheet(drawer) { content() } }) { Text("page") }
  }

  @Composable
  private fun GuestModalDrawer(open: Boolean, log: (String) -> Unit, content: @Composable () -> Unit) {
    val drawer = guestRememberDrawerState(if (open) GuestDrawerValue.Open else GuestDrawerValue.Closed)
    // Not `open`: the guest reads `isOpen` as false until the host's first report.
    var was by remember { mutableStateOf(false) }
    val say by rememberUpdatedState(log)
    LaunchedEffect(drawer.isOpen) {
      if (was && !drawer.isOpen) say("closed")
      was = drawer.isOpen
    }
    GuestModalNavigationDrawer(drawerState = drawer, drawerContent = { GuestModalDrawerSheet(drawer) { content() } }) { GuestText("page") }
  }

  @Test fun handlersInsideAModalDrawersSheet() = handlersInside(
    "ModalDrawerSheet",
    open = true,
    listOf("inner", "outer", "closed", "screen"),
    { open, log, content -> NativeModalDrawer(open, log, content) },
    { open, log, content -> GuestModalDrawer(open, log, content) },
  )

  /** A closed drawer's sheet is composed all the same, so in Compose its handlers take back from the screen. */
  @Test fun handlersInsideAClosedDrawersSheet() = handlersInside(
    "ModalDrawerSheet, closed",
    open = false,
    listOf("inner", "outer", "screen", "screen"),
    { open, log, content -> NativeModalDrawer(open, log, content) },
    { open, log, content -> GuestModalDrawer(open, log, content) },
  )

  @Test fun handlersInsideADismissibleDrawersSheet() = handlersInside(
    "DismissibleDrawerSheet",
    open = true,
    listOf("inner", "outer", "closed", "screen"),
    { _, log, content ->
      val drawer = rememberDrawerState(DrawerValue.Open)
      LaunchedEffect(drawer.isClosed) { if (drawer.isClosed) log("closed") }
      DismissibleNavigationDrawer(drawerState = drawer, drawerContent = { DismissibleDrawerSheet(drawer) { content() } }) { Text("page") }
    },
    { _, log, content ->
      val drawer = guestRememberDrawerState(GuestDrawerValue.Open)
      LaunchedEffect(drawer.isClosed) { if (drawer.isClosed) log("closed") }
      GuestDismissibleNavigationDrawer(drawerState = drawer, drawerContent = { GuestDismissibleDrawerSheet(drawer) { content() } }) { GuestText("page") }
    },
  )

  @Test fun handlersInsideASearchBar() {
    handlersInsideASearchBar("SearchBar", open = true, listOf("inner", "outer", "collapsed", "screen"))
    handlersInsideASearchBar("SearchBar, opened by the screen", open = false, listOf("inner", "outer", "collapsed", "screen"))
  }

  /** [open]: from the start; otherwise the screen opens it once it is there, as a tap in the field does. */
  private fun handlersInsideASearchBar(name: String, open: Boolean, expected: List<String>) = handlersInside(
    name,
    open,
    expected,
    { open, log, content ->
      var expanded by remember { mutableStateOf(open) }
      LaunchedEffect(open) { if (open) expanded = true }
      SearchBar(
        inputField = { Text("query") },
        expanded = expanded,
        onExpandedChange = {
          log("collapsed")
          expanded = it
        },
      ) { content() }
    },
    { open, log, content ->
      var expanded by remember { mutableStateOf(open) }
      LaunchedEffect(open) { if (open) expanded = true }
      GuestSearchBar(
        inputField = { GuestText("query") },
        expanded = expanded,
        onExpandedChange = {
          log("collapsed")
          expanded = it
        },
      ) { content() }
    },
    openLater = !open,
  )

  /**
   * A docked bar's own handler comes after its content in Material's source. So a handler in the content is newer only if the bar was there,
   * collapsed, before it was opened; in one that is expanded from its first composition the bar's own is.
   */
  @Test fun handlersInsideADockedSearchBar() {
    handlersInsideADockedSearchBar("DockedSearchBar", open = true, listOf("collapsed", "screen", "screen", "screen"))
    handlersInsideADockedSearchBar("DockedSearchBar, opened by the screen", open = false, listOf("inner", "outer", "collapsed", "screen"))
  }

  private fun handlersInsideADockedSearchBar(name: String, open: Boolean, expected: List<String>) = handlersInside(
    name,
    open,
    expected,
    { open, log, content ->
      var expanded by remember { mutableStateOf(open) }
      LaunchedEffect(open) { if (open) expanded = true }
      DockedSearchBar(
        inputField = { Text("query") },
        expanded = expanded,
        onExpandedChange = {
          log("collapsed")
          expanded = it
        },
      ) { content() }
    },
    { open, log, content ->
      var expanded by remember { mutableStateOf(open) }
      LaunchedEffect(open) { if (open) expanded = true }
      GuestDockedSearchBar(
        inputField = { GuestText("query") },
        expanded = expanded,
        onExpandedChange = {
          log("collapsed")
          expanded = it
        },
      ) { content() }
    },
    openLater = !open,
  )

  /** Compose does not compose a collapsed search bar's content; the guest does, and its handlers take nothing from the screen. */
  @Test fun aCollapsedSearchBarsHandlersTakeNothing() {
    val log = guestLog(1) { log ->
      GuestText("inside")
      GuestSearchBar(inputField = { GuestText("query") }, expanded = false, onExpandedChange = {}) { GuestBackHandler { log += "in the bar" } }
      GuestDockedSearchBar(inputField = { GuestText("query") }, expanded = false, onExpandedChange = {}) { GuestBackHandler { log += "in the bar" } }
    }
    assertEquals(listOf("screen"), log)
  }

  /** The second of two quick presses finds the handler gone: it is the widget's own, as natively. */
  @Test fun theSecondOfTwoQuickPressesClosesTheDrawerOrTheSearchBar() {
    val bar = guestLog(2, late = true) { log ->
      var on by remember { mutableStateOf(true) }
      GuestSearchBar(inputField = { GuestText("query") }, expanded = true, onExpandedChange = { log += "expanded $it" }) {
        GuestText("inside")
        GuestBackHandler(on) {
          log += "inner"
          on = false
        }
      }
    }
    assertEquals(listOf("inner", "expanded false"), bar)
    var commands = 0
    val drawer = guestLog(2, late = true) { log ->
      val state = guestRememberDrawerState(GuestDrawerValue.Open)
      var on by remember { mutableStateOf(true) }
      GuestModalNavigationDrawer(
        drawerState = state,
        drawerContent = {
          GuestModalDrawerSheet(state) {
            commands = state.wire.commands.size
            GuestText("inside")
            GuestBackHandler(on) {
              log += "inner"
              on = false
            }
          }
        },
      ) { GuestText("page") }
    }
    assertEquals(listOf("inner"), drawer)
    assertEquals(1, commands, "the drawer is told to close")
  }

  @Test fun backClosesASheetAndItsStateSaysSo() = closesOnce(
    "ModalBottomSheet",
    listOf("visible true", "dismiss", "visible false", "screen"),
    { log ->
      val sheet = rememberModalBottomSheetState()
      var open by remember { mutableStateOf(true) }
      LaunchedEffect(sheet.isVisible) { if (sheet.isVisible || !open) log += "visible ${sheet.isVisible}" }
      if (open) {
        ModalBottomSheet(
          onDismissRequest = {
            log += "dismiss"
            open = false
          },
          sheetState = sheet,
        ) { Text("inside") }
      }
    },
    { log ->
      val sheet = guestRememberModalBottomSheetState()
      var open by remember { mutableStateOf(true) }
      LaunchedEffect(sheet.isVisible) { if (sheet.isVisible || !open) log += "visible ${sheet.isVisible}" }
      if (open) {
        GuestModalBottomSheet(
          onDismissRequest = {
            log += "dismiss"
            open = false
          },
          sheetState = sheet,
        ) { GuestText("inside") }
      }
    },
  )

  @Test fun backClosesASearchBarThenLeavesTheScreen() = closesOnce(
    "SearchBar",
    listOf("expanded false", "screen"),
    { log ->
      var expanded by remember { mutableStateOf(true) }
      SearchBar(
        inputField = { Text("query") },
        expanded = expanded,
        onExpandedChange = {
          log += "expanded $it"
          expanded = it
        },
      ) { Text("inside") }
    },
    { log ->
      var expanded by remember { mutableStateOf(true) }
      GuestSearchBar(
        inputField = { GuestText("query") },
        expanded = expanded,
        onExpandedChange = {
          log += "expanded $it"
          expanded = it
        },
      ) { GuestText("inside") }
    },
  )

  @Test fun backClosesADockedSearchBarThenLeavesTheScreen() = closesOnce(
    "DockedSearchBar",
    listOf("expanded false", "screen"),
    { log ->
      var expanded by remember { mutableStateOf(true) }
      DockedSearchBar(
        inputField = { Text("query") },
        expanded = expanded,
        onExpandedChange = {
          log += "expanded $it"
          expanded = it
        },
      ) { Text("inside") }
    },
    { log ->
      var expanded by remember { mutableStateOf(true) }
      GuestDockedSearchBar(
        inputField = { GuestText("query") },
        expanded = expanded,
        onExpandedChange = {
          log += "expanded $it"
          expanded = it
        },
      ) { GuestText("inside") }
    },
  )

  /** A closed menu's content is composed by the guest, not by the host: its handlers take nothing from the screen. */
  @Test fun aClosedMenusHandlerTakesNothing() {
    val log = guestLog(1) { log ->
      GuestText("inside")
      GuestDropdownMenu(expanded = false, onDismissRequest = { log += "dismiss" }) { GuestBackHandler { log += "in the menu" } }
    }
    assertEquals(listOf("screen"), log)
  }

  /** The second of two quick presses finds the handler gone: it is the window's own, as natively, and nobody's if back does not dismiss. */
  @Test fun theSecondOfTwoQuickPressesIsTheWindowsOwn() {
    fun quick(properties: GuestDialogProperties) = guestLog(2, late = true) { log ->
      var on by remember { mutableStateOf(true) }
      GuestDialog({ log += "dismiss" }, properties) {
        GuestText("inside")
        GuestBackHandler(on) {
          log += "inner"
          on = false
        }
      }
    }
    assertEquals(listOf("inner", "dismiss"), quick(GuestDialogProperties()))
    assertEquals(listOf("inner"), quick(GuestDialogProperties(dismissOnBackPress = false)))
  }

  /** A `Popup` that is not focusable (the default) takes no back of its own, so the second of two quick presses does not dismiss it either. */
  @Test fun theSecondOfTwoQuickPressesDismissesOnlyAFocusablePopup() {
    fun quick(popup: @Composable (onDismiss: () -> Unit, content: @Composable () -> Unit) -> Unit) = guestLog(2, late = true) { log ->
      var on by remember { mutableStateOf(true) }
      popup({ log += "dismiss" }) {
        GuestText("inside")
        GuestBackHandler(on) {
          log += "inner"
          on = false
        }
      }
    }
    assertEquals(listOf("inner"), quick { d, c -> GuestPopup(onDismissRequest = d) { c() } }, "the default")
    assertEquals(listOf("inner", "dismiss"), quick { d, c -> GuestPopup(onDismissRequest = d, properties = GuestPopupProperties(focusable = true)) { c() } })
    // A menu's own default is focusable.
    assertEquals(listOf("inner", "dismiss"), quick { d, c -> GuestDropdownMenu(true, d) { c() } })
  }

  // -- keliver-nav inside a window -------------------------------------------------------------------------------------------

  private object HostFrame : KeliverNavHostFrame {
    @Composable
    override fun HostStack(backHandled: Int, onBack: (entryId: String) -> Unit, content: @Composable () -> Unit) {
      ExtraRetained(backHandled = backHandled, onBack = onBack) { content() }
    }

    @Composable
    override fun HostEntry(entryId: String, hostBack: Boolean, content: @Composable () -> Unit) {
      ExtraRetainedEntry(key = entryId, hostBack = hostBack) { content() }
    }

    @Composable
    override fun Stack(content: @Composable () -> Unit) = HostStack(0, {}, content)

    @Composable
    override fun Entry(visible: Boolean, content: @Composable () -> Unit) = HostEntry("", false, content)
  }

  /**
   * A flow inside a dialog, as an app writes it: back leaves its steps one by one, then the dialog, then the screen. With a host that goes
   * back on its own on the SCREEN's dispatcher too ([LocalHostBackDispatcher]): the stack in the window never registers there.
   */
  @Test fun aNavHostInsideADialogGoesBackFirst() {
    for (retention in listOf(null, KeliverNavRetention(HostFrame))) {
      val screens = DrawBack()
      val log = guestLog(4, hostBack = screens) { log ->
        var open by remember { mutableStateOf(true) }
        if (open) {
          GuestDialog({
            log += "dismiss"
            open = false
          }) {
            GuestText("inside")
            val nav = rememberKeliverNavController("one")
            remember {
              nav.navigate("two")
              nav.navigate("three")
            }
            KeliverNavHost(nav, retention) { GuestText(it) }
            // The host pops on its own; written after it, the app's handler is asked first.
            GuestBackHandler(nav.canPop) {
              log += "leaves ${nav.current}"
              nav.pop()
            }
          }
        }
      }
      assertEquals(listOf("leaves three", "leaves two", "dismiss", "screen"), log, "retention: ${retention != null}")
      assertEquals(0, screens.adds, "nothing in the window listens on the screen's dispatcher")
    }
  }

  // -- content that takes back itself, and the host's own back ----------------------------------------------------------------

  /** Content that is not on show (a stored picture still covers it, or the app it replaces does) takes no back: the press is not meant for it. */
  @Test fun coveredContentTakesNoBack() {
    fun presses(count: Int, covered: State<Boolean>, shown: (() -> Unit)? = null) = guestLog(count, covered = { covered.value }, shown = shown) { log ->
      // Closed: an open drawer has a back of its own, Material's.
      GuestModalDrawer(open = false, { log += it }) { GuestInside(log) }
    }
    assertEquals(listOf("screen"), presses(1, mutableStateOf(true)), "covered")
    val covered = mutableStateOf(true)
    assertEquals(listOf("inner", "outer", "screen"), presses(3, covered) { covered.value = false }, "on show again")
  }

  /**
   * An item in a drawer's sheet (a hit in a search bar) goes to the next screen and leaves the widget open. Compose disposes the first
   * screen, so back leaves the next one at once; the retained stack keeps it composed, and the widget's own handler, Material's, must not have
   * the press. Shown again the widget is still open, so the next back is its own.
   */
  private fun leftOpenBeneath(name: String, closed: String, home: @Composable (log: (String) -> Unit) -> Unit) {
    for (host in listOf(null, PlatformBack())) {
      val go = mutableStateOf(false)
      val log = guestLog(3, hostBack = host, shown = { go.value = true }) { log ->
        val nav = rememberKeliverNavController("home")
        LaunchedEffect(go.value) { if (go.value) nav.navigate("next") }
        LaunchedEffect(nav.current) { log += nav.current }
        KeliverNavHost(nav, KeliverNavRetention(HostFrame)) { route -> if (route == "home") home { log += it } else GuestText("inside") }
      }
      assertEquals(listOf("home", "next", "home", closed, "screen"), log, "$name, the host's own back: ${host != null}")
    }
  }

  @Test fun aDrawerLeftOpenBeneathTheScreenOnShowTakesNoBack() =
    leftOpenBeneath("ModalNavigationDrawer", "closed") { log -> GuestModalDrawer(open = true, log) { GuestText("inside") } }

  @Test fun aSearchBarLeftOpenBeneathTheScreenOnShowTakesNoBack() = leftOpenBeneath("SearchBar", "collapsed") { log ->
    var expanded by remember { mutableStateOf(true) }
    GuestSearchBar(
      inputField = { GuestText("query") },
      expanded = expanded,
      onExpandedChange = {
        log("collapsed")
        expanded = it
      },
    ) { GuestText("inside") }
  }

  /** A drawer that starts open says so to the screen at once, not after the host's first report: no host may go back from under it. */
  @Test fun aDrawerThatStartsOpenIsOpenBeforeTheHostReports() {
    for (open in listOf(true, false)) {
      val told = mutableListOf<OnBackPressedCallback>()
      val screen = object : KeliverOwnBackDispatcher {
        override fun addCallback(onBackPressedCallback: OnBackPressedCallback) = added()

        override fun addOwnBack(callback: OnBackPressedCallback): Cancellable {
          told += callback
          return added()
        }

        private fun added() = object : Cancellable {
          override fun cancel() = Unit
        }
      }
      // Composed by the guest, and no batch sent to the host yet.
      val guest = guestOnHost(backDispatcher = screen) { GuestModalDrawer(open, {}) { GuestText("inside") } }
      assertEquals(listOf(open), told.map { it.isEnabled })
      guest.close()
    }
  }

  /**
   * A retained stack whose host goes back on its own, on the dispatcher the platform's handlers are on. The host adds its callback when the
   * entry says it may go back, as the newest: so an entry must not say so while something in it that takes back itself is open, or while a
   * handler in there is enabled. [content] is on the second screen, which has a handler of its own that turns off before the presses.
   */
  private fun hostGoesBack(count: Int, host: PlatformBack, content: @Composable (MutableList<String>) -> Unit): List<String> {
    val before = mutableStateOf(true)
    return guestLog(count, hostBack = host, shown = { before.value = false }) { log ->
      val nav = rememberKeliverNavController("home")
      // Once "home" has been on show: the host keeps only what was, and goes back to nothing else.
      LaunchedEffect(Unit) { nav.navigate("detail") }
      var left by remember { mutableStateOf(false) }
      LaunchedEffect(nav.current) { if (nav.current == "home" && left) log += "home" else left = nav.current == "detail" }
      KeliverNavHost(nav, KeliverNavRetention(HostFrame)) { route ->
        if (route == "detail") {
          GuestBackHandler(before.value) { log += "before" }
          content(log)
        }
      }
    }
  }

  @Test fun theHostGoesBackOnlyAfterADrawersSheetHasHadItsBacks() {
    val host = PlatformBack()
    val log = hostGoesBack(4, host) { log -> GuestModalDrawer(open = true, { log += it }) { GuestInside(log) } }
    assertEquals(listOf("inner", "outer", "closed", "home"), log)
    assertEquals(1, host.taken, "the last one, without the guest")
  }

  @Test fun theHostGoesBackOnlyAfterASearchBarHasHadItsBacks() {
    val host = PlatformBack()
    val log = hostGoesBack(4, host) { log ->
      var expanded by remember { mutableStateOf(true) }
      GuestSearchBar(
        inputField = { GuestText("query") },
        expanded = expanded,
        onExpandedChange = {
          log += "collapsed"
          expanded = it
        },
      ) { GuestInside(log) }
    }
    assertEquals(listOf("inner", "outer", "collapsed", "home"), log)
    assertEquals(1, host.taken, "the last one, without the guest")
  }

  /** A search bar in a drawer's sheet: the screen hears of it through the sheet. */
  @Test fun theHostGoesBackOnlyAfterASearchBarInASheet() {
    val host = PlatformBack()
    val log = hostGoesBack(2, host) { log ->
      GuestModalDrawer(open = false, { log += it }) {
        var expanded by remember { mutableStateOf(true) }
        GuestText("inside")
        GuestDockedSearchBar(
          inputField = { GuestText("query") },
          expanded = expanded,
          onExpandedChange = {
            log += "collapsed"
            expanded = it
          },
        ) { GuestText("results") }
      }
    }
    assertEquals(listOf("collapsed", "home"), log)
    assertEquals(1, host.taken, "the second one, without the guest")
  }

  /** Compose does not compose a collapsed search bar's content, the guest does: a handler in there does not cost the host its own back. */
  @Test fun aCollapsedSearchBarsHandlerLeavesTheHostItsBack() {
    val host = PlatformBack()
    val log = hostGoesBack(1, host) { log ->
      GuestText("inside")
      GuestSearchBar(inputField = { GuestText("query") }, expanded = false, onExpandedChange = {}) { GuestBackHandler { log += "in the bar" } }
    }
    assertEquals(listOf("home"), log)
    assertEquals(1, host.taken, "without the guest")
  }
}
