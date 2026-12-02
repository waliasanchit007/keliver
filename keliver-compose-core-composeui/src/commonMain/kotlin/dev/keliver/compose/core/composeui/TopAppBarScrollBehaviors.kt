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
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable

/**
 * The three scroll behaviours of Material 3's top app bar (MS4-39, hand-written: a behaviour is a nested-scroll
 * connection over the bar's state, which is not a member the generator can cross).
 *
 * The behaviour is made on the host, over the same real [TopAppBarState] the guest's `TopAppBarState` proxy
 * reports and sets (`GeneratedRemoteObjects`), so a drag of the content under the bar moves the state's
 * `heightOffset` and `contentOffset`, and the guest's observed fields follow. The top app bar's renderer
 * (MS4-18) takes a kind and the state's wire, and applies [TopAppBarScrollBehavior.nestedScrollConnection]
 * to the scrolling content with `Modifier.nestedScroll`.
 */
internal enum class TopAppBarScrollKind { Pinned, EnterAlways, ExitUntilCollapsed }

/** The behaviour of [kind] over the real [state]; Compose's own defaults (snap and fling specs) apply. */
@Composable
internal fun rememberTopAppBarScrollBehavior(kind: TopAppBarScrollKind, state: TopAppBarState): TopAppBarScrollBehavior = when (kind) {
  TopAppBarScrollKind.Pinned -> TopAppBarDefaults.pinnedScrollBehavior(state)
  TopAppBarScrollKind.EnterAlways -> TopAppBarDefaults.enterAlwaysScrollBehavior(state)
  TopAppBarScrollKind.ExitUntilCollapsed -> TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state)
}
