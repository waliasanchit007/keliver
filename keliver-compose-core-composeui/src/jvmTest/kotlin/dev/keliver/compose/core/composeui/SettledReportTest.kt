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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.remote.RemoteObjectWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** §45.9: a field nobody reads (a list's `layoutInfo`) is encoded when the state is still, not on every frame it moves. */
class SettledReportTest {
  @Test fun aFieldNobodyReadsIsEncodedOnceStill() = runComposeUiTest {
    var position by mutableIntStateOf(0)
    var encoded = 0
    val dispatcher = object : RemoteDispatcher<Unit> {
      override fun read(state: Unit, member: Int): JsonElement {
        encoded++
        return JsonPrimitive(position)
      }

      override fun changeKey(state: Unit, member: Int): Any = position

      override suspend fun invoke(state: Unit, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = null
    }
    setContent {
      RemoteHostReporting(
        RemoteObjectWire("a", 1, JsonObject(emptyMap()), emptyList(), emptyList(), listOf(5)),
        Unit,
        dispatcher,
        reportStart = true,
        report = {},
      )
    }
    waitForIdle()
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    waitForIdle()
    val start = encoded
    repeat(20) {
      runOnIdle { position++ }
      waitForIdle()
    }
    assertEquals(start, encoded, "encoded while it moved")
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    waitForIdle()
    assertEquals(start + 1, encoded)
  }
}
