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

import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher

/**
 * The back callbacks of a platform that keeps none itself (iOS; Android's activity does): a back goes to the newest enabled one
 * ([back]), as on Android. [onEnabledChange] is told whether any is enabled, each time that changes and in the order it changed: the
 * platform's gesture is on only then. It is called on the thread of the change (Treehouse registers and enables callbacks on its
 * Zipline thread) with a lock held, so it must only hand the news on.
 */
internal class BackCallbacks(private val onEnabledChange: (enabled: Boolean) -> Unit) : OnBackPressedDispatcher {
  private val lock = BackGateLock()
  private val callbacks = ArrayList<OnBackPressedCallback>()
  private var enabled = false

  /** How many back swipes have begun, whatever became of them. Main thread. */
  var swipes = 0
    private set

  /** The platform's back swipe took the finger: the content under it loses its gesture ([cancelledByBackSwipe]). Main thread. */
  fun swipeBegan() {
    swipes++
  }

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    // Listening first: a change between the two is then covered by the sync below.
    onBackPressedCallback.enabledChangedCallback = { sync() }
    lock.withLock { callbacks += onBackPressedCallback }
    sync()
    return object : Cancellable {
      override fun cancel() {
        onBackPressedCallback.enabledChangedCallback = null
        lock.withLock { callbacks -= onBackPressedCallback }
        sync()
      }
    }
  }

  /** Who was told of the swipe going on. Main thread, as the four calls below. */
  private var swiped: OnBackPressedCallback? = null

  /** A back: the newest enabled callback takes it. False when none is enabled. */
  fun back(): Boolean {
    val target = newestEnabled()
    if (swiped !== target) cancelled()
    swiped = null
    target?.handleOnBackPressed()
    return target != null
  }

  /** The swipe began: the newest enabled callback follows it, until [back] or [cancelled]. */
  fun started(event: BackGestureEvent) {
    cancelled()
    swiped = newestEnabled()
    swiped?.handleOnBackStarted(event)
  }

  fun progressed(event: BackGestureEvent) {
    swiped?.handleOnBackProgressed(event)
  }

  fun cancelled() {
    swiped?.handleOnBackCancelled()
    swiped = null
  }

  private fun newestEnabled(): OnBackPressedCallback? = lock.withLock { callbacks.lastOrNull { it.isEnabled } }

  private fun sync() {
    lock.withLock {
      val now = callbacks.any { it.isEnabled }
      if (now != enabled) {
        enabled = now
        onEnabledChange(now)
      }
    }
  }
}

/**
 * Whether a pan from the back edge that ended is a back: [distance] it went into the screen and its [velocity] in that direction
 * (negative: back toward the edge), in points and points per second. A flick, or a drag let go without turning back.
 */
internal fun isBackSwipe(distance: Double, velocity: Double): Boolean =
  velocity >= BACK_FLICK_VELOCITY || (distance >= BACK_DRAG_DISTANCE && velocity > -BACK_FLICK_VELOCITY)

private const val BACK_FLICK_VELOCITY = 300.0
private const val BACK_DRAG_DISTANCE = 60.0
