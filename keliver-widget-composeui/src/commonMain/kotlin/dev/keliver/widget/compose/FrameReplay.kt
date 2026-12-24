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
package dev.keliver.widget.compose

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.widget.KeliverFrameWidgetApi

/**
 * True for the widgets a cached first frame draws (NF5, docs/SHOW_BEFORE_COMPUTE.md 2.5), false
 * everywhere else. A widget that must draw differently from a stored frame (an animation that starts
 * at its end state, an image that may come from the disk cache only) reads it. `CachedFrameContent`
 * provides true.
 */
@KeliverFrameWidgetApi
public val LocalFrameReplay: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/**
 * Whether the content a widget draws in is on screen to the user (2.7). False while the live tree is
 * composed hidden beneath a cached frame, or beneath the app on show during an update swap (the 0.5
 * host templates); true from the swap on, and always true when neither is involved (the default). A host timer that belongs to a shown screen (a pager's auto-advance) starts
 * when this turns true, not when the widget is composed.
 */
@KeliverFrameWidgetApi
public val LocalContentShown: ProvidableCompositionLocal<Boolean> = compositionLocalOf { true }
