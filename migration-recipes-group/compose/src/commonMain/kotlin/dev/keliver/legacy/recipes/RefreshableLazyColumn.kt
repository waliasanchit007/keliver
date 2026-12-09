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
package dev.keliver.legacy.recipes

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListScope
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshBox
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshDefaults
import dev.keliver.compose.material3.pulltorefresh.rememberPullToRefreshState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color

/**
 * MS4-31's recipe for legacy `RefreshableLazyList` (vertical). It is GUEST code, a composition of the generated API,
 * not a host app component: its `content` is a `LazyListScope` block, which cannot cross an app component. It lives in
 * the recipes' guest module beside the generated stubs, and an adopter copies it into its own guest sources.
 *
 * [isRefreshing] is the legacy `refreshing`, [onRefresh] its (nullable) `onRefresh`, [pullRefreshContentColor] the
 * indicator's colour (legacy `pullRefreshContentColor`, a UInt ARGB). The pull indicator is the generated
 * `PullToRefreshDefaults.Indicator` (MS4-18's remainder, PR #408), so it tracks the pull on the host every frame.
 * The legacy windowing properties (`itemsBefore`, `itemsAfter`, `onViewportChanged`, `scrollItemIndex`) and
 * `placeholder` have no counterpart: the migration tool reports or drops them.
 */
@Composable
public fun RefreshableLazyColumn(
  isRefreshing: Boolean,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
  pullRefreshContentColor: Color = Color(0xFF000000),
  content: LazyListScope.() -> Unit,
) {
  val state = rememberPullToRefreshState()
  PullToRefreshBox(
    isRefreshing = isRefreshing,
    onRefresh = onRefresh,
    modifier = modifier,
    state = state,
    indicator = {
      PullToRefreshDefaults.Indicator(
        state = state,
        isRefreshing = isRefreshing,
        modifier = Modifier.align(Alignment.TopCenter),
        color = pullRefreshContentColor,
      )
    },
  ) {
    LazyColumn(content = content)
  }
}
