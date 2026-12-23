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
package dev.keliver.treehouse.composeui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.ui.ThemeSnapshot

/**
 * The host's theme as numbers (docs/COMPOSE_GENERATOR_DESIGN.md §44): [TreehouseContent] sends it to the guest in
 * `UiConfiguration.theme`, on the first configuration and on every change. A host that declares
 * `keliver.themeSnapshot@1` provides it under its `MaterialTheme` (`themeSnapshot()` of keliver-compose-core-composeui);
 * the default null sends none, and a guest read answers from the Material 3 baseline. Host-side plumbing, behind
 * [ExperimentalKeliverHostFeaturesApi] like the other host features; no app author calls it.
 */
@ExperimentalKeliverHostFeaturesApi
public val LocalThemeSnapshot: ProvidableCompositionLocal<ThemeSnapshot?> = compositionLocalOf { null }
