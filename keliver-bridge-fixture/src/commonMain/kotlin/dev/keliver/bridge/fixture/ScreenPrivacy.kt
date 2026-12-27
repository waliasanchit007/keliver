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
package dev.keliver.bridge.fixture

import dev.keliver.bridge.BridgeCallFailed
import dev.keliver.bridge.api.KeliverBridge
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// The recipe of docs/BRIDGES_HOWTO.md, "Hide the content of some screens only", as an app writes it:
// the bridge, and the guest's count of the private screens that are open.

@KeliverBridge(name = "ScreenPrivacy", version = 1)
interface ScreenPrivacy {
  /** Hides the app's content outside the app, or stops hiding it. Returns once that is so. */
  suspend fun hideContent(hide: Boolean)
}

/** The private screens that are open. One for the guest: two screens overlap while one replaces the other. */
class PrivateScreens(private val privacy: ScreenPrivacy) {
  private var open = 0
  private val turn = Mutex()

  /**
   * Runs for as long as a private screen is open. Calls [hidden] once the host hides the content:
   * draw the screen's content from then on. Throws [BridgeCallFailed] when the host did not do it.
   */
  suspend fun whileOpen(hidden: () -> Unit): Nothing {
    open++
    try {
      tell()
      hidden()
      awaitCancellation()
    } finally {
      open--
      withContext(NonCancellable) {
        try {
          tell()
        } catch (_: BridgeCallFailed) {
          // The content stays hidden, until the next private screen is left.
        }
      }
    }
  }

  /** One call at a time, each with the newest count, so the last one the host hears is right. */
  private suspend fun tell() = turn.withLock { privacy.hideContent(open > 0) }
}
