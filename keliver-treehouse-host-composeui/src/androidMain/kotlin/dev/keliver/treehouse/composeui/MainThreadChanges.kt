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

import android.os.Looper
import androidx.core.os.HandlerCompat
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Changes to androidx's back dispatcher, made on the main thread only and in the order they were asked for. A guest registers, enables
 * and removes its callbacks on Treehouse's Zipline thread, and androidx's dispatcher is for the main thread: its list of callbacks has
 * no lock (activity 1.10.1, `OnBackPressedDispatcher`: `@MainThread`, a plain `ArrayDeque`).
 *
 * A change from another thread waits in one queue for the main thread, which takes them all before it makes a change of its own, and
 * before a callback handles a back ([runWaiting]). The other thread never waits: the main thread may be waiting for a lock it holds.
 *
 * keliver-widget has a copy, for `RedwoodLayout`: neither module has a place for the other's internals.
 */
internal class MainThreadChanges(
  private val isMainThread: () -> Boolean,
  private val post: (Runnable) -> Unit,
) {
  private val waiting = ConcurrentLinkedQueue<() -> Unit>()

  /** At once on the main thread, soon from another one. */
  fun run(change: () -> Unit) {
    if (isMainThread()) {
      runWaiting()
      change()
    } else {
      waiting += change
      post { runWaiting() }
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

  companion object {
    /** One for the process, so that the order holds across the contents and the dispatchers of a screen. */
    val android = MainThreadChanges(
      isMainThread = { Looper.myLooper() == Looper.getMainLooper() },
      // Async, as the main dispatcher's own messages: a frame that is due does not hold it up.
      post = { HandlerCompat.createAsync(Looper.getMainLooper()).post(it) },
    )
  }
}
