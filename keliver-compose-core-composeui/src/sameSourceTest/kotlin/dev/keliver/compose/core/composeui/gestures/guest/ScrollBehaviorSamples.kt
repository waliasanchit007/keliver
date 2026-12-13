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
package dev.keliver.compose.core.composeui.gestures.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.LargeTopAppBar
import dev.keliver.compose.material3.MediumTopAppBar
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TopAppBar
import dev.keliver.compose.material3.TopAppBarDefaults
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.input.nestedscroll.nestedScroll
import dev.keliver.compose.ui.unit.dp

// MS4-47 slice 2's same-source samples: Compose's canonical scroll-behaviour screen (`Scaffold` with
// `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)`, a top bar that takes the behaviour, a `LazyColumn` under it).
// The guest copy differs only in imports (SameSourceFilesTest.onlyImportsDiffer).

private val rows = (0 until 40).toList()

/** `LargeTopAppBar` with `exitUntilCollapsedScrollBehavior`; [onFraction] gets the collapse fraction the screen reads. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun LargeCollapsingBar(onFraction: (Float) -> Unit) {
  val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = { LargeTopAppBar(title = { Text("Large title") }, scrollBehavior = scrollBehavior) },
  ) { padding ->
    val fraction = scrollBehavior.state.collapsedFraction
    SideEffect { onFraction(fraction) }
    LazyColumn(contentPadding = padding) {
      items(rows) { Text("Row $it", Modifier.padding(16.dp)) }
    }
  }
}

/** `MediumTopAppBar` with `exitUntilCollapsedScrollBehavior`. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun MediumCollapsingBar(onFraction: (Float) -> Unit) {
  val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = { MediumTopAppBar(title = { Text("Medium title") }, scrollBehavior = scrollBehavior) },
  ) { padding ->
    val fraction = scrollBehavior.state.collapsedFraction
    SideEffect { onFraction(fraction) }
    LazyColumn(contentPadding = padding) {
      items(rows) { Text("Row $it", Modifier.padding(16.dp)) }
    }
  }
}

/** `TopAppBar` with `enterAlwaysScrollBehavior`: the bar leaves with the first scroll and returns with a scroll back. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun EnterAlwaysBar(onFraction: (Float) -> Unit) {
  val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = { TopAppBar(title = { Text("Small title") }, scrollBehavior = scrollBehavior) },
  ) { padding ->
    val fraction = scrollBehavior.state.collapsedFraction
    SideEffect { onFraction(fraction) }
    LazyColumn(contentPadding = padding) {
      items(rows) { Text("Row $it", Modifier.padding(16.dp)) }
    }
  }
}

/** `TopAppBar` with `pinnedScrollBehavior`: the bar stays; its container changes colour once the list has scrolled under it. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PinnedBar(onFraction: (Float) -> Unit) {
  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = { TopAppBar(title = { Text("Pinned title") }, scrollBehavior = scrollBehavior) },
  ) { padding ->
    val fraction = scrollBehavior.state.overlappedFraction
    SideEffect { onFraction(fraction) }
    LazyColumn(contentPadding = padding) {
      items(rows) { Text("Row $it", Modifier.padding(16.dp)) }
    }
  }
}
