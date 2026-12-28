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
package dev.keliver.widget

import android.os.Looper
import androidx.core.os.HandlerCompat
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Changes to androidx's back dispatcher, made on the main thread only and in the order they were asked for: a Treehouse guest asks on
 * its Zipline thread. A copy of keliver-treehouse-host-composeui's class, which says why; one for the process.
 */
internal object MainThreadChanges {
  private val waiting = ConcurrentLinkedQueue<() -> Unit>()

  /** At once on the main thread, soon from another one, which never waits for it. */
  fun run(change: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
      runWaiting()
      change()
    } else {
      waiting += change
      HandlerCompat.createAsync(Looper.getMainLooper()).post { runWaiting() }
    }
  }

  /** Makes the changes that wait. Whether there were any. Main thread. */
  fun runWaiting(): Boolean {
    var any = false
    while (true) {
      val change = waiting.poll() ?: return any
      any = true
      change()
    }
  }
}
