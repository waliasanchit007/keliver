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
package dev.keliver.compose.wire

import dev.keliver.compose.foundation.ScrollStateMembers
import dev.keliver.compose.foundation.text.input.AnchoredDraggableMembers
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.foundation.text.input.TextFieldStateMembers
import dev.keliver.compose.foundation.text.input.TopAppBarScrollBehaviorMembers
import dev.keliver.compose.remote.ScrollByMembers
import dev.keliver.compose.ui.focus.FocusRemoteMembers
import dev.keliver.compose.ui.platform.HapticCodes
import dev.keliver.compose.ui.platform.PlatformRemoteMembers
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The numbers of the hand-written state objects, written out. A 0.5.0 bundle sends these numbers to every later host and
 * reads them back from its reports, so none is ever renumbered or reused. A new member adds a line here; an existing line
 * never changes. The generated state objects are held by the locks instead.
 */
class HandWrittenMemberNumbersTest {
  /** Every constant [holder] declares, by name. */
  private fun constants(holder: Any): Map<String, Any?> = holder.javaClass.declaredFields
    .filter { Modifier.isStatic(it.modifiers) && it.name != "INSTANCE" && !it.isSynthetic && !it.name.startsWith("$") }
    .associate { field ->
      field.isAccessible = true
      field.name to field.get(null)
    }

  @Test
  fun objectTypeIds() = assertEquals(
    mapOf<String, Any?>(
      "TextFieldState" to 1001,
      "FocusRequester" to 1002,
      "FocusManager" to 1003,
      "TopAppBarScrollBehavior" to 1004,
      "AnchoredDraggableState" to 1005,
      "PlatformCommands" to 1006,
      "LazyListState" to 1007,
      "ScrollState" to 1008,
    ),
    constants(HandWrittenRemoteTypes),
  )

  @Test
  fun textFieldState() = assertEquals(
    mapOf<String, Any?>(
      "Text" to 1,
      "SelectionStart" to 2,
      "SelectionEnd" to 3,
      "SetTextAndPlaceCursorAtEnd" to 4,
      "SetTextAndSelectAll" to 5,
      "ClearText" to 6,
      "SelectCharsIn" to 7,
    ),
    constants(TextFieldStateMembers),
  )

  /** Two objects in one holder: the requester (1002) has 1 to 5, the focus manager (1003) ClearFocus and MoveFocus. */
  @Test
  fun focus() = assertEquals(
    mapOf<String, Any?>(
      "RequestFocus" to 1,
      "CaptureFocus" to 2,
      "FreeFocus" to 3,
      "SaveFocusedChild" to 4,
      "RestoreFocusedChild" to 5,
      "ClearFocus" to 1,
      "MoveFocus" to 2,
      "Default" to "Default",
      "Cancel" to "Cancel",
    ),
    constants(FocusRemoteMembers),
  )

  @Test
  fun topAppBarScrollBehavior() = assertEquals(
    mapOf<String, Any?>("NestedStateReport" to 1),
    constants(TopAppBarScrollBehaviorMembers),
  )

  @Test
  fun anchoredDraggableState() = assertEquals(
    mapOf<String, Any?>(
      "AnimateTo" to 1,
      "SnapTo" to 2,
      "AnimateToWithDecay" to 3,
      "Offset" to 4,
      "LastVelocity" to 5,
      "ReadGatedReports" to 6,
    ),
    constants(AnchoredDraggableMembers),
  )

  @Test
  fun platformCommands() = assertEquals(
    mapOf<String, Any?>(
      "OpenUri" to 1,
      "SetClipboardText" to 2,
      "ShowKeyboard" to 3,
      "HideKeyboard" to 4,
      "PerformHapticFeedback" to 5,
      "SetSystemBarIcons" to 6,
    ),
    constants(PlatformRemoteMembers),
  )

  @Test
  fun hapticCodes() = assertEquals(
    mapOf<String, Any?>(
      "LongPress" to 0,
      "TextHandleMove" to 1,
      "Confirm" to 2,
      "ContextClick" to 3,
      "GestureEnd" to 4,
      "GestureThresholdActivate" to 5,
      "Reject" to 6,
      "SegmentFrequentTick" to 7,
      "SegmentTick" to 8,
      "ToggleOff" to 9,
      "ToggleOn" to 10,
      "VirtualKey" to 11,
      "KeyboardTap" to 12,
    ),
    constants(HapticCodes),
  )

  @Test
  fun lazyListState() = assertEquals(
    mapOf<String, Any?>(
      "FirstVisibleItemScrollOffset" to 1,
      "CanScrollBackward" to 2,
      "CanScrollForward" to 3,
      "IsScrollInProgress" to 4,
      "LayoutInfo" to 5,
      "FirstVisibleItemIndex" to 6,
      "LastScrolledForward" to 7,
      "LastScrolledBackward" to 8,
      "ScrollToItem" to 10,
      "AnimateScrollToItem" to 11,
      "RequestScrollToItem" to 12,
      "LayoutOffsets" to 1000,
    ),
    constants(LazyListStateMembers),
  )

  @Test
  fun scrollState() = assertEquals(
    mapOf<String, Any?>(
      "VALUE" to 1,
      "MAX_VALUE" to 2,
      "VIEWPORT_SIZE" to 3,
      "FLAGS" to 4,
      "CAN_SCROLL_BACKWARD" to 1,
      "CAN_SCROLL_FORWARD" to 2,
      "IN_PROGRESS" to 4,
      "LAST_SCROLLED_FORWARD" to 8,
      "LAST_SCROLLED_BACKWARD" to 16,
      "SCROLL_TO" to 10,
      "ANIMATE_SCROLL_TO" to 11,
      "UNBOUNDED" to 0xFFFFFF,
    ),
    constants(ScrollStateMembers),
  )

  @Test
  fun interactionBits() = assertEquals(
    mapOf<String, Any?>("PRESSED" to 1, "FOCUSED" to 2, "HOVERED" to 4, "DRAGGED" to 8),
    constants(dev.keliver.compose.foundation.interaction.InteractionBits),
  )

  /** The host's viewport report (`first`, `last`, `offset`): an offset of -1 is a predicted viewport, which moves no position. */
  @Test
  fun lazyViewport() {
    val state = dev.keliver.compose.foundation.lazy.LazyListState()
    state.onHostViewport(3, 9, 12)
    assertEquals(listOf(3, 12), listOf(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset))
    state.onHostViewport(5, 11, -1)
    assertEquals(listOf(3, 12), listOf(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset))
  }

  @Test
  fun scrollBy() = assertEquals(
    mapOf<String, Any?>("SCROLL_BY" to 100_001, "ANIMATE_SCROLL_BY" to 100_002),
    constants(ScrollByMembers),
  )
}
