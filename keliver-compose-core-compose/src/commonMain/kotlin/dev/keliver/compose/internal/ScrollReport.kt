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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import dev.keliver.compose.core.compose.ExtraScrollStateReportImpl
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.ui.Modifier
import kotlinx.serialization.json.Json

/**
 * §45.9: what every place that takes a [ScrollState] adds to its modifier chain. It binds [state] to the widget (so its commands
 * can be sent and its reads are observed) and carries its remote object to the host, which reports the real state back.
 */
public fun scrollStateReport(state: ScrollState): Modifier {
  state.reportsFromHost()
  return Modifier.then(
    ModifierRemoteElement(
      feature = null,
      what = "scrollState",
      remote = state.remote,
      onReport = state::onHostWords,
      settings = state.stateId,
      onDirect = state::onHostField,
      factory = { wire, handle ->
        ExtraScrollStateReportImpl(state = Json.encodeToString(RemoteObjectWire.serializer(), wire), stateId = state.stateId.toString(), onReport = handle)
      },
    ),
  )
}
