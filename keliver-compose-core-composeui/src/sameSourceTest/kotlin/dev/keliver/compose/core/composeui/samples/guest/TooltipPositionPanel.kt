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
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.PlainTooltip
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TooltipAnchorPosition
import dev.keliver.compose.material3.TooltipBox
import dev.keliver.compose.material3.TooltipDefaults
import dev.keliver.compose.material3.rememberTooltipState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17h review fix (design §40): a VISIBLE tooltip whose position comes from the modern factory
 * `TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below)` (the default is `Above`), so a replay that fell
 * back to the default would put the tooltip on the other side of its anchor and the pixels would differ.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TooltipPositionPanel() {
  val state = rememberTooltipState(isPersistent = true)
  LaunchedEffect(Unit) { state.show() }
  Column {
    Box(Modifier.size(10.dp, 200.dp))
    TooltipBox(
      positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
      tooltip = { PlainTooltip(containerColor = Color(0xFF1B5E20), contentColor = Color(0xFFFFE0B2)) { Text("Below tip") } },
      state = state,
    ) { Text("Below anchor") }
  }
}
