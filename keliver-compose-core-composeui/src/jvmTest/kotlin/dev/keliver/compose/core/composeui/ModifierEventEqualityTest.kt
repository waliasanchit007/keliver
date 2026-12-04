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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.extras.PRESS_HOST_FEATURE as GUEST_PRESS_FEATURE
import dev.keliver.compose.extras.pressSignal
import dev.keliver.compose.foundation.clickable as guestClickable
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.internal.ModifierEventElement
import dev.keliver.compose.internal.ModifierEventPairElement
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.protocol.Change
import dev.keliver.protocol.ModifierChange
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A lambda modifier's equality (the NF5 B1 spike's stale-lambda finding): `Modifier.clickable { pay(id) }`
 * with `id` changing from null to 42 must reach the widget's NEW lambda on the next tap, and must not
 * resend the wire modifier (the chain is the same: the lambda stays in the guest).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class ModifierEventEqualityTest {
  private val log = mutableListOf<String>()
  private var host: GuestOnHost? = null

  @AfterTest
  fun closeGuest() {
    host?.close()
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  /** The number of [ModifierChange]s in the batches the guest sent after the first [from] ones. */
  private fun modifierChangesAfter(host: GuestOnHost, from: Int): Int = host.wire.drop(from).sumOf { text ->
    Json.decodeFromString(ListSerializer(Change.serializer()), text).count { it is ModifierChange }
  }

  private fun ComposeUiTest.start(features: Set<String> = emptySet(), content: @Composable (id: Int?) -> Unit): Pair<GuestOnHost, (Int?) -> Unit> {
    var id by mutableStateOf<Int?>(null)
    val tap = EventTap()
    val guest = guestOnHost(tap) {
      CompositionLocalProvider(LocalHostFeatures provides features) { content(id) }
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    return guest to { id = it }
  }

  @Test
  fun aChangedClickLambdaReachesTheNextTapWithoutResendingTheModifier() = runComposeUiTest {
    val (guest, setId) = start { id -> GuestText("Pay", GuestModifier.guestClickable { log += "pay $id" }) }
    onNodeWithText("Pay").performTouchInput {
      down(center)
      up()
    }
    sync(guest)
    assertEquals(listOf("pay null"), log)

    val batches = guest.wire.size
    setId(42)
    sync(guest)
    assertEquals(0, modifierChangesAfter(guest, batches), "a lambda-only change resends no modifier")

    onNodeWithText("Pay").performTouchInput {
      down(center)
      up()
    }
    sync(guest)
    assertEquals(listOf("pay null", "pay 42"), log, "the tap reaches the new lambda")
  }

  @Test
  fun aRealChangeStillSendsOneModifier() = runComposeUiTest {
    var wide by mutableStateOf(false)
    val tap = EventTap()
    val guest = guestOnHost(tap) {
      GuestText("Pay", GuestModifier.width(if (wide) 80.dp else 40.dp).guestClickable { log += "pay" })
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    val batches = guest.wire.size
    wide = true
    sync(guest)
    assertEquals(1, modifierChangesAfter(guest, batches), "a changed chain is one modifier change")
  }

  @Test
  fun aChangedPressLambdaPairReachesTheNextPressAndCancel() = runComposeUiTest {
    val (guest, setId) = start(setOf(GUEST_PRESS_FEATURE)) { id ->
      GuestText("Row", GuestModifier.pressSignal(onPress = { log += "press $id" }, onCancel = { log += "cancel $id" }))
    }
    val batches = guest.wire.size
    setId(7)
    sync(guest)
    assertEquals(0, modifierChangesAfter(guest, batches), "a lambda-only change resends no modifier")

    onNodeWithText("Row").performTouchInput {
      down(center)
      up()
    }
    sync(guest)
    assertTrue("press 7" in log && "cancel 7" in log, "press and cancel reach the new lambdas: $log")
    assertTrue(log.none { it.endsWith("null") }, "no stale lambda: $log")
  }

  @Test
  fun equalityIsByLambdaInstance() {
    val a: () -> Unit = {}
    val b: () -> Unit = {}
    val factory: (Int) -> dev.keliver.Modifier.Element = { error("never called") }
    assertEquals(ModifierEventElement(a, factory), ModifierEventElement(a, factory))
    assertEquals(ModifierEventElement(a, factory).hashCode(), ModifierEventElement(a, factory).hashCode())
    assertNotEquals(ModifierEventElement(a, factory), ModifierEventElement(b, factory))
    val pair: (Int, Int) -> dev.keliver.Modifier.Element = { _, _ -> error("never called") }
    assertEquals(ModifierEventPairElement(a, b, pair), ModifierEventPairElement(a, b, pair))
    assertNotEquals(ModifierEventPairElement(a, b, pair), ModifierEventPairElement(a, a, pair))
  }
}
