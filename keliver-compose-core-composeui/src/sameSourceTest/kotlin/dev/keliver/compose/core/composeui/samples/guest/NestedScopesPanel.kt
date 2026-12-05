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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.NavigationBar
import dev.keliver.compose.material3.NavigationBarItem
import dev.keliver.compose.material3.PlainTooltip
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TooltipBox
import dev.keliver.compose.material3.TooltipDefaults
import dev.keliver.compose.material3.rememberTooltipState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17b (design §31): scope-receiving widgets under a wrapper that gives a scope of its own, which Kotlin resolves to
 * the nearest enclosing receiver: a navigation bar's item inside `AnimatedVisibility`, and a tooltip inside a `Column`
 * inside `TooltipBox`'s `tooltip`. A tap on the item reaches the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check", "DEPRECATION")
@Composable
fun NestedScopesPanel() {
  var item by remember { mutableIntStateOf(1) }
  val tip = rememberTooltipState(isPersistent = true)
  LaunchedEffect(Unit) { tip.show() }
  Column {
    NavigationBar {
      AnimatedVisibility(visible = true) {
        NavigationBarItem(selected = item == 0, onClick = { item = 0 }, icon = { Text("H") }, label = { Text("Home") })
      }
      NavigationBarItem(selected = item == 1, onClick = { item = 1 }, icon = { Text("S") }, label = { Text("Search") })
    }
    Box(Modifier.size(10.dp, 100.dp))
    TooltipBox(
      positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
      tooltip = { Column { PlainTooltip { Text("Nested tip") } } },
      state = tip,
    ) { Text("Anchor") }
    Text("item $item")
  }
}
