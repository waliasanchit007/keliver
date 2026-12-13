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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.input.nestedscroll.NestedScrollConnection
import dev.keliver.compose.ui.input.nestedscroll.nestedScroll
import dev.keliver.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation

// MS4-47's same-source samples: `draggable` with `rememberDraggableState`, whose gesture only the host has. The guest copy
// differs only in imports (SameSourceFilesTest.onlyImportsDiffer).

/** Every report of a horizontal drag, in order: each delta, the start position and the release velocity. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun DragRecorder(log: MutableList<String>) {
  Box(
    Modifier.size(200.dp)
      .background(Color(0xFFE8DEF8))
      .draggable(
        state = rememberDraggableState { delta -> log += "delta $delta" },
        orientation = Orientation.Horizontal,
        onDragStarted = { position -> log += "start ${position.x},${position.y}" },
        onDragStopped = { velocity -> log += "stop $velocity" },
      ),
  )
}

/** A vertical drag whose direction is reversed, with deltas only: callbacks left at their defaults are not asked for. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun ReversedDragRecorder(log: MutableList<String>) {
  Box(
    Modifier.size(200.dp)
      .background(Color(0xFFD0BCFF))
      .draggable(
        state = rememberDraggableState { delta -> log += "delta $delta" },
        orientation = Orientation.Vertical,
        reverseDirection = true,
      ),
  )
}

/** The drag's total drives the text below it (the state is the guest's: the text follows one guest frame later). */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun DragReadout() {
  var total by remember { mutableStateOf(0f) }
  Column(Modifier.fillMaxSize().padding(8.dp)) {
    Box(
      Modifier.size(160.dp)
        .background(Color(0xFFE8DEF8))
        .draggable(rememberDraggableState { total += it }, Orientation.Horizontal),
    )
    Text("Dragged ${total.roundToInt()} px")
  }
}

/** A scrolling column under a `nestedScroll` modifier: the connection is the host's (the guest names one the host made). */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun NestedScrollHost(connection: NestedScrollConnection) {
  Box(Modifier.size(200.dp).nestedScroll(connection)) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
      repeat(12) { Box(Modifier.size(50.dp).background(Color(0xFFE8DEF8))) }
    }
  }
}

/** A callback that waits for a frame, as the usual settle after a drag does: it needs the node's frame clock. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun DragSettles(log: MutableList<String>) {
  Box(
    Modifier.size(200.dp)
      .background(Color(0xFFE8DEF8))
      .draggable(
        state = rememberDraggableState { },
        orientation = Orientation.Horizontal,
        onDragStopped = {
          log += "stopped"
          withFrameNanos { }
          log += "settled"
        },
      ),
  )
}

/** A callback still suspended when the modifier leaves the composition: it is cancelled. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun DragCancelled(log: MutableList<String>, present: () -> Boolean) {
  val modifier = if (present()) {
    Modifier.draggable(
      state = rememberDraggableState { },
      orientation = Orientation.Horizontal,
      onDragStarted = {
        log += "started"
        try {
          awaitCancellation()
        } finally {
          log += "cancelled"
        }
      },
    )
  } else {
    Modifier
  }
  Box(Modifier.size(200.dp).background(Color(0xFFE8DEF8)).then(modifier))
}

/**
 * Guest-only (Shimmer is a Keliver extra, with no Compose original): a callback modifier chained on a Shimmer runs in the
 * composition's scope, so it is cancelled when the Shimmer leaves the composition (the review lows of 2026-12-13, item 1).
 */
@OptIn(dev.keliver.compose.KeliverExperimentalApi::class)
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun ShimmerDragCancelled(log: MutableList<String>, present: () -> Boolean) {
  Box(Modifier.size(200.dp)) {
    if (present()) {
      dev.keliver.compose.extras.Shimmer(
        Modifier.size(200.dp).draggable(
          state = rememberDraggableState { },
          orientation = Orientation.Horizontal,
          onDragStarted = {
            log += "started"
            try {
              awaitCancellation()
            } finally {
              log += "cancelled"
            }
          },
        ),
      )
    }
  }
}
