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
@file:OptIn(ExperimentalTestApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject

/**
 * A guest that hands a widget a remote state of another class (a pager's state to a `SnackbarHost`) is a guest's bug. The renderer reports it
 * once and draws nothing; it does not throw in composition.
 */
class WrongStateClassTest {
  private val reports = mutableListOf<String>()
  private val sink = GeneratedMismatches.sink

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
  }

  @Test fun aStateOfAnotherClassIsReportedOnceAndDrawsNothing() {
    val renderer = ComposeUiGenSnackbarHost1()
    // Class tag 1 is the pager's state; a SnackbarHost wants tag 14.
    renderer.hostState(RemoteObjectWire("s1", 1, JsonObject(emptyMap()), emptyList(), emptyList()))
    val recompose = mutableIntStateOf(0)
    runComposeUiTest {
      setContent {
        recompose.intValue
        renderer.value(Modifier)
      }
      waitForIdle()
      recompose.intValue++
      waitForIdle()
    }
    assertEquals(1, reports.count { "was not sent or is of another class; nothing drawn" in it }, reports.toString())
  }
}
