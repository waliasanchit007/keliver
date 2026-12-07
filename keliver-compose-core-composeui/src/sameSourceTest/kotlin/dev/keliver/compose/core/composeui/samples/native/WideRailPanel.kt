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
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

/**
 * MS4-50: a wide navigation rail on its state. Its items follow the rail (`railExpanded`); a tap on the first item selects
 * it, a tap on the second expands the rail (a command on the host's state). The text shows both facts.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun WideRailPanel() {
  val state = rememberWideNavigationRailState()
  val scope = rememberCoroutineScope()
  var selected by remember { mutableIntStateOf(0) }
  val expanded = state.currentValue == WideNavigationRailValue.Expanded
  Row {
    WideNavigationRail(state = state) {
      WideNavigationRailItem(selected = selected == 0, onClick = { selected = 0 }, icon = { Text("A") }, label = { Text("All") }, railExpanded = expanded)
      WideNavigationRailItem(selected = selected == 1, onClick = { selected = 1; scope.launch { state.expand() } }, icon = { Text("S") }, label = { Text("Starred") }, railExpanded = expanded)
    }
    Text("item $selected, expanded $expanded")
  }
}
