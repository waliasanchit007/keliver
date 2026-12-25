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

@Composable
internal actual fun platformOnBackPressedDispatcher(): RedwoodOnBackPressedDispatcher {
  val delegate = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
  val density = rememberUpdatedState(LocalDensity.current.density)
  return remember(delegate) { delegate.asKeliver { density.value } }
}

internal fun AndroidOnBackPressedDispatcher.asKeliver(density: () -> Float) = object : RedwoodOnBackPressedDispatcher {
  override fun addCallback(onBackPressedCallback: RedwoodOnBackPressedCallback): Cancellable {
    val androidOnBackPressedCallback = onBackPressedCallback.toAndroid(density)
    onBackPressedCallback.enabledChangedCallback = {
      androidOnBackPressedCallback.isEnabled = onBackPressedCallback.isEnabled
    }
    this@asKeliver.addCallback(androidOnBackPressedCallback)
    return object : Cancellable {
      override fun cancel() {
        onBackPressedCallback.enabledChangedCallback = null
        androidOnBackPressedCallback.remove()
      }
    }
  }
}

private fun RedwoodOnBackPressedCallback.toAndroid(density: () -> Float): AndroidOnBackPressedCallback =
  object : AndroidOnBackPressedCallback(this@toAndroid.isEnabled) {
    override fun handleOnBackPressed() {
      this@toAndroid.handleOnBackPressed()
    }

    // From Android 14 (API 34), when the app has the system's predictive back on (docs/DEVICE_HOST.md, "Predictive back").
    override fun handleOnBackStarted(backEvent: BackEventCompat) {
      this@toAndroid.handleOnBackStarted(backEvent.toKeliver(density()))
    }

    override fun handleOnBackProgressed(backEvent: BackEventCompat) {
      this@toAndroid.handleOnBackProgressed(backEvent.toKeliver(density()))
    }

    override fun handleOnBackCancelled() {
      this@toAndroid.handleOnBackCancelled()
    }
  }

/** Android says NaN for the place of a back that is a button's press. */
private fun BackEventCompat.toKeliver(density: Float) = BackGestureEvent(
  progress = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f),
  swipeEdge = swipeEdge,
  x = if (touchX.isNaN()) null else touchX / density,
  y = if (touchY.isNaN()) null else touchY / density,
)
