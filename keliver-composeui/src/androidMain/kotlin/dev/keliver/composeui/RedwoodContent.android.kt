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
package dev.keliver.composeui

import androidx.activity.OnBackPressedCallback as AndroidOnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher as AndroidOnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback as RedwoodOnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher as RedwoodOnBackPressedDispatcher
import dev.keliver.ui.Size

internal actual fun platformScreenSize(): Size? = null

/** One object for as long as the content lives: the content does not start again when the platform's dispatcher around it changes. */
@Composable
internal actual fun platformOnBackPressedDispatcher(): RedwoodOnBackPressedDispatcher {
  val platform = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
  val dispatcher = remember { MovingBackDispatcher(platform) }
  // Before the effects of the content's widgets: a widget's own handler (an open drawer's) is added again after it, above the content's.
  DisposableEffect(dispatcher, platform) {
    dispatcher.moveTo(platform)
    onDispose {}
  }
  return dispatcher
}

/**
 * The content's callbacks on the platform's dispatcher, which is another one while a [CoveredBack] around the content is covered. UI
 * thread, where [RedwoodContent] runs its composition. (`TreehouseContent` has `BackGate` for this: its guest is on another thread.)
 */
private class MovingBackDispatcher(private var platform: AndroidOnBackPressedDispatcher) : RedwoodOnBackPressedDispatcher {
  private val callbacks = mutableListOf<AndroidOnBackPressedCallback>()

  /** Every callback goes to [dispatcher], as the newest there, in its order and enabled as it is. */
  fun moveTo(dispatcher: AndroidOnBackPressedDispatcher) {
    if (dispatcher === platform) return
    platform = dispatcher
    for (callback in callbacks) callback.remove()
    for (callback in callbacks) dispatcher.addCallback(callback)
  }

  override fun addCallback(onBackPressedCallback: RedwoodOnBackPressedCallback): Cancellable {
    val callback = onBackPressedCallback.toAndroid()
    onBackPressedCallback.enabledChangedCallback = { callback.isEnabled = onBackPressedCallback.isEnabled }
    callbacks += callback
    platform.addCallback(callback)
    return object : Cancellable {
      override fun cancel() {
        onBackPressedCallback.enabledChangedCallback = null
        callbacks -= callback
        callback.remove()
      }
    }
  }
}

private fun RedwoodOnBackPressedCallback.toAndroid(): AndroidOnBackPressedCallback =
  object : AndroidOnBackPressedCallback(this@toAndroid.isEnabled) {
    override fun handleOnBackPressed() {
      this@toAndroid.handleOnBackPressed()
    }
  }
