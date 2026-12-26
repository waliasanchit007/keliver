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
package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.protocol.Change
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.treehouse.AppLifecycle
import dev.keliver.treehouse.CancellableService
import dev.keliver.treehouse.OnBackPressedCallbackService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import dev.keliver.ui.UiConfiguration
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json

/** A started guest that shows [content] and was given back [restored]: its `snapshotState()` is what the host keeps of it. */
internal fun savingGuest(restored: StateSnapshot?, content: @Composable () -> Unit): ZiplineTreehouseUi {
  val screen = object : TreehouseUi {
    @Composable
    override fun Show() = content()
  }
  val lifecycle = StandardAppLifecycle(KeliverComposeProtocolWidgetSystemFactory, Json, UInt.MAX_VALUE).also { it.start(NoFrames) }
  return screen.asZiplineTreehouseUi(lifecycle).also { it.start(Host(restored)) }
}

/**
 * [values], as a guest's saved state registry held them, after the trip to the host and back: a rotation, or the system
 * ending the process. The host keeps text only.
 */
internal fun throughTheHost(values: Map<String, List<Any?>>): Map<String, List<Any?>> {
  val saving = registryGuest(null) { registry ->
    for ((key, list) in values) for (value in list) registry.registerProvider(key) { value }
  }
  val snapshot = checkNotNull(saving.snapshotState())
  saving.close()
  assertEquals(emptyList(), snapshot.notSaved)
  val read = mutableMapOf<String, List<Any?>>()
  registryGuest(snapshot) { registry ->
    for ((key, list) in values) read[key] = list.map { registry.consumeRestored(key) }
  }.close()
  return read
}

private fun registryGuest(restored: StateSnapshot?, use: (SaveableStateRegistry) -> Unit) = savingGuest(restored) {
  val registry = LocalSaveableStateRegistry.current!!
  remember(registry) { registry.also(use) }
}

private class Host(override val stateSnapshot: StateSnapshot?) : ZiplineTreehouseUi.Host {
  override val uiConfigurations = MutableStateFlow(UiConfiguration())

  override fun sendChanges(changes: List<Change>) = Unit

  override fun addOnBackPressedCallback(onBackPressedCallbackService: OnBackPressedCallbackService): CancellableService = error("unexpected")
}

private object NoFrames : AppLifecycle.Host {
  override val hostProtocolVersion: RedwoodVersion get() = hostRedwoodVersion
  override val hostFeatures: List<String> get() = emptyList()

  override fun requestFrame() = Unit

  override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = error("unexpected")

  override fun onUnknownEventNode(id: Id, tag: EventTag) = error("unexpected")

  override fun handleUncaughtException(exception: Throwable) = throw exception
}
