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

package dev.keliver.compose.foundation.pager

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
 * The guest half of the generated `HorizontalPager` and `VerticalPager` (MS4-38): the page content is
 * windowed as a lazy list's items are (LazyDsl.kt). The host's pager asks for each page it lays out;
 * the guest composes the pages around the ones the host reports visible (and, while a swipe settles,
 * around the page it settles on: the host's `targetPage`, its prediction), each page one
 * `ExtraLazyItem` the host renders in the real `PagerScope`. A page outside the window is a placeholder.
 */

/** The receiver of a pager's page content, as `androidx.compose.foundation.pager.PagerScope` (which has no members). */
public interface PagerScope

@PublishedApi
internal object PagerScopeInstance : PagerScope

/** The `currentPage` field's tag in the generated `PagerState` proxy (core.lock.json's remote members, append-only). */
internal const val PAGER_CURRENT_PAGE = 2

/** The page count's argument in the proxy's factory (`rememberPagerState(pageCount = …)`, sampled by the proxy). */
internal const val PAGER_PAGE_COUNT_ARG = "pageCount"

/**
 * The window of a generated pager. The page count is the one the screen gave `rememberPagerState`
 * (the proxy samples its lambda and sends it to the host's state), so both sides count the same pages.
 * The pager's commands (`scrollToPage`) run on the host's state; the window follows the host's report.
 */
@Composable
@KeliverGeneratedApi
public fun rememberPagerWindow(state: PagerState, pageContent: @Composable PagerScope.(page: Int) -> Unit): LazyWindow {
  val site = currentCompositeKeyHash
  val window = remember(state) {
    // Peeked, not read: the window does not observe the page (the viewport event moves it).
    val initial = state.remote.peek(PAGER_CURRENT_PAGE)?.jsonPrimitive?.intOrNull ?: 0
    LazyWindow(initial, { null }, { _, _, _ -> }, site, preload = pagerPreload())
  }
  val count = state.remote.wire.init[PAGER_PAGE_COUNT_ARG]?.jsonPrimitive?.intOrNull ?: 0
  window.itemStates = rememberLazyItemStates()
  window.update(pageContent, count) { ItemIntervals().apply { add(count, null) { page -> PagerScopeInstance.pageContent(page) } } }
  return window
}
