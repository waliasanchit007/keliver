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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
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
      onBackPressedDispatcher = host.asOnBackPressedDispatcher(beforeBack = events::flush),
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
      composition.cancel()
      treehouseUi.close()
    }
  }
}

private fun ZiplineTreehouseUi.Host.asOnBackPressedDispatcher(beforeBack: () -> Unit) = object : OnBackPressedDispatcher {
  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    return this@asOnBackPressedDispatcher.addOnBackPressedCallback(
      onBackPressedCallback.asService(beforeBack),
    )
  }
}

private fun OnBackPressedCallback.asService(beforeBack: () -> Unit) = object : OnBackPressedCallbackService {
  override val isEnabled = MutableStateFlow(this@asService.isEnabled)

  init {
    enabledChangedCallback = {
      isEnabled.value = this@asService.isEnabled
    }
  }

  override fun handleOnBackPressed() {
    beforeBack()
    this@asService.handleOnBackPressed()
  }

  override fun close() {
    enabledChangedCallback = null
  }
}
