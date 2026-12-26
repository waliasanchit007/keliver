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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.AnimatedVisibility as GuestAnimatedVisibility
import dev.keliver.compose.animation.SharedTransitionLayout as GuestSharedTransitionLayout
import dev.keliver.compose.animation.SharedTransitionScope as GuestSharedTransitionScope
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.ModalBottomSheet as GuestModalBottomSheet
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.TooltipBox as GuestTooltipBox
import dev.keliver.compose.material3.TooltipDefaults as GuestTooltipDefaults
import dev.keliver.compose.material3.rememberTooltipState as guestTooltipState
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.ui.window.Dialog as GuestDialog
import dev.keliver.compose.ui.window.Popup as GuestPopup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A shared element inside a window (a sheet, a dialog, a popup) whose `SharedTransitionLayout` is outside of it: Compose would relate the
 * coordinates of two windows. The host leaves the element unshared and reports it once; with the layout inside the window it is shared.
 */
class SharedElementInWindowTest {
  private var step by mutableStateOf(0)

  /** Without them the guest itself shares nothing. */
  private val features = setOf(KeliverHostFeatures.ANIMATED_CONTENT_1, KeliverHostFeatures.SHARED_TRANSITION_1)

  // Compose's own, the same code.

  @Composable
  private fun SharedTransitionScope.NativeElement(at: Int) {
    AnimatedVisibility(visible = step == at) {
      Text("element $at", Modifier.sharedElement(rememberSharedContentState("e"), this@AnimatedVisibility).size(40.dp))
    }
  }

  private val nativeWindows: Map<String, @Composable (@Composable () -> Unit) -> Unit> = mapOf(
    "sheet" to { content -> ModalBottomSheet(onDismissRequest = {}) { content() } },
    "dialog" to { content -> Dialog(onDismissRequest = {}) { content() } },
    "popup" to { content -> Popup { content() } },
    "tooltip" to { content ->
      val state = rememberTooltipState(isPersistent = true)
      LaunchedEffect(Unit) { state.show() }
      TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { content() },
        state = state,
      ) { Text("anchor") }
    },
  )

  // The guest's.

  @Composable
  private fun GuestSharedTransitionScope.GuestElement(at: Int) {
    GuestAnimatedVisibility(visible = step == at) {
      GuestText("element $at", GuestModifier.sharedElement(rememberSharedContentState("e"), this@GuestAnimatedVisibility).guestSize(40.guestDp))
    }
  }

  private val guestWindows: Map<String, @Composable (@Composable () -> Unit) -> Unit> = mapOf(
    "sheet" to { content -> GuestModalBottomSheet(onDismissRequest = {}) { content() } },
    "dialog" to { content -> GuestDialog(onDismissRequest = {}) { content() } },
    "popup" to { content -> GuestPopup { content() } },
    "tooltip" to { content ->
      val state = guestTooltipState(isPersistent = true)
      LaunchedEffect(Unit) { state.show() }
      GuestTooltipBox(
        positionProvider = GuestTooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { content() },
        state = state,
      ) { GuestText("anchor") }
    },
  )

  /** What [content] throws while the element goes from one place to the other and back, or null. */
  private fun thrownBy(guest: Boolean, content: @Composable () -> Unit): Throwable? = try {
    runComposeUiTest {
      step = 0
      val host = if (guest) guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { content() } } else null
      try {
        setContent { MaterialTheme { if (host != null) host.root.Render(null) else content() } }
        for (to in listOf(0, 1, 0)) {
          step = to
          repeat(4) {
            Snapshot.sendApplyNotifications()
            host?.pump()
            waitForIdle()
          }
          onNodeWithText("element $to").assertExists()
        }
      } finally {
        host?.close()
      }
    }
    null
  } catch (e: Throwable) {
    e
  }

  private fun reported(block: () -> Unit): List<String> {
    val reported = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    try {
      block()
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
    return reported
  }

  @Test fun anElementInAWindowWithItsLayoutOutsideIsNotSharedAndNotThrown() {
    val wrong = mutableListOf<String>()
    for ((name, window) in guestWindows) {
      val both: @Composable () -> Unit = {
        GuestSharedTransitionLayout {
          window {
            GuestColumn {
              GuestElement(0)
              GuestElement(1)
            }
          }
        }
      }
      val one: @Composable () -> Unit = {
        GuestSharedTransitionLayout {
          GuestElement(0)
          window { GuestElement(1) }
        }
      }
      for ((places, content) in listOf("both in the $name" to both, "one in the $name" to one)) {
        var thrown: Throwable? = null
        val reports = reported { thrown = thrownBy(guest = true, content) }
        if (thrown != null || reports.size != 1) wrong += "$places: thrown $thrown, reported $reports"
      }
    }
    assertEquals(emptyList(), wrong, wrong.joinToString("\n"))
  }

  @Test fun anElementWithItsLayoutInTheWindowIsShared() {
    for ((name, window) in guestWindows) {
      val reports = reported {
        val thrown = thrownBy(guest = true) {
          window {
            GuestSharedTransitionLayout {
              GuestColumn {
                GuestElement(0)
                GuestElement(1)
              }
            }
          }
        }
        assertEquals(null, thrown, name)
      }
      assertEquals(emptyList(), reports, name)
    }
  }

  /** Compose's own code throws there: why the host cannot hand it the element. If this fails, Compose learnt to share across windows. */
  @Test fun composeItselfThrows() {
    for ((name, window) in nativeWindows) {
      val both = thrownBy(guest = false) {
        SharedTransitionLayout {
          window {
            Column {
              NativeElement(0)
              NativeElement(1)
            }
          }
        }
      }
      val one = thrownBy(guest = false) {
        SharedTransitionLayout {
          NativeElement(0)
          window { NativeElement(1) }
        }
      }
      assertTrue(both is IllegalArgumentException, "both in the $name: $both")
      assertTrue(one is IllegalArgumentException, "one in the $name: $one")
    }
  }
}
