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

package dev.keliver.compose.remote

import androidx.compose.runtime.BroadcastFrameClock
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.TextFieldStateMembers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

@OptIn(DelicateCoroutinesApi::class)
class CommandLedgerTest {
  @Test fun aSequenceRunsOncePerState() {
    CommandLedger.reset()
    assertTrue(CommandLedger.claim(5, 1))
    assertFalse(CommandLedger.claim(5, 1), "the same command of the same state is not run twice")
    assertTrue(CommandLedger.claim(5, 2))
    assertTrue(CommandLedger.claim(6, 2), "another state's sequence is its own")
    assertTrue(CommandLedger.claim(0, 1))
    assertTrue(CommandLedger.claim(0, 1), "a wire without a state id is the caller's to track")
  }

  @Test fun eachGuestScrollStateHasItsOwnId() {
    val x = ScrollState(0)
    assertNotEquals(0, x.wire.stateId, "every state names itself: the places that take it share one host state (§45.9)")
    val y = ScrollState(0)
    // A command is set before the call suspends for its frame.
    val clock = BroadcastFrameClock()
    GlobalScope.launch(Dispatchers.Unconfined + clock) { x.scrollTo(1) }
    GlobalScope.launch(Dispatchers.Unconfined + clock) { y.scrollTo(1) }
    val a = x.wire.stateId
    val b = y.wire.stateId
    assertNotEquals(0, a)
    assertNotEquals(a, b)
  }

  /** The wire contract of the hand-written remote objects: an OTA guest is newer than its host, so these never move. */
  @Test fun theHandWrittenTagsArePinned() {
    assertEquals(1001, HandWrittenRemoteTypes.TextFieldState)
    assertEquals(1, TextFieldStateMembers.Text)
    assertEquals(2, TextFieldStateMembers.SelectionStart)
    assertEquals(3, TextFieldStateMembers.SelectionEnd)
    assertEquals(4, TextFieldStateMembers.SetTextAndPlaceCursorAtEnd)
    assertEquals(5, TextFieldStateMembers.SetTextAndSelectAll)
    assertEquals(6, TextFieldStateMembers.ClearText)
    assertEquals(7, TextFieldStateMembers.SelectCharsIn)
    // Generated classes take the lock's small tags: a hand-written type stays at or above 1000.
    assertTrue(HandWrittenRemoteTypes.TextFieldState >= 1000)
  }
}
