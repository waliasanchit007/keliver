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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.shape.RoundedCornerShape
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
import dev.keliver.compose.material3.NavigationDrawerItemDefaults
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SnackbarHostState
import dev.keliver.compose.material3.SwipeToDismissBox
import dev.keliver.compose.material3.SwipeToDismissBoxValue
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshBox
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshDefaults
import dev.keliver.compose.material3.pulltorefresh.rememberPullToRefreshState
import dev.keliver.compose.material3.rememberDrawerState
import dev.keliver.compose.material3.rememberSwipeToDismissBoxState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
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
  val host = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var result by remember { mutableStateOf("none") }
  Column {
    Text("result: $result")
    Button(onClick = { scope.launch { result = host.showSnackbar("Saved", actionLabel = "Undo").name } }) { Text("Save") }
    SnackbarHost(hostState = host)
  }
}

/**
 * A message sent before any `SnackbarHost` is composed (a state holder made the state with its public constructor): the call waits, and
 * the message shows when the host appears, as in Compose.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SnackbarBeforeItsHost() {
  val host = remember { SnackbarHostState() }
  var ready by remember { mutableStateOf(false) }
  LaunchedEffect(host) { host.showSnackbar("Early", actionLabel = "Undo") }
  Column {
    Button(onClick = { ready = true }) { Text("Show") }
    if (ready) SnackbarHost(hostState = host)
  }
}

/**
 * MS4-18: a snackbar with a dismiss action and no action label times out (Short), and `showSnackbar` returns `Dismissed`,
 * which the page shows.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SnackbarDismissed() {
  val host = remember { SnackbarHostState() }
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
 * MS4-18 remainder (U48): `SwipeToDismissBox`'s `onDismiss`, whose event carries the `SwipeToDismissBoxValue` the swipe settled on.
 * The screen shows what it was called with.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SwipeToDismissCallback() {
  val state = rememberSwipeToDismissBoxState()
  var dismissed by remember { mutableStateOf("none") }
  Column {
    Text("dismissed: $dismissed")
    SwipeToDismissBox(state = state, backgroundContent = { Text("Dismissing") }, onDismiss = { value -> dismissed = value.name }) { Text("Swipe me") }
  }
}

/**
 * MS4-18 remainder (U48): `rememberSwipeToDismissBoxState(initialValue = StartToEnd)`: the box starts already dismissed
 * (its content has left), and the state reads `StartToEnd` from the first frame.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SwipeToDismissInitial() {
  val state = rememberSwipeToDismissBoxState(initialValue = SwipeToDismissBoxValue.StartToEnd)
  Column {
    Text("swipe: ${state.currentValue}")
    SwipeToDismissBox(state = state, backgroundContent = { Text("Dismissing") }) { Text("Swipe me") }
  }
}

/**
 * MS4-18 remainder: `NavigationDrawerItem`'s `shape` and `colors`: explicit values, and `NavigationDrawerItemDefaults.colors`
 * with one colour passed and the rest defaulted (on the host, from the theme).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3DrawerItemStyled() {
  Column {
    NavigationDrawerItem(
      label = { Text("Shape and colours") },
      selected = true,
      onClick = { },
      shape = RoundedCornerShape(4.dp),
      colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = Color(0xFFFFE082), selectedTextColor = Color(0xFF1B5E20)),
    )
    NavigationDrawerItem(
      label = { Text("Unselected") },
      selected = false,
      onClick = { },
      shape = RoundedCornerShape(12.dp),
      colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color(0xFFCFD8DC), unselectedTextColor = Color(0xFFB71C1C), unselectedIconColor = Color(0xFFB71C1C)),
    )
    NavigationDrawerItem(label = { Text("Default") }, selected = true, onClick = { })
  }
}

/**
 * PR #408 M2: a selected and an unselected item WITH AN ICON, each passing only its container colour: the icon's and the label's
 * colours are the defaults the generator rewrote from Compose's design tokens (`onSecondaryContainer`, `onSurfaceVariant`).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3DrawerItemIcons() {
  Column {
    NavigationDrawerItem(
      label = { Text("Selected") },
      selected = true,
      onClick = { },
      icon = { Text("★") },
      colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = Color(0xFFFFE082)),
    )
    NavigationDrawerItem(
      label = { Text("Unselected") },
      selected = false,
      onClick = { },
      icon = { Text("★") },
      colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color(0xFFCFD8DC)),
    )
  }
}

/** The same three items with every `shape` and `colors` left to their defaults: what the styled ones are compared with. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3DrawerItemPlain() {
  Column {
    NavigationDrawerItem(label = { Text("Shape and colours") }, selected = true, onClick = { })
    NavigationDrawerItem(label = { Text("Unselected") }, selected = false, onClick = { })
    NavigationDrawerItem(label = { Text("Default") }, selected = true, onClick = { })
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
 * MS4-18 remainder: a `PullToRefreshBox` whose `indicator` slot is `PullToRefreshDefaults.Indicator` with the state, the
 * screen's `isRefreshing` and its own colours (the shape of MS4-31's `RefreshableLazyColumn`): the host's real indicator draws
 * with those colours, around the state the box runs on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3PullToRefreshIndicator() {
  var refreshing by remember { mutableStateOf(false) }
  val state = rememberPullToRefreshState()
  Column {
    Text("refreshing: $refreshing")
    Button(onClick = { refreshing = false }) { Text("Done") }
    PullToRefreshBox(
      isRefreshing = refreshing,
      onRefresh = { refreshing = true },
      state = state,
      indicator = {
        PullToRefreshDefaults.Indicator(
          state = state,
          isRefreshing = refreshing,
          modifier = Modifier.align(Alignment.TopCenter),
          containerColor = Color(0xFFFFE082),
          color = Color(0xFFD32F2F),
        )
      },
    ) {
      LazyColumn {
        items(20) { index -> Text("Row $index") }
      }
    }
  }
}

/**
 * MS4-18 remainder: a custom indicator that reads the state's `distanceFraction` and shows a different text for each value.
 * The slot's lambda has no state parameter (it is Compose's plain `BoxScope.() -> Unit`), so this is no K7 error: the read is
 * an observed field of the remote state, reported by the host at most once a frame.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3PullToRefreshBranching() {
  var refreshing by remember { mutableStateOf(false) }
  val state = rememberPullToRefreshState()
  Column {
    PullToRefreshBox(
      isRefreshing = refreshing,
      onRefresh = { refreshing = true },
      state = state,
      indicator = { Text(if (state.distanceFraction > 0f) "indicator: pulling" else "indicator: idle", Modifier.align(Alignment.TopCenter)) },
    ) {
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
  val host = remember { SnackbarHostState() }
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
