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

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.material3.Text
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * U14: `movableContentOf` through the generated widgets and renderers. Content that moves to another parent in one recomposition keeps
 * its widgets (the guest detaches them and adds the same ids again) and what it remembers, as in Compose. Before the fix the guest threw
 * "Host v… does not support widget re-attach", which ends the screen.
 */
class MovableContentTest {
  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  @Test fun contentMovedToAnotherParentKeepsItsWidgetsAndItsState() = runComposeUiTest {
    var wide by mutableStateOf(false)
    var taps by mutableIntStateOf(0)
    var remembered = 0
    val host = guestOnHost {
      val details = remember {
        movableContentOf {
          val id = remember { ++remembered }
          Column {
            Text("details $id")
            Text("taps $taps")
          }
        }
      }
      if (wide) Row { details() } else Column { details() }
    }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithText("details 1").assertExists()
    val before = host.created.values.sum()

    wide = true
    settle(host)
    onNodeWithText("details 1").assertExists()
    assertEquals(before + 1, host.created.values.sum(), "only the new parent was created: ${host.wire.last()}")
    assertEquals(1, remembered, "what the content remembers moved with it")

    // The moved widgets are the live ones: a later change still reaches them, and they can move back.
    taps = 3
    settle(host)
    onNodeWithText("taps 3").assertExists()
    wide = false
    settle(host)
    onNodeWithText("details 1").assertExists()
    onNodeWithText("taps 3").assertExists()
    assertEquals(before + 2, host.created.values.sum(), "moving back creates the other parent only")
    host.close()
  }

  /** The usual two-pane screen: of a header and its details, one moves into the Row and the other leaves the screen. */
  private fun ofTwoSiblingsOneMoves(detailsMove: Boolean) = runComposeUiTest {
    var wide by mutableStateOf(false)
    val host = guestOnHost {
      val header = remember { movableContentOf { Text("header") } }
      val details = remember { movableContentOf { Text("details") } }
      Column {
        if (wide) {
          Row { if (detailsMove) details() else header() }
        } else {
          header()
          details()
        }
      }
    }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    val before = host.created.values.sum()

    wide = true
    settle(host)
    onNodeWithText(if (detailsMove) "details" else "header").assertExists()
    onNodeWithText(if (detailsMove) "header" else "details").assertDoesNotExist()
    assertEquals(before + 1, host.created.values.sum(), "only the Row was created: ${host.wire.last()}")

    wide = false
    settle(host)
    onNodeWithText("header").assertExists()
    onNodeWithText("details").assertExists()
    host.close()
  }

  @Test fun onlyTheDetailsMoveOutOfASharedParent() = ofTwoSiblingsOneMoves(detailsMove = true)

  @Test fun onlyTheHeaderMovesOutOfASharedParent() = ofTwoSiblingsOneMoves(detailsMove = false)
}
