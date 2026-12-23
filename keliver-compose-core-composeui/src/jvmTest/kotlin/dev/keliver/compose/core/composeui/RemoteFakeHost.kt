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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * A host fake for a state whose widget is not generated yet (the pagers and the grids come with
 * their widgets in MS4-38; the text field with MS4-17). It plays the part of the generated widget
 * renderer: the guest's proxy is composed (its saved state in [registry], when given), its wire
 * crosses as JSON text, and the host's own registry, `GeneratedRemoteObjects.host`, creates the real
 * state and runs the commands on it, as a generated renderer does. The host's report goes back
 * through JSON text to the proxy. [widget] then draws with the real state.
 *
 * What the fake leaves out is the widget's own protocol hop (a property out, an event back), which
 * a generated widget adds around exactly these two calls.
 */
internal fun <G : Any> ComposeUiTest.fakeHost(
  registry: SaveableStateRegistry? = null,
  make: @Composable () -> G,
  remoteOf: (G) -> RemoteObject,
  onReport: (RemoteReport) -> Unit = {},
  /** The host's registry: the generated one, or the hand-written one for a class with a hand-written proxy. */
  hostOf: @Composable (RemoteObjectWire, (RemoteReport) -> Unit) -> Any? = { w, r -> GeneratedRemoteObjects.host(w, r) },
  widget: @Composable (state: Any) -> Unit,
) {
  setContent {
    lateinit var proxy: G
    // Only the guest's factory sees the registry: the host's state restores from the guest's arguments.
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { proxy = make() }
    val remote = remoteOf(proxy)
    val wire = viaJson(RemoteObjectWire.serializer(), remote.bind())
    val state = hostOf(wire) { report ->
      onReport(report)
      remote.onHostReport(viaJson(RemoteReport.serializer(), report))
    } ?: error("this host does not know the class of $wire")
    widget(state)
  }
}

private fun <T> viaJson(serializer: KSerializer<T>, value: T): T = Json.decodeFromString(serializer, Json.encodeToString(serializer, value))
