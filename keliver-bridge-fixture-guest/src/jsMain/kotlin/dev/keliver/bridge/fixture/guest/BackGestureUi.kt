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
package dev.keliver.bridge.fixture.guest

import dev.keliver.protocol.Event
import dev.keliver.treehouse.CancellableService
import dev.keliver.treehouse.OnBackGestureCallbackService
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.ui.BackGestureEvent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What a later bundle does and no 0.5.0 one: it asks the host for the back gesture (`keliver.backGesture@1`). It draws nothing;
 * [snapshotState] answers with what it was told, one line for each call.
 */
internal class BackGestureUi : ZiplineTreehouseUi {
  private val told = mutableListOf<String>()
  private var registration: CancellableService? = null

  override fun start(host: ZiplineTreehouseUi.Host) {
    registration = host.addOnBackGestureCallback(
      object : OnBackGestureCallbackService {
        override val isEnabled = MutableStateFlow(true)

        override fun handleOnBackPressed() {
          told += "pressed"
        }

        override fun handleOnBackStarted(event: BackGestureEvent) {
          told += "started ${event.inWords()}"
        }

        override fun handleOnBackProgressed(event: BackGestureEvent) {
          told += "progressed ${event.inWords()}"
        }

        override fun handleOnBackCancelled() {
          told += "cancelled"
        }
      },
    )
  }

  override fun sendEvent(event: Event) = Unit

  override fun snapshotState() = StateSnapshot(told.joinToString("\n"))

  override fun close() {
    registration?.close()
  }

  private fun BackGestureEvent.inWords() = "$progress edge $swipeEdge ($x, $y)"
}
