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
package dev.keliver.nav

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the host reveals prepared screens (NF5 B4c, docs/SHOW_BEFORE_COMPUTE.md 3.2): true inside a [KeliverNavHost] whose host
 * declares `keliver.nav.reveal@1` (with `retainedContainer@2`) and whose app declares kinds. `Modifier.revealsPrepared(kind)`
 * (keliver-nav-core-frame) reads it and adds its wire element only where it is true, so a guest on a host without the feature, or an
 * app without kinds, sends the modifier to nobody and its rows send what they always did. An app never reads it.
 */
@ExperimentalKeliverNavKindApi
public val LocalKeliverNavRevealsPrepared: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }
