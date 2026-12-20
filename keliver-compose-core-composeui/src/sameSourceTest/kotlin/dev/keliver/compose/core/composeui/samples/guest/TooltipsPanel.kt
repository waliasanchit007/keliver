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
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.PlainTooltip
import dev.keliver.compose.material3.RichTooltip
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TooltipBox
import dev.keliver.compose.material3.TooltipDefaults
import dev.keliver.compose.material3.rememberTooltipState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17b (design §31): two tooltips shown on entry (persistent, so they stay), each drawn by a widget that extends
 * TooltipBox's `TooltipScope`: a plain one with its own colours, and a rich one with a title and an action. The action's
 * tap reaches the screen (its count) and dismisses the tooltip through the state the screen holds; the page shows both.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check", "DEPRECATION")
@Composable
fun TooltipsPanel() {
  val plain = rememberTooltipState(isPersistent = true)
  val rich = rememberTooltipState(isPersistent = true)
  var taps by remember { mutableIntStateOf(0) }
  // `initialIsVisible = true` shows a tooltip whose transition has not run (it stays transparent); show() runs it.
  // Only one tooltip is shown at a time (Compose's shared mutex): the rich one on entry, the plain one after its action.
  LaunchedEffect(Unit) { rich.show() }
  LaunchedEffect(taps) { if (taps == 1) plain.show() }
  Column {
    Box(Modifier.size(10.dp, 80.dp))
    TooltipBox(
      positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
      tooltip = { PlainTooltip(containerColor = Color(0xFF1B5E20), contentColor = Color(0xFFFFE0B2)) { Text("Plain tip") } },
      state = plain,
    ) { Text("Plain anchor") }
    Box(Modifier.size(10.dp, 200.dp))
    TooltipBox(
      positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
      tooltip = {
        RichTooltip(
          title = { Text("Rich title") },
          action = {
            Button(onClick = {
              taps++
              rich.dismiss()
            }) { Text("Got it") }
          },
        ) { Text("Rich text") }
      },
      state = rich,
    ) { Text("Rich anchor") }
    Text("taps $taps, rich visible ${rich.isVisible}")
  }
}
