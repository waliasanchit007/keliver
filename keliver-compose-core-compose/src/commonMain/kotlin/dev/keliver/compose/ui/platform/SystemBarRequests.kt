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

package dev.keliver.compose.ui.platform

import dev.keliver.compose.remote.CommandGate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What one `SystemBarIcons` call asks for; null leaves that bar to the call around it, or to the host. */
internal class SystemBarRequest {
  var darkStatus: Boolean? = null
  var darkNavigation: Boolean? = null
}

/**
 * The `SystemBarIcons` calls of a composition whose screen is seen, the newest last. For each bar the newest one that says something
 * wins, so a screen that comes on show wins over the one it covers, and that one wins again when it is seen again. The host is told
 * only of a change.
 */
internal class SystemBarRequests(private val send: (member: Int, args: JsonObject, gate: CommandGate?) -> Unit) {
  private val shown = mutableListOf<SystemBarRequest>()
  private var toldStatus: Boolean? = null
  private var toldNavigation: Boolean? = null

  fun enter(request: SystemBarRequest) {
    shown += request
  }

  fun leave(request: SystemBarRequest) {
    shown -= request
    tell()
  }

  fun tell() {
    val status = shown.lastOrNull { it.darkStatus != null }?.darkStatus
    val navigation = shown.lastOrNull { it.darkNavigation != null }?.darkNavigation
    if (status == toldStatus && navigation == toldNavigation) return
    toldStatus = status
    toldNavigation = navigation
    send(
      PlatformRemoteMembers.SetSystemBarIcons,
      buildJsonObject {
        put("status", JsonPrimitive(status))
        put("navigation", JsonPrimitive(navigation))
      },
      null,
    )
  }
}
