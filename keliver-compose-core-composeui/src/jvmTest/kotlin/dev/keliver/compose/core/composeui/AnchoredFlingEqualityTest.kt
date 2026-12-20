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
@file:OptIn(dev.keliver.compose.KeliverExperimentalApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.gestures.AnchoredDraggableDefaults
import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.gestures.DraggableAnchors
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.anchoredDraggable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.protocol.Change
import dev.keliver.protocol.ModifierChange
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * #497: `AnchoredDraggableDefaults.flingBehavior` is made again on every recomposition (new lambdas), so the modifier carrying it must
 * be equal when the thresholds it sends are: otherwise the stub recomposes and resends the modifier each time. A real change of the
 * threshold is still sent.
 */
@OptIn(ExperimentalTestApi::class)
class AnchoredFlingEqualityTest {
  private var host: GuestOnHost? = null

  @AfterTest fun closeGuest() {
    host?.close()
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun modifierChangesAfter(host: GuestOnHost, from: Int): Int = host.wire.drop(from).sumOf { text ->
    Json.decodeFromString(ListSerializer(Change.serializer()), text).count { it is ModifierChange }
  }

  @Composable
  private fun Panel(tick: Int, factor: Float) {
    val state = remember {
      AnchoredDraggableState(
        0,
        DraggableAnchors {
          0 at 0f
          1 at 100f
          2 at 300f
        },
      )
    }
    val fling = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { it * factor })
    Box(Modifier.anchoredDraggable(state, Orientation.Horizontal, flingBehavior = fling)) { Text("tick $tick") }
  }

  @Test fun anUnchangedBehaviorMadeAgainDoesNotResendTheModifierButAChangedOneDoes() = runComposeUiTest {
    var tick by mutableStateOf(0)
    var factor by mutableStateOf(0.3f)
    val guest = guestOnHost { Panel(tick, factor) }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    val first = guest.wire.size
    tick = 1
    sync(guest)
    assertTrue(guest.wire.size > first, "the text changed, so something was sent")
    assertEquals(0, modifierChangesAfter(guest, first), "a recomposition that leaves the thresholds the same resends no modifier")
    val second = guest.wire.size
    factor = 0.4f
    sync(guest)
    assertTrue(modifierChangesAfter(guest, second) >= 1, "a changed threshold is sent")
  }
}
