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
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.layout.boundsInRoot
import dev.keliver.compose.ui.layout.boundsInWindow
import dev.keliver.compose.ui.layout.onGloballyPositioned
import dev.keliver.compose.ui.layout.onPlaced
import dev.keliver.compose.ui.layout.onSizeChanged
import dev.keliver.compose.ui.layout.onVisibilityChanged
import dev.keliver.compose.ui.layout.positionInParent
import dev.keliver.compose.ui.layout.positionInRoot
import dev.keliver.compose.ui.layout.positionInWindow
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.ui.unit.dp

// MS4-46's same-source samples: size and position callbacks, whose values only the host has. The guest
// copy differs only in imports (SameSourceFilesTest.onlyImportsDiffer).

/** `onSizeChanged`: the measured size drives the text below it (as Google's OnSizeChangedSample reports it). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SizeReadout() {
  var size by remember { mutableStateOf(IntSize.Zero) }
  Column(Modifier.fillMaxWidth().padding(16.dp)) {
    Box(Modifier.fillMaxWidth().height(48.dp).background(Color(0xFFE8DEF8)).onSizeChanged { size = it })
    Text("Measured ${size.width} x ${size.height} px")
  }
}

/** `onGloballyPositioned`: a snapshot of the size, the positions and the bounds, read with Compose's own functions. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PositionReadout() {
  var text by remember { mutableStateOf("") }
  Column(Modifier.padding(start = 24.dp, top = 12.dp)) {
    Text("Header")
    Box(
      Modifier.width(120.dp).height(40.dp).background(Color(0xFFB3261E)).onGloballyPositioned { c ->
        val root = c.positionInRoot()
        val window = c.positionInWindow()
        val bounds = c.boundsInRoot()
        val inWindow = c.boundsInWindow()
        text = "size ${c.size.width}x${c.size.height}, root ${root.x.toInt()},${root.y.toInt()}, " +
          "window ${window.x.toInt()},${window.y.toInt()}, bounds ${bounds.left.toInt()},${bounds.top.toInt()}," +
          "${bounds.right.toInt()},${bounds.bottom.toInt()}, in window ${inWindow.bottom.toInt()}"
      },
    )
    Text(text)
  }
}

/** `onPlaced`: the position in the parent (what Google's OnPlaced sample animates towards). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PlacedReadout() {
  var text by remember { mutableStateOf("") }
  Column(Modifier.padding(8.dp)) {
    Box(Modifier.size(64.dp).background(Color(0xFF6750A4)))
    Box(
      Modifier.padding(start = 20.dp).size(32.dp).background(Color(0xFF625B71)).onPlaced { c ->
        val p = c.positionInParent()
        text = "placed at ${p.x.toInt()},${p.y.toInt()} in parent"
      },
    )
    Text(text)
  }
}

/** `onVisibilityChanged`: a box on screen reports that it is visible (Google's autoplay sample's callback). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun VisibilityReadout() {
  var visible by remember { mutableStateOf(false) }
  Column(Modifier.padding(8.dp)) {
    Box(Modifier.size(80.dp).background(Color(0xFF7D5260)).onVisibilityChanged(minDurationMs = 0, minFractionVisible = 0.5f) { visible = it })
    Text(if (visible) "Visible" else "Not visible")
  }
}
