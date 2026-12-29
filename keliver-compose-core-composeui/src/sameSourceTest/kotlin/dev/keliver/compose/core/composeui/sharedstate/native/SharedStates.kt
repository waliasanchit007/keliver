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
@file:Suppress("ktlint:compose:modifier-missing-check", "DEPRECATION")

package dev.keliver.compose.core.composeui.sharedstate.native

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DismissibleDrawerSheet
import androidx.compose.material3.DismissibleNavigationDrawer
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** 12 April 2023, in milliseconds since 1970 (UTC). */
private const val APRIL_12_2023 = 1_681_257_600_000L
private const val APRIL_20_2023 = APRIL_12_2023 + 8 * 86_400_000L

/*
 * Design §32.1: one state that two widgets take, nested, side by side or one after the other. `SharedStatesTest` runs each screen on
 * native Compose and on a guest with the same steps; [step] is where the script is, [read] is what the screen reads of its state.
 */

@Composable
fun DrawerAndSheet(step: Int, read: (String) -> Unit) {
  val drawer = rememberDrawerState(DrawerValue.Closed)
  LaunchedEffect(step) {
    when (step) {
      1, 3 -> drawer.open()
      2 -> drawer.close()
    }
  }
  read("closed: ${drawer.isClosed}")
  ModalNavigationDrawer(
    drawerContent = { ModalDrawerSheet(drawer, Modifier.width(200.dp)) { Text("item") } },
    drawerState = drawer,
  ) { Text("page") }
}

@Composable
fun DismissibleDrawerAndSheet(step: Int, read: (String) -> Unit) {
  val drawer = rememberDrawerState(DrawerValue.Closed)
  LaunchedEffect(step) {
    when (step) {
      1, 3 -> drawer.open()
      2 -> drawer.close()
    }
  }
  read("closed: ${drawer.isClosed}")
  DismissibleNavigationDrawer(
    drawerContent = { DismissibleDrawerSheet(drawer, Modifier.width(200.dp)) { Text("item") } },
    drawerState = drawer,
  ) { Text("page") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeInputThenPicker(step: Int, read: (String) -> Unit) {
  val time = rememberTimePickerState(initialHour = 10, initialMinute = 30)
  read("${time.hour}:${time.minute}")
  Column { if (step % 2 == 0) TimeInput(time) else TimePicker(time) }
}

/** The clock of 24 hours, of 12, and (null) the one Compose picks when the argument is left out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerHours(is24Hour: Boolean?, read: (String) -> Unit) {
  val time = when (is24Hour) {
    null -> rememberTimePickerState(14, 30)
    true -> rememberTimePickerState(14, 30, true)
    false -> rememberTimePickerState(initialHour = 14, initialMinute = 30, is24Hour = false)
  }
  read("${time.hour}:${time.minute} of 24: ${time.is24hour}")
  TimePicker(time)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerThatMoves(step: Int, read: (String) -> Unit) {
  val date = rememberDatePickerState(initialSelectedDateMillis = APRIL_12_2023)
  read("${date.selectedDateMillis}")
  if (step % 2 == 0) {
    DatePicker(date)
  } else {
    Column {
      Text("moved")
      DatePicker(date)
    }
  }
}

@Composable
fun TwoPagers(step: Int, read: (String) -> Unit) {
  val pager = rememberPagerState { 6 }
  LaunchedEffect(step) { if (step == 1) pager.scrollToPage(3) }
  read("page ${pager.currentPage}")
  Column(Modifier.size(200.dp, 200.dp)) {
    HorizontalPager(pager, Modifier.height(100.dp).testTag("a")) { Text("a $it", Modifier.fillMaxSize()) }
    HorizontalPager(pager, Modifier.height(100.dp).testTag("b")) { Text("b $it", Modifier.fillMaxSize()) }
  }
}

@Composable
fun TwoScrollingColumns(step: Int, read: (String) -> Unit) {
  val scroll = rememberScrollState()
  LaunchedEffect(step) { if (step == 1) scroll.scrollTo(120) }
  read("at ${scroll.value}")
  Row {
    Column(Modifier.size(100.dp, 200.dp).verticalScroll(scroll)) { repeat(10) { Text("a $it", Modifier.height(60.dp)) } }
    Column(Modifier.size(100.dp, 200.dp).verticalScroll(scroll)) { repeat(10) { Text("b $it", Modifier.height(60.dp)) } }
  }
}

@Composable
fun ColumnAndScrollable(step: Int, read: (String) -> Unit) {
  val scroll = rememberScrollState()
  LaunchedEffect(step) { if (step == 1) scroll.scrollTo(120) }
  read("at ${scroll.value}")
  Row {
    Column(Modifier.size(100.dp, 200.dp).verticalScroll(scroll)) { repeat(10) { Text("a $it", Modifier.height(60.dp)) } }
    Box(Modifier.size(100.dp, 200.dp).testTag("handle").scrollable(scroll, Orientation.Vertical, reverseDirection = true)) { Text("handle") }
  }
}

@Composable
fun TwoLists(step: Int, read: (String) -> Unit) {
  val list = rememberLazyListState()
  read("step $step, row ${list.firstVisibleItemIndex}")
  Row {
    for (name in listOf("a", "b")) {
      LazyColumn(Modifier.size(100.dp, 200.dp).testTag(name), state = list) { items(100) { Text("$name $it", Modifier.height(50.dp)) } }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TwoBars(step: Int, read: (String) -> Unit) {
  val behavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
  read("step $step, collapsed: ${behavior.state.collapsedFraction == 1f}")
  Column(Modifier.size(300.dp, 400.dp).nestedScroll(behavior.nestedScrollConnection)) {
    TopAppBar(title = { Text("first bar") }, scrollBehavior = behavior)
    TopAppBar(title = { Text("second bar") }, scrollBehavior = behavior)
    LazyColumn(Modifier.testTag("list")) { items(100) { Text("row $it", Modifier.height(50.dp)) } }
  }
}

@Composable
private fun Rows(list: LazyListState) {
  LazyColumn(Modifier.size(200.dp, 200.dp).testTag("list"), state = list) { items(100) { Text("row $it", Modifier.height(50.dp)) } }
}

@Composable
fun ListThatMoves(step: Int, read: (String) -> Unit) {
  val list = rememberLazyListState()
  read("row ${list.firstVisibleItemIndex} + ${list.firstVisibleItemScrollOffset}")
  if (step % 2 == 0) {
    Rows(list)
  } else {
    Column {
      Text("moved", Modifier.height(30.dp))
      Rows(list)
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TwoTooltips(step: Int, read: (String) -> Unit) {
  val tip = rememberTooltipState(isPersistent = true)
  val scope = rememberCoroutineScope()
  LaunchedEffect(step) {
    when (step) {
      1 -> scope.launch { tip.show() }
      2 -> tip.dismiss()
    }
  }
  read("visible: ${tip.isVisible}")
  Column {
    for (name in listOf("a", "b")) {
      TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text("tip $name") } },
        state = tip,
      ) { Text("anchor $name", Modifier.height(100.dp)) }
    }
  }
}

@Composable
fun SnackbarThatMoves(step: Int, read: (String) -> Unit) {
  val host = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf("none") }
  LaunchedEffect(step) {
    if (step == 1) scope.launch { result = host.showSnackbar("Saved", actionLabel = "Undo", duration = SnackbarDuration.Indefinite).name }
  }
  read("result: $result")
  if (step < 2) {
    SnackbarHost(host)
  } else {
    Column {
      Text("moved")
      SnackbarHost(host)
    }
  }
}

@Composable
fun TwoSnackbarHosts(step: Int, read: (String) -> Unit) {
  val host = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var results by remember { mutableStateOf("") }
  LaunchedEffect(step) {
    if (step == 1) scope.launch { results += host.showSnackbar("Saved", actionLabel = "Undo", duration = SnackbarDuration.Indefinite).name }
  }
  read("results: $results")
  Column {
    SnackbarHost(host)
    SnackbarHost(host)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetThatChanges(step: Int, read: (String) -> Unit) {
  val sheet = rememberModalBottomSheetState()
  LaunchedEffect(step) { if (step == 1) sheet.hide() }
  read("visible: ${sheet.isVisible}")
  if (step < 2) {
    ModalBottomSheet(onDismissRequest = {}, sheetState = sheet) { Text("first", Modifier.height(100.dp)) }
  } else {
    ModalBottomSheet(onDismissRequest = {}, sheetState = sheet) { Text("second", Modifier.height(100.dp)) }
  }
}

@Composable
fun TwoSwipeBoxes(step: Int, read: (String) -> Unit) {
  val swipe = rememberSwipeToDismissBoxState()
  LaunchedEffect(step) {
    when (step) {
      1 -> swipe.dismiss(SwipeToDismissBoxValue.EndToStart)
      2 -> swipe.reset()
    }
  }
  read("${swipe.currentValue}")
  Column(Modifier.width(200.dp)) {
    for (name in listOf("a", "b")) {
      SwipeToDismissBox(state = swipe, backgroundContent = {}) { Text("swipe $name", Modifier.size(200.dp, 60.dp)) }
    }
  }
}

@Composable
fun TwoTextFields(step: Int, read: (String) -> Unit) {
  val text = rememberTextFieldState("start")
  LaunchedEffect(step) { if (step == 1) text.setTextAndPlaceCursorAtEnd("set") }
  read("${text.text}")
  Column {
    BasicTextField(text, Modifier.size(200.dp, 40.dp).testTag("a"))
    BasicTextField(text, Modifier.size(200.dp, 40.dp).testTag("b"))
  }
}

@Composable
fun TwoFocusTargets(step: Int, read: (String) -> Unit) {
  val focus = remember { FocusRequester() }
  LaunchedEffect(step) { if (step == 1) focus.requestFocus() }
  read("step $step")
  Column {
    BasicTextField("one", {}, Modifier.size(200.dp, 40.dp).focusRequester(focus).testTag("a"))
    BasicTextField("two", {}, Modifier.size(200.dp, 40.dp).focusRequester(focus).testTag("b"))
  }
}

@Composable
fun SourceOfTwoButtons(step: Int, read: (String) -> Unit) {
  val source = remember { MutableInteractionSource() }
  val pressed by source.collectIsPressedAsState()
  read("step $step, pressed: $pressed")
  Column {
    Button(onClick = {}, interactionSource = source) { Text("a") }
    Button(onClick = {}, interactionSource = source) { Text("b") }
    Text(if (pressed) "down" else "up")
  }
}

/** The rule refuses more days from step 2 on; the picker moves at step 1, changes to its text field at step 3 and moves back at step 4. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerWhoseRuleChanges(step: Int, read: (String) -> Unit) {
  val from = if (step >= 2) APRIL_20_2023 else 0L
  val rule = remember(from) {
    object : SelectableDates {
      override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= from
    }
  }
  val date = rememberDatePickerState(initialSelectedDateMillis = APRIL_12_2023, selectableDates = rule)
  LaunchedEffect(step) { if (step == 3) date.displayMode = DisplayMode.Input }
  read("${date.selectedDateMillis} in ${date.displayedMonthMillis}, ${date.displayMode}")
  if (step == 0 || step == 4) {
    DatePicker(date)
  } else {
    Column {
      Text("moved")
      DatePicker(date)
    }
  }
}

/** As [DatePickerWhoseRuleChanges], for a range; it moves at step 1. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangePickerWhoseRuleChanges(step: Int, read: (String) -> Unit) {
  val from = if (step >= 2) APRIL_20_2023 else 0L
  val rule = remember(from) {
    object : SelectableDates {
      override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= from
    }
  }
  val dates = rememberDateRangePickerState(initialDisplayedMonthMillis = APRIL_12_2023, selectableDates = rule)
  read("${dates.selectedStartDateMillis} to ${dates.selectedEndDateMillis}, ${dates.displayMode}")
  if (step == 0) {
    DateRangePicker(dates)
  } else {
    Column {
      Text("moved")
      DateRangePicker(dates)
    }
  }
}

/** The page is chosen at step 2, while the old content still fades out. */
@Composable
fun PagerInAnimatedContent(step: Int, read: (String) -> Unit) {
  val pager = rememberPagerState { 6 }
  LaunchedEffect(step) { if (step == 2) pager.scrollToPage(3) }
  read("page ${pager.currentPage}")
  AnimatedContent(
    targetState = step >= 1,
    modifier = Modifier.size(200.dp, 200.dp),
    transitionSpec = { fadeIn(tween(4000)) togetherWith fadeOut(tween(4000)) },
  ) { late ->
    val name = if (late) "new" else "old"
    HorizontalPager(pager, Modifier.fillMaxSize().testTag(name)) { Text("$name $it", Modifier.fillMaxSize()) }
  }
}

/** The drawer opens at step 2, while the old content still fades out. */
@Composable
fun DrawerInCrossfade(step: Int, read: (String) -> Unit) {
  val drawer = rememberDrawerState(DrawerValue.Closed)
  LaunchedEffect(step) { if (step == 2) drawer.open() }
  read("closed: ${drawer.isClosed}")
  Crossfade(targetState = step >= 1, animationSpec = tween(4000)) { late ->
    val name = if (late) "new" else "old"
    ModalNavigationDrawer(
      drawerContent = { ModalDrawerSheet(drawer, Modifier.width(200.dp)) { Text("$name item") } },
      drawerState = drawer,
    ) { Text("$name page", Modifier.fillMaxSize().testTag(name)) }
  }
}
