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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.material3.CenterAlignedTopAppBar
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.NavigationRail
import dev.keliver.compose.material3.NavigationRailItem
import dev.keliver.compose.material3.PrimaryTabRow
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text

/**
 * MS4-18: core's navigation family on one screen: a centred top app bar, a primary tab row whose selection the screen
 * holds, and a navigation rail beside the selected tab's text. A tap on a tab or a rail item reaches the screen, which
 * moves the selection (the tab row's indicator and the rail's selected item follow).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun NavigationPanel() {
  var tab by remember { mutableIntStateOf(0) }
  var rail by remember { mutableIntStateOf(0) }
  Column {
    CenterAlignedTopAppBar(title = { Text("Inbox") })
    PrimaryTabRow(selectedTabIndex = tab) {
      Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Mail") })
      Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Chat") })
      Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Meet") })
    }
    Row {
      NavigationRail {
        NavigationRailItem(selected = rail == 0, onClick = { rail = 0 }, icon = { Text("A") }, label = { Text("All") })
        NavigationRailItem(selected = rail == 1, onClick = { rail = 1 }, icon = { Text("S") }, label = { Text("Starred") })
      }
      Text("tab $tab, rail $rail")
    }
  }
}
