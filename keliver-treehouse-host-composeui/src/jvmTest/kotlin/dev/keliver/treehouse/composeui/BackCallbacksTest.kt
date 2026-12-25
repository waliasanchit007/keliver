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

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dev.keliver.ui.BackGestureEvent
import kotlin.concurrent.thread
import kotlin.test.Test

/** The guest's back on a platform without a dispatcher of its own (iOS): [BackCallbacks], and behind the [BackGate] as shipped. */
class BackCallbacksTest {
  private val gesture = mutableListOf<Boolean>()
  private val received = mutableListOf<String>()
  private val callbacks = BackCallbacks { gesture += it }

  private fun handler(name: String, enabled: Boolean = true) = GuestBackHandler(name, enabled, received)

  @Test fun theNewestEnabledCallbackTakesTheBack() {
    val list = handler("list")
    val form = handler("form")
    callbacks.addCallback(list)
    callbacks.addCallback(form)
    assertThat(callbacks.back()).isEqualTo(true)
    form.isEnabled = false
    assertThat(callbacks.back()).isEqualTo(true)
    list.isEnabled = false
    assertThat(callbacks.back()).isEqualTo(false)
    assertThat(received).containsExactly("form", "list")
  }

  @Test fun theGestureIsOnOnlyWhileACallbackIsEnabled() {
    val list = handler("list", enabled = false)
    callbacks.addCallback(list)
    assertThat(gesture).isEmpty()
    list.isEnabled = true
    val form = callbacks.addCallback(handler("form"))
    list.isEnabled = false
    assertThat(gesture).containsExactly(true)
    form.cancel()
    assertThat(gesture).containsExactly(true, false)
  }

  @Test fun aCancelledCallbackTakesNothingAndTurnsNothingOn() {
    val form = handler("form")
    callbacks.addCallback(form).cancel()
    form.isEnabled = false
    form.isEnabled = true
    assertThat(callbacks.back()).isEqualTo(false)
    assertThat(gesture).containsExactly(true, false)
  }

  @Test fun aContentComposedHiddenTurnsNothingOn() {
    val gate = BackGate(callbacks, open = false)
    gate.addCallback(handler("form"))
    assertThat(gesture).isEmpty()
    gate.open = true
    assertThat(callbacks.back()).isEqualTo(true)
    gate.open = false
    assertThat(callbacks.back()).isEqualTo(false)
    assertThat(gesture).containsExactly(true, false)
    assertThat(received).containsExactly("form")
  }

  @Test fun theSwipeIsTheNewestEnabledCallbacksUntilItEnds() {
    val list = GuestBackHandler("list", true, received, gestures = true)
    val form = GuestBackHandler("form", true, received, gestures = true)
    callbacks.addCallback(list)
    callbacks.addCallback(form)
    callbacks.started(event(0f))
    callbacks.progressed(event(0.5f))
    callbacks.back()
    callbacks.started(event(0f))
    callbacks.cancelled()
    callbacks.cancelled()
    callbacks.progressed(event(0.5f))
    assertThat(received).containsExactly("form started", "form at 0.5", "form", "form started", "form cancelled")

    // The one that followed the finger is disabled before it lifts: the back is the next one's, as without a gesture.
    received.clear()
    callbacks.started(event(0f))
    form.isEnabled = false
    assertThat(callbacks.back()).isEqualTo(true)
    assertThat(received).containsExactly("form started", "form cancelled", "list")
  }

  private fun event(progress: Float) = BackGestureEvent(progress, BackGestureEvent.EDGE_LEFT)

  @Test fun changesFromSeveralThreadsEndInAgreementWithTheCallbacks() {
    val handlers = List(4) { handler("$it", enabled = false) }
    handlers.forEach { callbacks.addCallback(it) }
    handlers.map { handler ->
      thread { repeat(501) { handler.isEnabled = it % 2 == 0 } } // the last leaves it enabled
    }.forEach { it.join() }
    assertThat(gesture.last()).isEqualTo(true)
    // Each piece of news differs from the one before, so none was lost or told twice.
    assertThat(gesture.zipWithNext().count { (a, b) -> a == b }).isEqualTo(0)
    handlers.forEach { it.isEnabled = false }
    assertThat(gesture.last()).isEqualTo(false)
  }

  @Test fun aSwipeIsABackWhenItIsAFlickOrADragThatDidNotTurnBack() {
    assertThat(isBackSwipe(distance = 20.0, velocity = 900.0)).isEqualTo(true)
    assertThat(isBackSwipe(distance = 150.0, velocity = 0.0)).isEqualTo(true)
    assertThat(isBackSwipe(distance = 20.0, velocity = 50.0)).isEqualTo(false)
    assertThat(isBackSwipe(distance = 150.0, velocity = -900.0)).isEqualTo(false)
  }
}
