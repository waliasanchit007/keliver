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
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The back dispatcher a [TreehouseContent] gives its guest: [delegate] (the platform's), behind a
 * gate. While [open] is false every callback the content registered is registered with [delegate]
 * DISABLED, so a back press goes past this content to whatever is below it (the content shown on
 * top, the activity) and reaches none of its guest's handlers. When [open] turns true each
 * callback is enabled again exactly when the guest has it enabled. (NF5 H0: content composed
 * hidden, beneath the content on show.)
 *
 * Treehouse adds callbacks and changes their enabled state on its Zipline thread, while [open]
 * changes on the UI thread. Each change is followed by a [GatedCallback.sync] under one lock, so the
 * last sync sees every change before it and the platform's callback ends in agreement with both.
 * (Android's own dispatcher is for the main thread: its adapter, `asKeliver`, takes the changes there, in order.)
 * That holds only once the platform listens to the callback: a platform wrapper may read
 * a callback's enabled state as it registers it and attach its listener after, and a change in
 * between would be lost. So a callback is registered with [delegate] before anything can change it
 * (it starts disabled, and neither [open] nor its guest reaches it yet), and only then joined to
 * both and synced.
 *
 * [delegate] changes when the content's platform dispatcher does (`CoveredBack` on Android gives covered content one that nothing
 * dispatches to): [moveTo] takes the callbacks along, and the guest keeps this object.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class BackGate(
  delegate: OnBackPressedDispatcher,
  open: Boolean,
) : OnBackPressedDispatcher {
  /** Written on the UI thread with [registrations] held. */
  @Volatile
  private var delegate: OnBackPressedDispatcher = delegate

  private val gated = AtomicReference(emptyList<GatedCallback>())

  /**
   * Held while a callback is registered with [delegate] or moved to another one, so that each is registered with the current one,
   * once. Taken before [lock], never while that is held, and never held while calling into the guest.
   */
  private val registrations = BackGateLock()

  /**
   * Held while one callback's enabled state is decided and written to [delegate]'s callback. That
   * write runs the platform's listener (on Android and on its main thread, androidx's enabled-callbacks
   * update, which can make a binder call from API 33), so a thread that waits for it blocks rather than
   * spins. This class never calls into the guest with it held.
   */
  private val lock = BackGateLock()

  @Volatile
  var open: Boolean = open
    set(value) {
      if (field == value) return
      field = value
      for (callback in gated.load()) callback.sync()
    }

  /**
   * The platform's dispatcher is [dispatcher] from now on. Every callback goes to it, as the newest there and in the order the guest
   * registered them, enabled as it was. A gesture that one of them follows is cancelled for it. Nothing when it is the same one. UI thread.
   */
  fun moveTo(dispatcher: OnBackPressedDispatcher) {
    if (dispatcher === delegate) return
    // Only a callback that follows a gesture tells its guest. Before the lock: the platform cancels the gesture of a callback that is
    // removed, which would call the guest with the lock held.
    for (callback in gated.load()) callback.handleOnBackCancelled()
    registrations.withLock {
      delegate = dispatcher
      val callbacks = gated.load()
      for (callback in callbacks) callback.unregister()
      for (callback in callbacks) {
        callback.register(dispatcher)
        callback.sync()
      }
    }
  }

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    val callback = GatedCallback(onBackPressedCallback)
    registrations.withLock {
      // 1. With the platform first: it reads the callback's state (disabled) and attaches its
      //    listener while nothing else can change that state.
      callback.register(delegate)
      // 2. Then the guest's changes reach it, and (once it is in the list) [open]'s do.
      onBackPressedCallback.enabledChangedCallback = callback.onGuestChanged
      update { it + callback }
    }
    // 3. This sync covers any change before those two.
    callback.sync()
    return object : Cancellable {
      override fun cancel() {
        // Out of the list: from here on no move registers it again.
        val registration = registrations.withLock {
          update { it - callback }
          callback.registration
        }
        if (onBackPressedCallback.enabledChangedCallback === callback.onGuestChanged) {
          onBackPressedCallback.enabledChangedCallback = null
        }
        registration?.cancel()
      }
    }
  }

  private inline fun update(change: (List<GatedCallback>) -> List<GatedCallback>) {
    while (true) {
      val before = gated.load()
      if (gated.compareAndSet(before, change(before))) return
    }
  }

  /** What [delegate] holds for [guest]: enabled only while the gate is open and [guest] is enabled. */
  private inner class GatedCallback(
    private val guest: OnBackPressedCallback,
  ) : OnBackPressedCallback(enabled = false) {
    /** Set on [guest]: its enabled state changed. */
    val onGuestChanged: () -> Unit = { sync() }

    /** With the platform's dispatcher. Read and written with [registrations] held. */
    var registration: Cancellable? = null
      private set

    /** The platform listens to this callback. Until it does the callback stays disabled, whatever the gate and the guest say. */
    @Volatile
    private var listenedTo = false

    private fun wanted() = listenedTo && open && guest.isEnabled

    fun register(dispatcher: OnBackPressedDispatcher) {
      registration = dispatcher.addCallback(this)
      listenedTo = true
    }

    /** Ends disabled: the next dispatcher reads the state before it listens. */
    fun unregister() {
      registration?.cancel()
      registration = null
      listenedTo = false
      sync()
    }

    fun sync() {
      lock.withLock {
        val want = wanted()
        if (isEnabled != want) isEnabled = want
      }
    }

    /** [guest] was told of a gesture that has not ended. UI thread, as the four calls below. */
    private var gesture = false

    override fun handleOnBackPressed() {
      // A press the platform routed here before the gate closed still never reaches the guest: a gesture it knew of is cancelled.
      // Android's adapter has by then passed the press on to whoever is enabled now (asKeliver); iOS picks at the gesture's end.
      if (!wanted()) return handleOnBackCancelled()
      gesture = false
      guest.handleOnBackPressed()
    }

    override fun handleOnBackStarted(event: BackGestureEvent) {
      gesture = wanted()
      if (gesture) guest.handleOnBackStarted(event)
    }

    override fun handleOnBackProgressed(event: BackGestureEvent) {
      if (!wanted()) return handleOnBackCancelled()
      if (gesture) guest.handleOnBackProgressed(event)
    }

    override fun handleOnBackCancelled() {
      if (!gesture) return
      gesture = false
      guest.handleOnBackCancelled()
    }
  }
}

/** A mutual-exclusion lock that blocks a waiting thread: the platform's own. */
internal expect class BackGateLock() {
  fun lock()
  fun unlock()
}

internal inline fun <T> BackGateLock.withLock(block: () -> T): T {
  lock()
  try {
    return block()
  } finally {
    unlock()
  }
}
