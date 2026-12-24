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
package dev.keliver.compose.foundation

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * Which visit the content is composed for, where one composition serves several screens in turn: a prepared navigation entry is
 * composed once and opened for one item after another. It changes when the entry is put away, before the next item is known, so
 * nothing extra runs when the next one opens. Null anywhere else (one composition, one screen, as in Compose).
 *
 * `rememberLazyListState`, `rememberScrollState` and the generated factories (`rememberPagerState`, `rememberLazyGridState`,
 * `rememberDrawerState`, …) make a new state when it changes: in Compose the next item's screen is a new
 * composition whose list starts at the top, wherever the state is hoisted.
 */
@KeliverGeneratedApi
public val LocalContentVisit: ProvidableCompositionLocal<Int?> = compositionLocalOf { null }
