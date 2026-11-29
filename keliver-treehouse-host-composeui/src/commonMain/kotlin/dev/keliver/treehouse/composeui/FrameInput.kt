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
@file:OptIn(KeliverFrameFoldApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import dev.keliver.treehouse.FrameObserver
import dev.keliver.treehouse.KeliverFrameFoldApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The root observer of NF5's condition 4 (docs/SHOW_BEFORE_COMPUTE.md 2.3): the first touch, mouse
 * press or wheel, key or focus event inside the content calls [FrameObserver.inputSeen]. It consumes
 * nothing: the pointer observer runs in the initial pass, before any child, and the key observer in
 * the preview pass, and both pass the event on. Text input needs focus first, so the focus observer
 * covers it.
 */
internal fun Modifier.observeFrameInput(observer: FrameObserver): Modifier =
  this
    .pointerInput(observer) {
      awaitPointerEventScope {
        while (true) {
          val event = awaitPointerEvent(PointerEventPass.Initial)
          if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) {
            observer.inputSeen()
          }
        }
      }
    }
    .onPreviewKeyEvent {
      observer.inputSeen()
      false
    }
    .onFocusChanged { if (it.hasFocus) observer.inputSeen() }

/** Ready batches in a row (each restarts the two-frame wait) before the watch reports starvation. */
internal const val MAX_LAYOUT_RESTARTS = 30

/**
 * Calls [FrameObserver.laidOut] after the layout pass that follows a ready edge: whenever the
 * observer says it wants one ([FrameObserver.layoutWanted]), it waits two frames (the first
 * recomposes and lays out what the batch changed, the second starts after that layout) and then asks.
 * A newer request restarts the wait, so the decision is always taken after the latest batch's layout.
 * After [maxRestarts] requests in a row with no decision (a guest that sends a batch every frame or
 * two) the watch gives up and tells the observer ([FrameObserver.layoutStarved]), which reports it.
 * Nothing ticks while no ready edge is waiting.
 */
@Composable
internal fun FrameLayoutWatch(observer: FrameObserver, maxRestarts: Int = MAX_LAYOUT_RESTARTS) {
  val scope = rememberCoroutineScope()
  DisposableEffect(observer, scope) {
    var waiting: Job? = null
    var restarts = 0
    observer.layoutWanted = {
      waiting?.cancel()
      if (++restarts > maxRestarts) {
        waiting = null
        restarts = 0
        observer.layoutStarved()
      } else {
        waiting = scope.launch {
          androidx.compose.runtime.withFrameNanos { }
          androidx.compose.runtime.withFrameNanos { }
          restarts = 0
          observer.laidOut()
        }
      }
    }
    onDispose {
      observer.layoutWanted = null
      waiting?.cancel()
    }
  }
}
