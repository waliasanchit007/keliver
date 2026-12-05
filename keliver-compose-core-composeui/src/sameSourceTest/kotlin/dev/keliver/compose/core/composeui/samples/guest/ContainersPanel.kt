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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.material3.BottomAppBar
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.CenterAlignedTopAppBar
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.FabPosition
import dev.keliver.compose.material3.FloatingActionButton
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.NavigationDrawerItem
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SwipeToDismissBox
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshBox
import dev.keliver.compose.material3.rememberDrawerState
import dev.keliver.compose.material3.rememberSnackbarHostState
import dev.keliver.compose.material3.rememberSwipeToDismissBoxState
import dev.keliver.compose.ui.Modifier
import kotlinx.coroutines.launch

/**
 * MS4-18: a `ModalNavigationDrawer` on a `DrawerState` the screen holds. The page's button sends `open()` and the
 * drawer item sends `close()`, each through the state; the page shows what the state reads (`currentValue`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3DrawerCommands() {
  val state = rememberDrawerState(DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  ModalNavigationDrawer(
    drawerState = state,
    drawerContent = {
      ModalDrawerSheet {
        Text("Drawer body")
        NavigationDrawerItem(label = { Text("Close") }, selected = false, onClick = { scope.launch { state.close() } })
      }
    },
  ) {
    Column {
      Text("drawer: ${state.currentValue}")
      Button(onClick = { scope.launch { state.open() } }) { Text("Open") }
    }
  }
}

/**
 * MS4-18: a `SnackbarHost` on a `SnackbarHostState` the screen holds. The button sends `showSnackbar` (with an action)
 * through the state and waits for its result; the host draws the real snackbar, and the action's tap comes back as the
 * result the page shows.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SnackbarCommands() {
  val host = rememberSnackbarHostState()
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf("none") }
  Column {
    Text("result: $result")
    Button(onClick = { scope.launch { result = host.showSnackbar("Saved", actionLabel = "Undo").name } }) { Text("Save") }
    SnackbarHost(hostState = host)
  }
}

/**
 * MS4-18: a snackbar with a dismiss action and no action label times out (Short), and `showSnackbar` returns `Dismissed`,
 * which the page shows.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SnackbarDismissed() {
  val host = rememberSnackbarHostState()
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf("none") }
  Column {
    Text("result: $result")
    Button(onClick = { scope.launch { result = host.showSnackbar("Saved", withDismissAction = true).name } }) { Text("Save") }
    SnackbarHost(hostState = host)
  }
}

/**
 * MS4-18: a `SwipeToDismissBox` on a `SwipeToDismissBoxState` the screen holds. A swipe from the start settles on the
 * state's `StartToEnd` value, which the page shows.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SwipeToDismiss() {
  val state = rememberSwipeToDismissBoxState()
  Column {
    Text("swipe: ${state.currentValue}")
    SwipeToDismissBox(state = state, backgroundContent = { Text("Dismissing") }) { Text("Swipe me") }
  }
}

/**
 * MS4-18: a `PullToRefreshBox` around a `LazyColumn`. A pull reaches `onRefresh`, which the screen answers by showing
 * `isRefreshing`; the screen's button ends the refresh (`isRefreshing = false`), which hides the indicator.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3PullToRefresh() {
  var refreshing by remember { mutableStateOf(false) }
  Column {
    Text("refreshing: $refreshing")
    Button(onClick = { refreshing = false }) { Text("Done") }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true }) {
      LazyColumn {
        items(20) { index -> Text("Row $index") }
      }
    }
  }
}

/**
 * MS4-18: `Scaffold` with every slot and its FAB position: a top bar, a bottom bar, a centred FAB and a snackbar host.
 * The FAB sends `showSnackbar` (with an action, so it stays) through the state; the host draws it above the bottom bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3ScaffoldComplete() {
  val host = rememberSnackbarHostState()
  val scope = rememberCoroutineScope()
  Scaffold(
    topBar = { CenterAlignedTopAppBar(title = { Text("Inbox") }) },
    bottomBar = { BottomAppBar { Text("Bottom bar") } },
    snackbarHost = { SnackbarHost(hostState = host) },
    floatingActionButton = {
      FloatingActionButton(onClick = { scope.launch { host.showSnackbar("Added", actionLabel = "Undo") } }) { Text("+") }
    },
    floatingActionButtonPosition = FabPosition.Center,
  ) { padding ->
    Text("Content", Modifier.padding(padding))
  }
}
