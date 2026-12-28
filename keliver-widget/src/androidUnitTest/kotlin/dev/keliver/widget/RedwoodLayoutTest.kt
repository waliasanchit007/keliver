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
package dev.keliver.widget

import android.os.Looper
import androidx.activity.ComponentActivity
import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import dev.keliver.ui.OnBackPressedCallback
import kotlin.concurrent.thread
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class RedwoodLayoutTest {
  private val activity = Robolectric.buildActivity(ComponentActivity::class.java).resume().visible().get()

  @Test
  fun disabledToEnabledOnBackPressedCallback() {
    val layout = RedwoodLayout(activity, activity.onBackPressedDispatcher)
    val onBackPressedCallback = FakeOnBackPressedCallback(enabled = false)
    layout.onBackPressedDispatcher.addCallback(onBackPressedCallback)
    activity.onBackPressedDispatcher.onBackPressed()
    assertThat(onBackPressedCallback.handleOnBackPressedEvents).hasSize(0)
    onBackPressedCallback.isEnabled = true
    activity.onBackPressedDispatcher.onBackPressed()
    assertThat(onBackPressedCallback.handleOnBackPressedEvents).hasSize(1)
  }

  /** A Treehouse guest changes its callbacks on its own thread. The activity's dispatcher is changed on the main thread, here this one. */
  @Test
  fun changesFromAnotherThreadAreMadeOnTheMainThread() {
    val dispatcher = activity.onBackPressedDispatcher
    val layout = RedwoodLayout(activity, dispatcher)
    val before = dispatcher.hasEnabledCallbacks()
    val below = FakeOnBackPressedCallback(enabled = true)
    val top = FakeOnBackPressedCallback(enabled = true)
    otherThread { layout.onBackPressedDispatcher.addCallback(below) }
    assertThat(dispatcher.hasEnabledCallbacks()).isEqualTo(before)
    shadowOf(Looper.getMainLooper()).idle()
    assertThat(dispatcher.hasEnabledCallbacks()).isEqualTo(true)

    // The main thread has yet to hear of the newer screen, and then of its close: the back is the right one's all the same.
    val registration = otherThread { layout.onBackPressedDispatcher.addCallback(top) }
    dispatcher.onBackPressed()
    assertThat(top.handleOnBackPressedEvents).hasSize(1)
    otherThread { registration.cancel() }
    dispatcher.onBackPressed()
    assertThat(top.handleOnBackPressedEvents).hasSize(1)
    assertThat(below.handleOnBackPressedEvents).hasSize(1)
  }

  private fun <T> otherThread(block: () -> T): T {
    var result: Result<T>? = null
    thread { result = runCatching(block) }.join(10_000)
    return checkNotNull(result) { "it waits for the main thread" }.getOrThrow()
  }
}

private class FakeOnBackPressedCallback(enabled: Boolean) : OnBackPressedCallback(enabled) {
  private val _handleOnBackPressedEvents = ArrayDeque<Unit>()
  val handleOnBackPressedEvents: List<Unit> = _handleOnBackPressedEvents

  override fun handleOnBackPressed() {
    _handleOnBackPressedEvents += Unit
  }
}
