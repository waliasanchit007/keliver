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
package dev.keliver.compose.extras

import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.core.compose.ExtraEntryKindImpl
import dev.keliver.compose.core.compose.ExtraRevealBackImpl
import dev.keliver.compose.core.compose.ExtraRevealsPreparedImpl
import dev.keliver.compose.ui.Modifier

/**
 * A Keliver extra, not Compose API, and not for apps: the wire element of `Modifier.revealsPrepared(kind)` (NF5 B4c, extras level
 * 7), unconditionally. An app writes keliver-nav's `Modifier.revealsPrepared(kind)` (keliver-nav-core-frame), which adds this only
 * where the host declares `keliver.nav.reveal@1`: a host without the feature does not know the element.
 */
@KeliverExperimentalApi
@RedwoodCodegenApi
public fun Modifier.revealsPreparedWire(kindId: String): Modifier = then(ExtraRevealsPreparedImpl(kind = kindId))

/**
 * A Keliver extra, not Compose API, and not for apps: on a retained entry, the id of the kind it is the prepared entry of (extras
 * level 7), so the host finds the entry a marked row reveals. keliver-nav's frame adds it, only where the host declares
 * `keliver.nav.reveal@1`.
 */
@KeliverExperimentalApi
@RedwoodCodegenApi
public fun Modifier.entryKindWire(kindId: String): Modifier = then(ExtraEntryKindImpl(kind = kindId))

/**
 * A Keliver extra, not Compose API, and not for apps: the wire element of `Modifier.revealBack()` (NF5 B4d, extras level 8),
 * unconditionally. An app writes keliver-nav's `Modifier.revealBack()` (keliver-nav-core-frame), which adds this only where the
 * host declares `keliver.nav.reveal@1`: a host without the feature does not know the element.
 */
@KeliverExperimentalApi
public fun Modifier.revealBackWire(): Modifier = then(ExtraRevealBackImpl(enabled = true))
