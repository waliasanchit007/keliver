/*
 * Copyright (C) 2023 Square, Inc.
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

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback as AndroidOnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher as AndroidOnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback as RedwoodOnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher as RedwoodOnBackPressedDispatcher
import dev.keliver.ui.Size

internal actual fun platformScreenSize(): Size? = null

@Composable
internal actual fun platformOnBackPressedDispatcher(): RedwoodOnBackPressedDispatcher {
  val delegate = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
  val density = rememberUpdatedState(LocalDensity.current.density)
  return remember(delegate) { delegate.asKeliver { density.value } }
}

/** Its callbacks may be added, enabled and removed on any thread; androidx's dispatcher sees the main thread only ([changes]). */
internal fun AndroidOnBackPressedDispatcher.asKeliver(
  changes: MainThreadChanges = MainThreadChanges.android,
  density: () -> Float,
) = object : RedwoodOnBackPressedDispatcher {
  override fun addCallback(onBackPressedCallback: RedwoodOnBackPressedCallback): Cancellable {
    val callback = AndroidCallback(onBackPressedCallback, this@asKeliver, changes, density)
    onBackPressedCallback.enabledChangedCallback = { changes.run(callback::update) }
    changes.run {
      callback.update()
      if (!callback.removed) this@asKeliver.addCallback(callback)
    }
    return object : Cancellable {
      override fun cancel() {
        onBackPressedCallback.enabledChangedCallback = null
        callback.removed = true
        changes.run {
          callback.update()
          callback.remove()
        }
      }
    }
  }
}

/** What androidx's [dispatcher] holds for [guest]. Main thread, but for [removed]. */
private class AndroidCallback(
  private val guest: RedwoodOnBackPressedCallback,
  private val dispatcher: AndroidOnBackPressedDispatcher,
  private val changes: MainThreadChanges,
  private val density: () -> Float,
) : AndroidOnBackPressedCallback(false) {
  /** True from the moment the guest took its callback back, on any thread: no back is its own any more. */
  @Volatile
  var removed = false

  /** The gesture going on is this callback's. */
  private var following = false

  /** androidx gave this callback a gesture before it knew of all changes: whose the back is, is asked at its end. */
  private var misrouted = false

  /** As the guest has it now. */
  fun update() {
    val enabled = !removed && guest.isEnabled
    if (isEnabled != enabled) isEnabled = enabled
  }

  /**
   * From API 34 androidx picks a back's receiver when the gesture STARTS and never again (activity 1.10.1,
   * `OnBackPressedDispatcher.onBackStarted` and `inProgressCallback`), so this can run after the guest had nothing left to pop, or
   * after the [BackGate] closed. Then the back belongs to whoever is enabled now: androidx has forgotten the gesture by this
   * call, and asking it again picks that one. Without this the person's back would do nothing.
   *
   * The same where changes still waited for the main thread when androidx chose: it is asked again with them made.
   */
  override fun handleOnBackPressed() {
    val outdated = changes.runWaiting() && !following
    update()
    if (!isEnabled || outdated || misrouted) {
      handleOnBackCancelled()
      dispatcher.onBackPressed()
      return
    }
    following = false
    guest.handleOnBackPressed()
  }

  // From Android 14 (API 34), when the app has the system's predictive back on (docs/DEVICE_HOST.md, "Predictive back").
  override fun handleOnBackStarted(backEvent: BackEventCompat) {
    misrouted = changes.runWaiting()
    following = !misrouted
    if (following) guest.handleOnBackStarted(backEvent.toKeliver(density()))
  }

  override fun handleOnBackProgressed(backEvent: BackEventCompat) {
    if (following) guest.handleOnBackProgressed(backEvent.toKeliver(density()))
  }

  override fun handleOnBackCancelled() {
    misrouted = false
    if (!following) return
    following = false
    guest.handleOnBackCancelled()
  }
}

/**
 * A back that is no touch comes in two forms: the navigation bar's button has no place (NaN, `BackEvent.getTouchX`) but may name an
 * edge (`BackTouchTracker` starts with the left one), a Back KEY has no edge but the place 0, 0 (`ViewRootImpl.doOnBackKeyEvent`;
 * all of Android 16's sources). The guest gets one form: neither an edge nor a place.
 */
private fun BackEventCompat.toKeliver(density: Float): BackGestureEvent {
  val touch = swipeEdge != BackGestureEvent.EDGE_NONE && !touchX.isNaN() && !touchY.isNaN()
  return BackGestureEvent(
    progress = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f),
    swipeEdge = if (touch) swipeEdge else BackGestureEvent.EDGE_NONE,
    x = if (touch) touchX / density else null,
    y = if (touch) touchY / density else null,
  )
}
