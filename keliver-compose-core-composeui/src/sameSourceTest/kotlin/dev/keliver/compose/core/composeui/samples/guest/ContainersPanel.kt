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
import androidx.compose.runtime.rememberCoroutineScope
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.NavigationDrawerItem
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberDrawerState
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
