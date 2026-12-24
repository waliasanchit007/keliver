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

package dev.keliver.compose.material3.carousel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.lazy.ItemIntervals
import dev.keliver.compose.foundation.lazy.LazyWindow
import dev.keliver.compose.foundation.lazy.pagerPreload
import dev.keliver.compose.foundation.lazy.rememberLazyItemStates
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/*
 * The guest half of the generated Material 3 carousels (MS4-50b, design §35): the item content is
 * windowed as a pager's pages are (PagerDsl.kt). The host's carousel asks for each item it lays out;
 * the guest composes the items around the ones the host reports laid out, each item one
 * `ExtraLazyItem` the host renders in the real `CarouselItemScope` (so `maskClip` and `maskBorder`, the
 * generated scope's members, are the real ones on the host). An item outside the window is a placeholder.
 */

/** The `currentItem` field's tag in the generated `CarouselState` proxy (core.lock.json's remote members, append-only). */
internal const val CAROUSEL_CURRENT_ITEM = 2

/** The item count's argument in the proxy's factory (`rememberCarouselState(itemCount = …)`, sampled by the proxy). */
internal const val CAROUSEL_ITEM_COUNT_ARG = "itemCount"

/**
 * The window of a generated carousel. The item count is the one the screen gave `rememberCarouselState`
 * (the proxy samples its lambda and sends it to the host's state), so both sides count the same items.
 * The carousel's commands (`scrollToItem`) run on the host's state; the window follows the host's report.
 */
@Composable
@KeliverGeneratedApi
public fun rememberCarouselWindow(state: CarouselState, content: @Composable CarouselItemScope.(item: Int) -> Unit): LazyWindow {
  val site = currentCompositeKeyHash
  val window = remember(state) {
    // Peeked, not read: the window does not observe the item (the viewport event moves it).
    val initial = state.remote.peek(CAROUSEL_CURRENT_ITEM)?.jsonPrimitive?.intOrNull ?: 0
    LazyWindow(initial, { null }, { _, _, _ -> }, site, preload = pagerPreload())
  }
  val count = state.remote.wire.init[CAROUSEL_ITEM_COUNT_ARG]?.jsonPrimitive?.intOrNull ?: 0
  window.itemStates = rememberLazyItemStates()
  window.update(content, count) { ItemIntervals().apply { add(count, null) { item -> CarouselItemScopeInstance.content(item) } } }
  return window
}
