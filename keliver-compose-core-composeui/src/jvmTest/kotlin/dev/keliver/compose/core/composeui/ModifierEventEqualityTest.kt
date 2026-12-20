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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.extras.PRESS_HOST_FEATURE as GUEST_PRESS_FEATURE
import dev.keliver.compose.extras.pressSignal
import dev.keliver.compose.foundation.clickable as guestClickable
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.selection.selectable as guestSelectable
import dev.keliver.compose.foundation.selection.toggleable as guestToggleable
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.layout.onFirstVisible
import dev.keliver.compose.ui.layout.onSizeChanged
import dev.keliver.compose.ui.layout.onVisibilityChanged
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
  fun aToggledEnabledWithAMemoizedLambdaReachesTheHost() = runComposeUiTest {
    var enabled by mutableStateOf(true)
    val guest = guestOnHost(EventTap()) {
      GuestText("Pay", GuestModifier.guestClickable(enabled = enabled) { log += "pay" })
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    onNodeWithText("Pay").assertIsEnabled()
    val batches = guest.wire.size
    enabled = false
    sync(guest)
    assertEquals(1, modifierChangesAfter(guest, batches), "the changed value is one modifier change")
    onNodeWithText("Pay").assertIsNotEnabled()
    onNodeWithText("Pay").performTouchInput {
      down(center)
      up()
    }
    sync(guest)
    assertEquals(emptyList(), log, "a disabled click does nothing")
  }

  @Test
  fun aToggledSelectedWithAMemoizedLambdaReachesTheHost() = runComposeUiTest {
    var selected by mutableStateOf(false)
    val guest = guestOnHost(EventTap()) {
      GuestText("Row", GuestModifier.guestSelectable(selected = selected) { log += "pick" })
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    onNodeWithText("Row").assertIsNotSelected()
    val batches = guest.wire.size
    selected = true
    sync(guest)
    assertEquals(1, modifierChangesAfter(guest, batches), "the changed value is one modifier change")
    onNodeWithText("Row").assertIsSelected()
  }

  @Test
  fun aChangedSizeCallbackReceivesTheNextReport() = runComposeUiTest {
    var tag by mutableStateOf("a")
    var wide by mutableStateOf(false)
    val guest = guestOnHost(EventTap()) {
      val current = tag
      GuestText("Size", GuestModifier.width(if (wide) 80.dp else 40.dp).onSizeChanged { log += "size $current" })
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    assertTrue(log.isNotEmpty() && log.all { it == "size a" }, "the first report: $log")
    val batches = guest.wire.size
    tag = "b"
    sync(guest)
    assertEquals(0, modifierChangesAfter(guest, batches), "a callback-only change resends no modifier")
    log.clear()
    wide = true
    sync(guest)
    assertTrue(log.isNotEmpty() && log.all { it == "size b" }, "the next report reaches the new callback: $log")
  }

  @Test
  fun aChangedVisibilityThresholdWithAMemoizedCallbackIsOneModifierChange() = runComposeUiTest {
    var compact by mutableStateOf(false)
    val guest = guestOnHost(EventTap()) {
      GuestText("Seen", GuestModifier.onVisibilityChanged(minFractionVisible = if (compact) 0.5f else 1f) { log += "seen $it" })
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    val batches = guest.wire.size
    compact = true
    sync(guest)
    assertEquals(1, modifierChangesAfter(guest, batches), "the changed threshold is one modifier change")
  }

  @Suppress("DEPRECATION")
  @Test
  fun aChangedFirstVisibleDurationWithAMemoizedCallbackIsOneModifierChange() = runComposeUiTest {
    var slow by mutableStateOf(false)
    val guest = guestOnHost(EventTap()) {
      GuestText("Seen", GuestModifier.onFirstVisible(minDurationMs = if (slow) 500L else 0L) { log += "first" })
    }
    host = guest
    setContent { guest.root.Render(null) }
    sync(guest)
    val batches = guest.wire.size
    slow = true
    sync(guest)
    assertEquals(1, modifierChangesAfter(guest, batches), "the changed duration is one modifier change")
  }

  @Test
  fun aWordsElementIsEqualOnlyWithTheSameCallbackAndWireElement() {
    val callback: (Boolean) -> Unit = {}
    val other: (Boolean) -> Unit = {}
    fun make(fraction: Float, cb: (Boolean) -> Unit) = GuestModifier.onVisibilityChanged(minFractionVisible = fraction, callback = cb)
    assertEquals(make(1f, callback), make(1f, callback))
    assertEquals(make(1f, callback).hashCode(), make(1f, callback).hashCode())
    assertNotEquals(make(1f, callback), make(0.5f, callback), "a changed threshold")
    assertNotEquals(make(1f, callback), make(1f, other), "a changed callback")
  }

  @Test
  fun aToggleableWithTheSameCallbackIsEqual() {
    val onValueChange: (Boolean) -> Unit = {}
    fun make(value: Boolean) = GuestModifier.guestToggleable(value = value, onValueChange = onValueChange)
    assertEquals(make(true), make(true), "the adapter lambda does not make it unequal")
    assertNotEquals(make(true), make(false), "a changed value does")
  }

  @Test
  fun equalityIsByLambdaInstanceAndWireElement() {
    val a: () -> Unit = {}
    val b: () -> Unit = {}
    assertEquals(GuestModifier.guestClickable(onClick = a), GuestModifier.guestClickable(onClick = a))
    assertEquals(GuestModifier.guestClickable(onClick = a).hashCode(), GuestModifier.guestClickable(onClick = a).hashCode())
    assertNotEquals(GuestModifier.guestClickable(onClick = a), GuestModifier.guestClickable(onClick = b))
    assertNotEquals(GuestModifier.guestClickable(enabled = true, onClick = a), GuestModifier.guestClickable(enabled = false, onClick = a))
  }
}
