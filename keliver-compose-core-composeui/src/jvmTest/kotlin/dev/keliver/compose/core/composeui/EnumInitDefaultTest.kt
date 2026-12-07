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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.remote.RemoteObjectWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * PR #408 H1: a factory's enum argument the guest did not send (an older guest) or sent as a name this host does not know starts
 * at the factory's DEFAULT (`SwipeToDismissBoxValue.Settled`), not at the enum's first entry (`StartToEnd`: the box would start dismissed).
 */
class EnumInitDefaultTest {
  private fun startsAt(init: JsonObject): SwipeToDismissBoxValue {
    var state: SwipeToDismissBoxState? = null
    runComposeUiTest {
      setContent {
        state = GeneratedRemoteObjects.hostSwipeToDismissBoxState(RemoteObjectWire("r1", 9, init, emptyList(), emptyList())) { }
      }
      waitForIdle()
    }
    return state!!.currentValue
  }

  @Test fun anInitWithoutTheArgumentStartsAtTheDefault() {
    assertEquals(SwipeToDismissBoxValue.Settled, startsAt(JsonObject(emptyMap())))
  }

  @Test fun anUnknownEntryNameStartsAtTheDefault() {
    assertEquals(SwipeToDismissBoxValue.Settled, startsAt(JsonObject(mapOf("initialValue" to JsonPrimitive("FromTheFuture")))))
  }

  @Test fun aSentEntryIsKept() {
    assertEquals(SwipeToDismissBoxValue.StartToEnd, startsAt(JsonObject(mapOf("initialValue" to JsonPrimitive("StartToEnd")))))
  }
}
