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
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dev.keliver.ui.BackGestureEvent
import kotlin.concurrent.thread
import kotlin.test.Test

class BackGateTest {
  private val platform = FakePlatformBackDispatcher()

  @Test
  fun closedGateSendsBackPastTheGuestToTheHostBeneath() {
    platform.addCallback(platform.hostCallback("screen beneath"))
    val gate = BackGate(platform, open = false)
    gate.addCallback(GuestBackHandler("guest", enabled = true, platform.received))

    platform.back()

    assertThat(platform.received).containsExactly("screen beneath")
  }

  @Test
  fun closedGateWithNothingBeneathGoesToTheActivity() {
    val gate = BackGate(platform, open = false)
    gate.addCallback(GuestBackHandler("guest", enabled = true, platform.received))

    platform.back()

    assertThat(platform.received).containsExactly("activity")
  }

  @Test
  fun openGateIsTheGuestsBackAsWithoutAGate() {
    platform.addCallback(platform.hostCallback("screen beneath"))
    val gate = BackGate(platform, open = true)
    val guest = GuestBackHandler("guest", enabled = true, platform.received)
    gate.addCallback(guest)

    platform.back()
    guest.isEnabled = false
    platform.back()

    assertThat(platform.received).containsExactly("guest", "screen beneath")
  }

  @Test
  fun openingTheGateEnablesExactlyTheCallbacksTheGuestHasEnabled() {
    val gate = BackGate(platform, open = false)
    val first = GuestBackHandler("first", enabled = true, platform.received)
    val second = GuestBackHandler("second", enabled = false, platform.received)
    gate.addCallback(first)
    gate.addCallback(second)
    platform.back()

    gate.open = true
    platform.back() // second is disabled: the guest's first handler takes it
    second.isEnabled = true
    platform.back() // the guest's order holds: the one it registered last

    assertThat(platform.received).containsExactly("activity", "first", "second")
  }

  @Test
  fun guestChangesWhileClosedNeverReachThePlatform() {
    val gate = BackGate(platform, open = false)
    val guest = GuestBackHandler("guest", enabled = false, platform.received)
    gate.addCallback(guest)

    guest.isEnabled = true
    assertThat(platform.registered.single().isEnabled).isFalse()
    platform.back()
    gate.open = true
    assertThat(platform.registered.single().isEnabled).isTrue()

    assertThat(platform.received).containsExactly("activity")
  }

  @Test
  fun closingTheGateAgainDisablesIt() {
    val gate = BackGate(platform, open = true)
    gate.addCallback(GuestBackHandler("guest", enabled = true, platform.received))

    gate.open = false
    platform.back()

    assertThat(platform.received).containsExactly("activity")
  }

  @Test
  fun aPressThePlatformAlreadyRoutedNeverReachesAClosedGuest() {
    val gate = BackGate(platform, open = true)
    gate.addCallback(GuestBackHandler("guest", enabled = true, platform.received))
    val routed = platform.registered.single()

    gate.open = false
    routed.handleOnBackPressed() // a platform that picked its target before the gate closed

    assertThat(platform.received).isEmpty()
  }

  /** The gesture's hooks: a guest told of a start hears exactly one end, whatever happens to the gate meanwhile. */
  @Test
  fun aGestureEndsForTheGuestWhenTheGateCloses() {
    val gate = BackGate(platform, open = true)
    val guest = GuestBackHandler("guest", enabled = true, platform.received, gestures = true)
    gate.addCallback(guest)
    val routed = platform.registered.single()
    val event = BackGestureEvent(progress = 0.5f, swipeEdge = BackGestureEvent.EDGE_LEFT)

    routed.handleOnBackStarted(event)
    routed.handleOnBackProgressed(event)
    gate.open = false
    routed.handleOnBackProgressed(event)
    routed.handleOnBackProgressed(event)
    routed.handleOnBackPressed()
    assertThat(platform.received).containsExactly("guest started", "guest at 0.5", "guest cancelled")

    // One that began while the gate was closed is not the guest's, though the gate opens during it: only the press is, as before.
    platform.received.clear()
    routed.handleOnBackStarted(event)
    gate.open = true
    routed.handleOnBackProgressed(event)
    routed.handleOnBackCancelled()
    assertThat(platform.received).isEmpty()
    routed.handleOnBackPressed()
    assertThat(platform.received).containsExactly("guest")
  }

  @Test
  fun cancelRemovesTheCallbackAndForgetsTheGuest() {
    val gate = BackGate(platform, open = true)
    val guest = GuestBackHandler("guest", enabled = true, platform.received)
    val registration = gate.addCallback(guest)

    registration.cancel()

    assertThat(platform.registered).isEmpty()
    assertThat(guest.enabledChangedCallback).isNull()
    gate.open = false
    gate.open = true
    platform.back()
    assertThat(platform.received).containsExactly("activity")
  }

  /**
   * Review of #316, M1: the swap shows the hidden app (the UI thread opens its gate) just as its
   * guest registers a handler (the Zipline thread). The gate opens after Android's wrapper read the
   * callback's state and before it listens: the platform must still end enabled.
   */
  @Test
  fun aGateOpenedWhileTheWrapperRegistersTheCallbackStillReachesThePlatform() {
    val android = FakeAndroidBackDispatcher()
    val gate = BackGate(android, open = false)
    android.betweenReadAndListen = { gate.open = true }

    gate.addCallback(GuestBackHandler("guest", enabled = true, android.received))
    android.back()

    assertThat(android.registered.single().isEnabled).isTrue()
    assertThat(android.received).containsExactly("guest")
  }

  /** M1's other direction: a stale enabled platform callback would swallow every press. */
  @Test
  fun aGateClosedWhileTheWrapperRegistersTheCallbackStillReachesThePlatform() {
    val android = FakeAndroidBackDispatcher()
    val gate = BackGate(android, open = true)
    android.betweenReadAndListen = { gate.open = false }

    gate.addCallback(GuestBackHandler("guest", enabled = true, android.received))
    android.back()

    assertThat(android.registered.single().isEnabled).isFalse()
    assertThat(android.received).containsExactly("activity")
  }

  /** The guest enables its handler in the same window (its own `BackHandler(enabled)` changing). */
  @Test
  fun aGuestChangeWhileTheWrapperRegistersTheCallbackStillReachesThePlatform() {
    val android = FakeAndroidBackDispatcher()
    val gate = BackGate(android, open = true)
    val guest = GuestBackHandler("guest", enabled = false, android.received)
    android.betweenReadAndListen = { guest.isEnabled = true }

    gate.addCallback(guest)
    android.back()

    assertThat(android.registered.single().isEnabled).isTrue()
    assertThat(android.received).containsExactly("guest")
  }

  /** As above, with real threads: the guest registers and toggles while the UI thread flips the gate. */
  @Test
  fun theWrappersCallbacksAgreeWithTheGateAndTheGuestsWhileTheyRegister() {
    repeat(200) { round ->
      val android = FakeAndroidBackDispatcher()
      val gate = BackGate(android, open = round % 2 == 0)
      android.betweenReadAndListen = { Thread.yield() }
      val guests = List(20) { GuestBackHandler("guest $it", enabled = (round + it) % 3 == 0, android.received) }
      val zipline = thread {
        for (guest in guests) {
          gate.addCallback(guest)
          guest.isEnabled = !guest.isEnabled
        }
      }
      val ui = thread { repeat(200) { gate.open = !gate.open } }
      zipline.join()
      ui.join()
      // One thread registered them, in order: the platform holds them in the same order.
      assertThat(android.registered.size).isEqualTo(guests.size)
      for ((platformCallback, guest) in android.registered.zip(guests)) {
        assertThat(platformCallback.isEnabled, "round $round, ${guest.name}").isEqualTo(gate.open && guest.isEnabled)
      }
    }
  }

  /** `CoveredBack` on Android: the content around this one is covered, or shown again. */
  @Test
  fun movingTakesEveryCallbackAlongOnceInOrderAndEnabledAsItWas() {
    val other = FakeAndroidBackDispatcher()
    val android = FakeAndroidBackDispatcher()
    val gate = BackGate(android, open = true)
    val guests = listOf(true, true, false).mapIndexed { i, enabled -> GuestBackHandler("$i", enabled, other.received) }
    val registrations = guests.map { gate.addCallback(it) }

    gate.moveTo(other)
    assertThat(android.registered).isEmpty()
    assertThat(other.registered.map { it.isEnabled }).containsExactly(true, true, false)
    other.back()
    guests[2].isEnabled = true
    other.back()
    guests[2].isEnabled = false
    guests[1].isEnabled = false
    other.back()
    gate.open = false
    other.back()
    assertThat(other.received).containsExactly("1", "2", "0", "activity")

    registrations.forEach { it.cancel() }
    assertThat(other.registered).isEmpty()
    gate.moveTo(android)
    assertThat(android.registered).isEmpty()
  }

  @Test
  fun movingToTheSameDispatcherRegistersNothingAgain() {
    val gate = BackGate(platform, open = true)
    gate.addCallback(GuestBackHandler("guest", enabled = true, platform.received))
    val before = platform.registered.single()
    val android = FakeAndroidBackDispatcher()
    val wrapped = BackGate(android, open = true)
    wrapped.addCallback(GuestBackHandler("guest", enabled = true, android.received))
    val wrappedBefore = android.registered.single()

    gate.moveTo(platform)
    wrapped.moveTo(android)

    assertThat(platform.registered.single() === before).isTrue()
    // The wrapper makes a new platform callback for each registration: the same one is no second registration.
    assertThat(android.registered.single() === wrappedBefore).isTrue()
  }

  @Test
  fun aGestureEndsForTheGuestWhenItsCallbackMoves() {
    val gate = BackGate(platform, open = true)
    gate.addCallback(GuestBackHandler("guest", enabled = true, platform.received, gestures = true))
    val routed = platform.registered.single()
    val event = BackGestureEvent(progress = 0.5f, swipeEdge = BackGestureEvent.EDGE_LEFT)

    routed.handleOnBackStarted(event)
    gate.moveTo(FakeAndroidBackDispatcher())
    routed.handleOnBackProgressed(event)
    routed.handleOnBackCancelled()

    assertThat(platform.received).containsExactly("guest started", "guest cancelled")
  }

  /** The guest enables its handler while the wrapper of the new dispatcher registers it. */
  @Test
  fun aGuestChangeWhileItsCallbackMovesStillReachesThePlatform() {
    for (enabled in listOf(true, false)) {
      val android = FakeAndroidBackDispatcher()
      val gate = BackGate(platform, open = true)
      val guest = GuestBackHandler("guest", enabled = !enabled, android.received)
      gate.addCallback(guest)
      android.betweenReadAndListen = { guest.isEnabled = enabled }

      gate.moveTo(android)

      assertThat(android.registered.single().isEnabled).isEqualTo(enabled)
    }
  }

  /** The guest registers, toggles and removes on its thread while the UI thread moves the gate and opens and closes it. */
  @Test
  fun callbacksRegisteredDuringMovesEndOnTheCurrentDispatcherOnceAndInOrder() {
    repeat(200) { round ->
      val dispatchers = List(2) { FakeAndroidBackDispatcher() }
      for (dispatcher in dispatchers) dispatcher.betweenReadAndListen = { Thread.yield() }
      val gate = BackGate(dispatchers[0], open = true)
      val guests = List(20) { GuestBackHandler("guest $it", enabled = (round + it) % 3 == 0, dispatchers[0].received) }
      val zipline = thread {
        val registrations = guests.map { guest -> gate.addCallback(guest).also { guest.isEnabled = !guest.isEnabled } }
        registrations.filterIndexed { i, _ -> i % 4 == 0 }.forEach { it.cancel() }
      }
      val ui = thread {
        repeat(51) {
          gate.moveTo(dispatchers[(it + 1) % 2])
          gate.open = !gate.open
        }
      }
      zipline.join()
      ui.join()
      val left = guests.filterIndexed { i, _ -> i % 4 != 0 }
      assertThat(dispatchers[0].registered, "round $round").isEmpty()
      assertThat(dispatchers[1].registered.map { it.isEnabled }, "round $round").isEqualTo(left.map { gate.open && it.isEnabled })
      // Each in its place: only the guest that is enabled alone takes the back.
      gate.open = true
      for (guest in left) guest.isEnabled = false
      for ((platformCallback, guest) in dispatchers[1].registered.zip(left)) {
        guest.isEnabled = true
        assertThat(platformCallback.isEnabled, "round $round, ${guest.name}").isTrue()
        guest.isEnabled = false
      }
    }
  }

  /** Treehouse changes a guest's callbacks on its Zipline thread while the UI thread opens the gate. */
  @Test
  fun theLastWriteAgreesWithTheGateAndTheGuestAcrossThreads() {
    repeat(200) { round ->
      val platform = FakePlatformBackDispatcher()
      val gate = BackGate(platform, open = round % 2 == 0)
      val guest = GuestBackHandler("guest", enabled = round % 3 == 0, platform.received)
      gate.addCallback(guest)
      val zipline = thread { repeat(500) { guest.isEnabled = !guest.isEnabled } }
      val ui = thread { repeat(500) { gate.open = !gate.open } }
      zipline.join()
      ui.join()
      assertThat(platform.registered.single().isEnabled, "round $round").isEqualTo(gate.open && guest.isEnabled)
    }
  }
}
