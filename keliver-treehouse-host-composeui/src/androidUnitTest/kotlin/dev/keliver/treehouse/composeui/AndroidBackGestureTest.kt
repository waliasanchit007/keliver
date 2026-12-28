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

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback as AndroidOnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.OnBackPressedCallback
import kotlin.test.Test
import kotlin.test.assertEquals

/** A back gesture from androidx's real dispatcher to a guest's callback, through the [BackGate] as shipped. */
class AndroidBackGestureTest {
  private val log = mutableListOf<String>()
  private val activity = OnBackPressedDispatcher { log += "activity" }
  private val changes = MainThreadChanges(isMainThread = { true }, post = { error("every change here is the main thread's") })
  private val gate = BackGate(activity.asKeliver(changes) { 2f }, open = true)

  private inner class Guest(private val name: String, enabled: Boolean = true) : OnBackPressedCallback(enabled) {
    override fun handleOnBackPressed() {
      log += "$name pressed"
    }

    override fun handleOnBackStarted(event: BackGestureEvent) {
      log += "$name started ${event.progress}"
    }

    override fun handleOnBackProgressed(event: BackGestureEvent) {
      log += "$name at ${event.progress} edge ${event.swipeEdge} (${event.x}, ${event.y})"
    }

    override fun handleOnBackCancelled() {
      log += "$name cancelled"
    }
  }

  private fun event(progress: Float, x: Float = 100f) = BackEventCompat(x, 40f, progress, BackEventCompat.EDGE_RIGHT)

  @Test fun theGuestFollowsTheFingerInDpAndIsPressedAtTheEnd() {
    gate.addCallback(Guest("guest"))
    activity.dispatchOnBackStarted(event(0f))
    activity.dispatchOnBackProgressed(event(0.25f))
    activity.onBackPressed()
    assertEquals(listOf("guest started 0.0", "guest at 0.25 edge 1 (50.0, 20.0)", "guest pressed"), log)
  }

  @Test fun aGestureTakenBackIsCancelled() {
    gate.addCallback(Guest("guest"))
    activity.dispatchOnBackStarted(event(0f))
    activity.dispatchOnBackCancelled()
    assertEquals(listOf("guest started 0.0", "guest cancelled"), log)
  }

  /** The navigation bar's button (NaN, which JSON cannot carry to the guest, and an edge) and a Back key (0, 0 and no edge). */
  @Test fun aBackThatIsNoTouchHasNoPlaceAndNoEdge() {
    gate.addCallback(Guest("guest"))
    for (noTouch in listOf(BackEventCompat(Float.NaN, Float.NaN, Float.NaN, BackEventCompat.EDGE_LEFT), BackEventCompat(0f, 0f, 0f, 2))) {
      activity.dispatchOnBackStarted(noTouch)
      activity.dispatchOnBackProgressed(noTouch)
      activity.onBackPressed()
      assertEquals(listOf("guest started 0.0", "guest at 0.0 edge 2 (null, null)", "guest pressed"), log)
      log.clear()
    }
  }

  /** An embedded host: the app's own screens beneath (Compose Navigation, say) have the gesture when the guest cannot pop. */
  @Test fun aGuestThatCannotPopLeavesTheGestureToTheAppAroundIt() {
    activity.addCallback(
      object : AndroidOnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          log += "app pressed"
        }

        override fun handleOnBackStarted(backEvent: BackEventCompat) {
          log += "app started"
        }
      },
    )
    val guest = Guest("guest", enabled = false)
    gate.addCallback(guest)
    activity.dispatchOnBackStarted(event(0f))
    activity.onBackPressed()
    guest.isEnabled = true
    activity.dispatchOnBackStarted(event(0f))
    activity.onBackPressed()
    assertEquals(listOf("app started", "app pressed", "guest started 0.0", "guest pressed"), log)
  }

  /**
   * Two quick backs: the second gesture starts before the guest has said that the first one took it to its root. androidx has given
   * the gesture to the guest's callback for good, so the press comes there, and must not be lost.
   */
  @Test fun aBackWhoseGuestWasDisabledDuringTheGestureGoesToTheActivity() {
    val guest = Guest("guest")
    gate.addCallback(guest)
    activity.dispatchOnBackStarted(event(0f))
    guest.isEnabled = false
    activity.onBackPressed()
    assertEquals(listOf("guest started 0.0", "guest cancelled", "activity"), log)
  }

  /** The same, embedded: the app's own screens beneath have the back, once. */
  @Test fun aBackWhoseGuestWasDisabledDuringTheGestureGoesToTheAppAroundIt() {
    activity.addCallback(
      object : AndroidOnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          log += "app pressed"
        }
      },
    )
    val guest = Guest("guest")
    gate.addCallback(guest)
    activity.dispatchOnBackStarted(event(0f))
    guest.isEnabled = false
    activity.onBackPressed()
    assertEquals(listOf("guest started 0.0", "guest cancelled", "app pressed"), log)
  }

  /** Content covered during the gesture (its gate closes): the content on top has the back. */
  @Test fun aBackWhoseGateClosedDuringTheGestureGoesToWhoeverIsOpen() {
    val top = BackGate(activity.asKeliver(changes) { 2f }, open = false)
    top.addCallback(Guest("top"))
    gate.addCallback(Guest("guest"))
    activity.dispatchOnBackStarted(event(0f))
    gate.open = false
    top.open = true
    activity.onBackPressed()
    assertEquals(listOf("guest started 0.0", "guest cancelled", "top pressed"), log)
  }
}
