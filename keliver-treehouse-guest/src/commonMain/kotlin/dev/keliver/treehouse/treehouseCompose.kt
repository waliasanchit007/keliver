/*
 * Copyright (C) 2022 Square, Inc.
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
package dev.keliver.treehouse

import androidx.compose.runtime.saveable.SaveableStateRegistry
import app.cash.zipline.ZiplineScope
import app.cash.zipline.ZiplineScoped
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.RedwoodComposition
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventSink
import dev.keliver.protocol.guest.GuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/**
 * The Kotlin/JS side of a treehouse UI.
 */
public fun TreehouseUi.asZiplineTreehouseUi(
  appLifecycle: StandardAppLifecycle,
): ZiplineTreehouseUi {
  val guestAdapter = GuestProtocolAdapter(
    hostVersion = appLifecycle.hostProtocolVersion,
    json = appLifecycle.json,
    widgetSystemFactory = appLifecycle.protocolWidgetSystemFactory,
    mismatchHandler = appLifecycle.mismatchHandler,
  )
  return RedwoodZiplineTreehouseUi(appLifecycle, this, guestAdapter)
}

private class RedwoodZiplineTreehouseUi(
  private val appLifecycle: StandardAppLifecycle,
  private val treehouseUi: TreehouseUi,
  private val guestAdapter: GuestProtocolAdapter,
) : ZiplineTreehouseUi,
  ZiplineScoped,
  EventSink,
  StandardAppLifecycle.FrameListener {

  override fun beforeFrame() {
    events.beforeFrame()
  }

  override fun onFrame(timeNanos: Long) {
    guestAdapter.emitChanges()
    events.frameSent()
  }

  override fun sendEvent(event: Event) {
    events.sendEvent(event)
  }

  /**
   * By overriding [ZiplineScoped.scope], all services passed into [start] are added to this scope,
   * and will all be closed when the scope is closed. This is the only mechanism that can close the
   * host configurations flow.
   */
  override val scope = (treehouseUi as? ZiplineScoped)?.scope ?: ZiplineScope()

  private val coroutineScope = CoroutineScope(
    appLifecycle.coroutineScope.coroutineContext +
      Job(appLifecycle.coroutineScope.coroutineContext.job),
  )

  private val events = EventQueue(coroutineScope, appLifecycle.frameClock, guestAdapter)

  private val backCallbacks = BackCallbacks(coroutineScope, beforeBack = events::flush)

  private lateinit var composition: RedwoodComposition

  private lateinit var saveableStateRegistry: SaveableStateRegistry

  /** The types this screen cannot save that were reported. */
  private val reportedTypes = mutableSetOf<String>()

  override fun start(host: ZiplineTreehouseUi.Host) {
    this.saveableStateRegistry = SaveableStateRegistry(
      restoredValues = host.stateSnapshot?.let { snapshot ->
        try {
          SavedValues.decode(snapshot.content)
        } catch (e: Exception) {
          // The host gives a bundle its own text only, so this is a bug here: a screen that starts clean beats one that never starts.
          appLifecycle.report("the saved state could not be read, so the screen starts without it: ${e::class.simpleName}")
          null
        }
      },
      // Compose asks when a value is saved AND throws when the answer is no: a value this cannot save is left out by
      // SavedValues instead, which tells the host its type, so a screen never crashes for it. A developer reads of it here, as the
      // screen first composes, once for each type.
      canBeSaved = { value ->
        val unsavable = SavedValues.unsavable(value)
        if (unsavable != null && reportedTypes.add(unsavable.type)) appLifecycle.report("Keliver: ${unsavable.advice}")
        true
      },
    )

    guestAdapter.initChangesSink(host)

    appLifecycle.addFrameListener(this)

    val composition = ProtocolRedwoodComposition(
      scope = coroutineScope + appLifecycle.frameClock,
      guestAdapter = guestAdapter,
      widgetVersion = appLifecycle.widgetVersion,
      onBackPressedDispatcher = backCallbacks.dispatcher(host),
      saveableStateRegistry = saveableStateRegistry,
      uiConfigurations = host.uiConfigurations,
    )
    this.composition = composition

    // The host's optional features (empty for a host older than 0.5.0), for code that uses a feature
    // only where the host has it (keliver-nav's retained container).
    @OptIn(ExperimentalKeliverHostFeaturesApi::class)
    composition.bind(treehouseUi, appLifecycle.hostFeatures, appLifecycle.hostSignalsFor(appLifecycle.hostFeatures))

    // The first composition is done (setContent composes and applies at once): tell a host that
    // profiles frames (M4) before its change list goes.
    appLifecycle.frameTrace?.composed()

    // Explicitly emit the initial changes produced by calling 'setContent' (within 'bind').
    // All other changes are initiated and emitted by the [onFrame] callback.
    guestAdapter.emitChanges()
  }

  override fun snapshotState(): StateSnapshot {
    try {
      events.flush()
    } catch (e: Throwable) {
      // A host takes a save that fails for a guest that cannot save. This is the app's own handler, so the host is told as well.
      appLifecycle.tellUncaught(e)
      throw e
    }
    val encoded = SavedValues.encode(saveableStateRegistry.performSave())
    return StateSnapshot(encoded.text, encoded.notSaved)
  }

  override fun close() {
    try {
      events.close()
    } finally {
      appLifecycle.removeFrameListener(this)
      coroutineScope.coroutineContext.job.invokeOnCompletion {
        scope.close()
      }
      coroutineScope.cancel()
      try {
        composition.cancel()
      } finally {
        backCallbacks.close()
        treehouseUi.close()
      }
    }
  }
}

/**
 * The back callbacks that this screen has given its host. A host up to 0.5.0 never closes the service it gets for one, so the guest's end
 * of it stays for as long as the app's code runs. What the service refers to must not stay with it: the app's `onBack` lambda, and through
 * it the whole screen.
 */
private class BackCallbacks(
  private val scope: CoroutineScope,
  private val beforeBack: () -> Unit,
) {
  private val given = mutableSetOf<OnBackPressedCallbackService>()

  fun dispatcher(host: ZiplineTreehouseUi.Host) = object : OnBackPressedDispatcher {
    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
      val service = BackCallbackService(onBackPressedCallback, beforeBack)
      given += service
      val registration = host.addOnBackPressedCallback(service)
      return object : Cancellable {
        override fun cancel() {
          registration.cancel()
          // Behind the back presses that already wait for this thread: they were the callback's while it was there. A timer of its own,
          // because a launched task may join a batch of them that was asked for before the press came.
          scope.launch {
            delay(1)
            release(service)
          }
        }
      }
    }
  }

  /** The screen ends: its host sends no more. */
  fun close() {
    given.toList().forEach(::release)
  }

  private fun release(service: OnBackPressedCallbackService) {
    given -= service
    service.close()
  }
}

/** Refers to nothing of the screen once it is closed. */
private class BackCallbackService(
  callback: OnBackPressedCallback,
  beforeBack: () -> Unit,
) : OnBackPressedCallbackService {
  private var callback: OnBackPressedCallback? = callback
  private var beforeBack: (() -> Unit)? = beforeBack

  override val isEnabled = MutableStateFlow(callback.isEnabled)

  /** Reaches the callback through the field that [close] clears: this function stays as long as the service does. */
  private val enabledChanged: () -> Unit = {
    this.callback?.let { isEnabled.value = it.isEnabled }
  }

  init {
    callback.enabledChangedCallback = enabledChanged
  }

  override fun handleOnBackPressed() {
    val callback = callback ?: return
    beforeBack?.invoke()
    callback.handleOnBackPressed()
  }

  override fun close() {
    // The same callback may have been given again meanwhile (a handler whose dispatcher changed): then the slot is the new service's.
    callback?.let { if (it.enabledChangedCallback === enabledChanged) it.enabledChangedCallback = null }
    callback = null
    beforeBack = null
  }
}
