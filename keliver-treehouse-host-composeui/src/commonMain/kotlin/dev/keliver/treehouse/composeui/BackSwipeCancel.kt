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
package dev.keliver.treehouse.composeui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import dev.keliver.ui.OnBackPressedDispatcher

/**
 * A back swipe takes the gesture away from the content under the finger, as Android's does (its content gets a cancel): from the
 * event after the swipe began ([BackCallbacks.swipes]) until every finger is up, the content sees only consumed changes. So a row
 * is not clicked when the finger lifts, and a pager or a slider lets go. A swipe that then turns back and goes nowhere has
 * still taken the gesture. The next touch is the content's again.
 *
 * On iOS Compose usually cancels its own touch before that ([BackGesture]); not when the content was already dragging.
 * Nothing on a platform whose own dispatcher has the back ([dispatcher] is then no [BackCallbacks]).
 */
internal fun Modifier.cancelledByBackSwipe(dispatcher: OnBackPressedDispatcher): Modifier {
  if (dispatcher !is BackCallbacks) return this
  return pointerInput(dispatcher) {
    awaitPointerEventScope {
      var swipesBefore = 0
      var down = false
      while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        if (!down) swipesBefore = dispatcher.swipes
        down = event.changes.any { it.pressed }
        if (dispatcher.swipes != swipesBefore) event.changes.forEach { it.consume() }
      }
    }
  }
}
