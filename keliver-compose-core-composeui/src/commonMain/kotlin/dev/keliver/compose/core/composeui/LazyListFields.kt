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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.keliver.compose.foundation.lazy.layoutInfoToJson
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * §45.8: a list's state as the guest reads it. The guest observes a field from its first read (the wire's `r`), and
 * [RemoteHost] reports the observed ones from a `snapshotFlow`: when one changes, at most once a frame, and nothing at all for a list
 * whose screen reads none. The layout is the real `layoutInfo` (a read the list's own layout writes once per frame).
 */
internal object LazyListStateRemote : RemoteDispatcher<LazyListState> {
  override fun read(state: LazyListState, member: Int): JsonElement? = when (member) {
    LazyListStateMembers.FirstVisibleItemIndex -> JsonPrimitive(state.firstVisibleItemIndex)
    LazyListStateMembers.FirstVisibleItemScrollOffset -> JsonPrimitive(state.firstVisibleItemScrollOffset)
    LazyListStateMembers.CanScrollBackward -> JsonPrimitive(state.canScrollBackward)
    LazyListStateMembers.CanScrollForward -> JsonPrimitive(state.canScrollForward)
    LazyListStateMembers.IsScrollInProgress -> JsonPrimitive(state.isScrollInProgress)
    LazyListStateMembers.LayoutInfo -> layout(state)
    LazyListStateMembers.LastScrolledForward -> JsonPrimitive(state.lastScrolledForward)
    LazyListStateMembers.LastScrolledBackward -> JsonPrimitive(state.lastScrolledBackward)
    else -> null
  }

  override fun changeKey(state: LazyListState, member: Int): Any? =
    if (member == LazyListStateMembers.LayoutInfo) state.layoutInfo else read(state, member)

  // `scrollBy` is the runtime's (§45.9).
  override suspend fun invoke(state: LazyListState, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? {
    val index = (args["index"] as? JsonPrimitive)?.intOrNull ?: return null
    val offset = (args["offset"] as? JsonPrimitive)?.intOrNull ?: 0
    when (member) {
      LazyListStateMembers.ScrollToItem -> state.scrollToItem(index, offset)
      LazyListStateMembers.AnimateScrollToItem -> state.animateScrollToItem(index, offset)
      LazyListStateMembers.RequestScrollToItem -> state.requestScrollToItem(index, offset)
      else -> return null
    }
    return JsonNull
  }

  private fun layout(state: LazyListState): JsonObject {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) }
    return layoutInfoToJson(
      items = items,
      total = info.totalItemsCount,
      viewportStart = info.viewportStartOffset,
      viewportEnd = info.viewportEndOffset,
      width = info.viewportSize.width,
      height = info.viewportSize.height,
      vertical = info.orientation == Orientation.Vertical,
      reverse = info.reverseLayout,
      before = info.beforeContentPadding,
      after = info.afterContentPadding,
      spacing = info.mainAxisItemSpacing,
    )
  }
}

/**
 * Reports the fields the guest observes of [state] (its [wire], the `fields` the list's `state` property carries) through [report]
 * (the list's `contentScroll` event). Nothing is composed for a guest that reads no field, or a bundle that has no such event.
 */
@Composable
internal fun ReportListFields(wire: RemoteObjectWire?, state: LazyListState, host: LazyHost, report: ((RemoteReport) -> Unit)?) {
  host.marksPredicted = wire != null
  if (wire != null && report != null && (wire.observed.isNotEmpty() || wire.restore.isNotEmpty())) {
    // The first settled report is sent too: an unscrolled list's `canScrollForward` and `layoutInfo` are not known to the guest.
    // Another real state (the guest's next turn, the next visit) is read, and reported, from the start.
    key(state) {
      RemoteHostReporting(wire, state, LazyListStateRemote, reportStart = true, report = report, compareBy = compareLayout(LazyListStateMembers.LayoutInfo))
    }
  }
}

/**
 * The layout is reported when what a screen reads of it changes: the items' indices and sizes, the total and the viewport. Items'
 * offsets move every frame, so they alone are a change only once the guest has read one ([LazyListStateMembers.LayoutOffsets]).
 * The report itself always carries them.
 */
internal fun compareLayout(layout: Int): (Int, JsonElement, List<Int>) -> Any = { member, value, observed ->
  if (member != layout || LazyListStateMembers.LayoutOffsets in observed || value !is JsonObject) {
    value
  } else {
    value.mapValues { (key, v) -> if (key == "i" && v is JsonArray) v.map { item -> (item as JsonArray).filterIndexed { i, _ -> i != 1 } } else v }
  }
}
