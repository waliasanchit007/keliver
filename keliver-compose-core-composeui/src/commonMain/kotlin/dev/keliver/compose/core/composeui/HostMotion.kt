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
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import dev.keliver.RedwoodCodegenApi
import dev.keliver.widget.compose.LocalHostInput
import kotlinx.coroutines.flow.collectLatest

/**
 * NF5 B3b follow-up: the motion a window makes of its own is "user input active" while it moves, as a scroll container's is. A window
 * the generator knows (`isWindow`) registers what it owns with the host's [dev.keliver.widget.compose.HostInput]; nothing is registered
 * where the host has none. Used by generated renderers only; an app author writes nothing.
 */
@Composable
@RedwoodCodegenApi
public fun RegisterHostScroll(isMoving: () -> Boolean) {
  val input = LocalHostInput.current ?: return
  val current by rememberUpdatedState(isMoving)
  DisposableEffect(input) {
    val registration = input.registerScroll { current() }
    onDispose { registration.close() }
  }
}

/**
 * A sheet's own drag (from its handle) and the settle after it: the sheet's offset changes while it is OPEN (its first slide in and
 * a hide are the sheet's own animation, not the user's finger). Moving from the offset's change until two frames after the last one.
 */
@Composable
@RedwoodCodegenApi
public fun RegisterHostSheetMotion(state: SheetState) {
  val input = LocalHostInput.current ?: return
  // Only a motion the user began counts: while a finger is down or just lifted, or already counted as moving. The sheet's own
  // slide in (and a hide the guest asks for) moves with no finger down, and is not user input.
  RegisterHostMotion(offset = { state.offsetOrNaN() }, tracking = { input.active && state.currentValue != SheetValue.Hidden })
}

private fun SheetState.offsetOrNaN(): Float = try {
  requireOffset()
} catch (_: IllegalStateException) {
  Float.NaN
}

/** Moving while [offset] changes (and [tracking] holds when it does) and for two frames after the last change. */
@Composable
internal fun RegisterHostMotion(offset: () -> Float, tracking: () -> Boolean) {
  val input = LocalHostInput.current ?: return
  var moving by remember(input) { mutableStateOf(false) }
  val currentOffset by rememberUpdatedState(offset)
  val currentTracking by rememberUpdatedState(tracking)
  DisposableEffect(input) {
    val registration = input.registerScroll { moving }
    onDispose { registration.close() }
  }
  LaunchedEffect(input) {
    var last = Float.NaN
    snapshotFlow { currentOffset() }.collectLatest { now ->
      val changed = !last.isNaN() && !now.isNaN() && now != last
      last = now
      if (changed && currentTracking()) {
        moving = true
        // Six frames: the settle a lift starts (an animation back, or away) begins a few frames after the finger's own two have gone.
        repeat(6) { withFrameNanos { } }
        moving = false
      }
    }
  }
}
