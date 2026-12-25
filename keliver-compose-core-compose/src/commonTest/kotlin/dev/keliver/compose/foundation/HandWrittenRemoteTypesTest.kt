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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.foundation

import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.TextFieldState
import dev.keliver.compose.material3.TopAppBarScrollBehavior
import dev.keliver.compose.material3.TopAppBarState
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.focus.FocusManagerProxy
import dev.keliver.compose.ui.focus.FocusRequester
import dev.keliver.compose.ui.platform.PlatformCommandsProxy
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The class a hand-written remote object sends is one of [HandWrittenRemoteTypes]: numbers of their own, away from the lock's (which
 * the generator gives out from 1), and never changed, because a shipped host knows them. A new hand-written object is a new row here.
 */
class HandWrittenRemoteTypesTest {
  /** The reserved numbers, as shipped. */
  private val reserved = mapOf(
    1001 to HandWrittenRemoteTypes.TextFieldState,
    1002 to HandWrittenRemoteTypes.FocusRequester,
    1003 to HandWrittenRemoteTypes.FocusManager,
    1004 to HandWrittenRemoteTypes.TopAppBarScrollBehavior,
    1005 to HandWrittenRemoteTypes.AnchoredDraggableState,
    1006 to HandWrittenRemoteTypes.PlatformCommands,
    1007 to HandWrittenRemoteTypes.LazyListState,
    1008 to HandWrittenRemoteTypes.ScrollState,
  )

  @Test fun theReservedNumbersDoNotChange() {
    for ((number, constant) in reserved) assertEquals(number, constant)
  }

  @Test fun everyHandWrittenObjectAGuestSendsHasItsReservedNumber() {
    val sent = listOf(
      TextFieldState("").remote,
      FocusRequester().remote,
      FocusManagerProxy().remote,
      TopAppBarScrollBehavior(TopAppBarState(RemoteObject("bar", 1)), TopAppBarScrollBehavior.KIND_PINNED).remote,
      AnchoredDraggableState("A").remote,
      PlatformCommandsProxy().remote,
      LazyListState().remote,
      ScrollState(0).remote,
    )
    assertEquals(reserved.keys.toList(), sent.map { it.wire.type })
  }
}
