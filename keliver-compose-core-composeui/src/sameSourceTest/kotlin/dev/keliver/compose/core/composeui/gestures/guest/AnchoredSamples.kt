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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.gestures.AnchoredDraggableDefaults
import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.gestures.DraggableAnchors
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.anchoredDraggable
import dev.keliver.compose.foundation.gestures.animateTo
import dev.keliver.compose.foundation.gestures.animateToWithDecay
import dev.keliver.compose.foundation.gestures.scrollable
import dev.keliver.compose.foundation.gestures.snapTo
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

// MS4-47 slice 3's same-source samples: `anchoredDraggable` with `AnchoredDraggableState` and `DraggableAnchors`, and
// `scrollable(ScrollState)`. The guest copy differs only in imports (SameSourceFilesTest.onlyImportsDiffer).

enum class SheetValue { Closed, Open }

/** What the state reads now, as one line: current, settled and target value, and the offset (or `-` before the anchors). */
private fun <T> AnchoredDraggableState<T>.line(): String =
  "$currentValue/$settledValue/$targetValue/${if (offset.isNaN()) "-" else offset.toString()}"

/**
 * A sheet-like two-anchor draggable: a square that follows its state's offset and is dragged vertically between Closed (0) and Open
 * (160). [onState] is told what the state reads after each composition.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredSheet(onState: (String) -> Unit) {
  val state = remember { AnchoredDraggableState(initialValue = SheetValue.Closed) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        SheetValue.Closed at 0f
        SheetValue.Open at 160f
      },
    )
  }
  val reading = state.line()
  SideEffect { onState(reading) }
  Box(Modifier.size(200.dp).background(Color(0xFFEADDFF))) {
    Box(
      Modifier.size(100.dp)
        .offset(y = (if (state.offset.isNaN()) 0f else state.offset).dp)
        .anchoredDraggable(state, Orientation.Vertical)
        .background(Color(0xFF6750A4)),
    )
  }
}

/** The same sheet moved by commands: [open] animates it to Open, and snaps it back to Closed when it turns false. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredProgrammatic(open: Boolean, onState: (String) -> Unit) {
  val state = remember { AnchoredDraggableState(initialValue = SheetValue.Closed) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        SheetValue.Closed at 0f
        SheetValue.Open at 160f
      },
    )
  }
  val reading = state.line()
  SideEffect { onState(reading) }
  LaunchedEffect(open) {
    if (open) state.animateTo(SheetValue.Open) else state.snapTo(SheetValue.Closed)
  }
  Box(Modifier.size(200.dp).background(Color(0xFFEADDFF))) {
    Box(
      Modifier.size(100.dp)
        .offset(y = (if (state.offset.isNaN()) 0f else state.offset).dp)
        .anchoredDraggable(state, Orientation.Vertical)
        .background(Color(0xFF6750A4)),
    )
  }
}

/** Three integer anchors on a horizontal drag, with the direction reversed, and the progress between two of them. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredThree(onState: (String) -> Unit) {
  val state = remember { AnchoredDraggableState(initialValue = 1) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        0 at 0f
        1 at 60f
        2 at 120f
      },
    )
  }
  val reading = state.line() + "/" + state.progress(1, 2)
  SideEffect { onState(reading) }
  Column {
    Text("${state.currentValue}")
    Box(Modifier.size(200.dp, 60.dp).background(Color(0xFFEADDFF))) {
      Box(
        Modifier.size(60.dp)
          .offset(x = (if (state.offset.isNaN()) 0f else state.offset).dp)
          .anchoredDraggable(state, reverseDirection = true, orientation = Orientation.Horizontal)
          .background(Color(0xFF6750A4)),
      )
    }
  }
}

/**
 * A `scrollable(ScrollState, reverseDirection = true)` box inside a scrolling column: an upward drag over the box is a positive delta
 * for the box's own state (reversed), which takes all of it (the state has no extent yet), so the column behind it does not scroll.
 * Without `reverseDirection` the delta is negative, the state (at 0) takes nothing, and the column scrolls.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ScrollableInsideScroll() {
  val outer = rememberScrollState()
  val inner = rememberScrollState()
  Column(Modifier.size(200.dp).verticalScroll(outer)) {
    Box(Modifier.size(200.dp, 100.dp).background(Color(0xFFEADDFF)).scrollable(inner, Orientation.Vertical, reverseDirection = true)) { Text("inner") }
    repeat(12) { Text("Row $it", Modifier.padding(8.dp)) }
  }
}

/**
 * MS4-47 remainder (design §41.4): visuals that follow the drag every frame. A box is dragged along x between Closed (0) and Open (160)
 * and sits at `state.requireOffset()` in `Modifier.offset { }`; a bar follows `state.progress(Closed, Open)` and a marker half the
 * offset (a rounded line): per-frame lambdas the host evaluates against its own state each frame, so nothing crosses while the finger
 * drags and the state settles.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredFollowPanel() {
  val state = remember { AnchoredDraggableState(initialValue = SheetValue.Closed) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        SheetValue.Closed at 0f
        SheetValue.Open at 160f
      },
    )
  }
  Column(Modifier.size(200.dp, 240.dp)) {
    Box(Modifier.size(200.dp, 48.dp).background(Color(0xFFEADDFF))) {
      Box(
        Modifier.offset { IntOffset(state.requireOffset().roundToInt(), 0) }
          .size(40.dp)
          .anchoredDraggable(state, Orientation.Horizontal)
          .background(Color(0xFF6750A4)),
      )
    }
    Box(Modifier.size(16.dp))
    LinearProgressIndicator(progress = { state.progress(SheetValue.Closed, SheetValue.Open) }, modifier = Modifier.width(160.dp))
    Box(Modifier.size(16.dp))
    Box(Modifier.offset { IntOffset((state.requireOffset() * 0.5f).roundToInt(), 0) }.size(24.dp).background(Color(0xFF386A20)))
  }
}

/**
 * MS4-47 remainder (design §41.4): `AnchoredDraggableDefaults.flingBehavior` with a positional threshold of a quarter of the distance
 * (Compose's default is half), and `animateToWithDecay` when [decay] turns true. The box follows its offset every frame.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredFlingPanel(decay: Boolean) {
  val state = remember { AnchoredDraggableState(initialValue = SheetValue.Closed) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        SheetValue.Closed at 0f
        SheetValue.Open at 160f
      },
    )
  }
  val fling = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { distance -> distance * 0.25f })
  LaunchedEffect(decay) {
    if (decay) state.animateToWithDecay(SheetValue.Open, 2000f)
  }
  Box(Modifier.size(200.dp, 48.dp).background(Color(0xFFEADDFF))) {
    Box(
      Modifier.offset { IntOffset(state.requireOffset().roundToInt(), 0) }
        .size(40.dp)
        .anchoredDraggable(state, Orientation.Horizontal, flingBehavior = fling)
        .background(Color(0xFF6750A4)),
    )
  }
}

/**
 * Three anchors at COMPUTED, non-integer pixels (so the guest's and the host's `Float` distances can differ in the last bits) with a
 * positional threshold of [factor] of the distance (#497, design §41.4): a drag past the middle anchor asks the settle about the distance
 * between the middle and the last anchor, not the first pair's.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredFlingThree(factor: Float) {
  val state = remember { AnchoredDraggableState(initialValue = 0) }
  SideEffect {
    val unit = 55.55f
    state.updateAnchors(
      DraggableAnchors {
        0 at 0f
        1 at unit * 1.1f
        2 at unit * 2.7f
      },
    )
  }
  val fling = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { distance -> distance * factor })
  Box(Modifier.size(200.dp, 48.dp).background(Color(0xFFEADDFF))) {
    Box(
      Modifier.offset { IntOffset(state.requireOffset().roundToInt(), 0) }
        .size(40.dp)
        .anchoredDraggable(state, Orientation.Horizontal, flingBehavior = fling)
        .background(Color(0xFF6750A4)),
    )
  }
}

/**
 * U64 (17), design §41.4: a draggable that reads only `currentValue` until [readOffset] turns true, and then `offset` too (in the
 * composition, not in a per-frame lambda), so the host reports the offset only from the first read on.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredReadGate(readOffset: Boolean, onState: (String) -> Unit) {
  val state = remember { AnchoredDraggableState(initialValue = SheetValue.Closed) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        SheetValue.Closed at 0f
        SheetValue.Open at 160f
      },
    )
  }
  val reading = if (readOffset) "${state.currentValue}/${state.offset}" else "${state.currentValue}"
  SideEffect { onState(reading) }
  Box(Modifier.size(200.dp, 48.dp).background(Color(0xFFEADDFF))) {
    Box(
      Modifier.size(40.dp)
        .anchoredDraggable(state, Orientation.Horizontal)
        .background(Color(0xFF6750A4)),
    )
  }
}

/** The sheet's state is hoisted above an `if`: when [show] turns false the modifier leaves composition, and the state keeps its position. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredRebind(show: Boolean, onState: (String) -> Unit) {
  val state = remember { AnchoredDraggableState(initialValue = SheetValue.Closed) }
  SideEffect {
    state.updateAnchors(
      DraggableAnchors {
        SheetValue.Closed at 0f
        SheetValue.Open at 160f
      },
    )
  }
  val reading = state.line()
  SideEffect { onState(reading) }
  Box(Modifier.size(200.dp).background(Color(0xFFEADDFF))) {
    if (show) {
      Box(
        Modifier.size(100.dp)
          .offset(y = (if (state.offset.isNaN()) 0f else state.offset).dp)
          .anchoredDraggable(state, Orientation.Vertical)
          .background(Color(0xFF6750A4)),
      )
    }
  }
}

/**
 * A carousel of nine cards on one draggable: each card's layer follows `requireOffset()`, straight for its place and held between two
 * limits for its tilt (`coerceIn`, `abs`). The anchors reach 2 496 px, so the cards from the sixth on bend only at offsets outside the
 * range a remote field is usually in; each must still follow the finger.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnchoredCarousel() {
  val step = 312f
  val state = remember {
    AnchoredDraggableState(initialValue = 4, anchors = DraggableAnchors { (0..8).forEach { it at -it * step } })
  }
  Box(Modifier.size(200.dp, 240.dp).anchoredDraggable(state, Orientation.Horizontal)) {
    (0..8).forEach { index ->
      Box(
        Modifier.offset(x = 80.dp, y = (24 * index).dp)
          .graphicsLayer {
            val slots = (state.requireOffset() / step + index).coerceIn(-1.6f, 1.6f)
            translationX = (state.requireOffset() + index * step) * 0.05f
            translationY = abs(slots) * 6f
            rotationZ = slots * 4f
            scaleX = 1f - abs(slots) * 0.1f
          }
          .size(40.dp, 16.dp)
          .background(Color(0xFF6750A4)),
      )
    }
  }
}
