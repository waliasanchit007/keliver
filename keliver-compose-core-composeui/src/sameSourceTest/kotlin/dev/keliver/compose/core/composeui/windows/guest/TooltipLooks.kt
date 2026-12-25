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
package dev.keliver.compose.core.composeui.windows.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.PlainTooltip
import dev.keliver.compose.material3.RichTooltip
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TooltipBox
import dev.keliver.compose.material3.TooltipDefaults
import dev.keliver.compose.material3.TooltipScope
import dev.keliver.compose.material3.rememberTooltipState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpSize
import dev.keliver.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
private fun Shown(tooltip: @Composable TooltipScope.() -> Unit) {
  val state = rememberTooltipState(isPersistent = true)
  LaunchedEffect(Unit) { state.show() }
  Box(Modifier.padding(start = 60.dp, top = 160.dp)) {
    TooltipBox(TooltipDefaults.rememberPlainTooltipPositionProvider(), tooltip, state) { Text("anchor") }
  }
}

/** A plain tooltip with an arrow of the author's size, or Compose's (null). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlainWithArrow(size: DpSize?, modifier: Modifier = Modifier) {
  Shown {
    PlainTooltip(modifier, caretShape = if (size == null) TooltipDefaults.caretShape() else TooltipDefaults.caretShape(size)) { Text("Add to favorites") }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlainWithoutArrow(modifier: Modifier = Modifier) {
  Shown { PlainTooltip(modifier) { Text("Add to favorites") } }
}

/** A rich tooltip with an arrow and the author's elevations. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RichRaised(tonal: Dp, shadow: Dp, modifier: Modifier = Modifier) {
  Shown {
    RichTooltip(modifier, title = { Text("Title") }, caretShape = TooltipDefaults.caretShape(), tonalElevation = tonal, shadowElevation = shadow) {
      Text("Rich text")
    }
  }
}

/** The same with Compose's own elevations. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RichPlain(modifier: Modifier = Modifier) {
  Shown { RichTooltip(modifier, title = { Text("Title") }, caretShape = TooltipDefaults.caretShape()) { Text("Rich text") } }
}
