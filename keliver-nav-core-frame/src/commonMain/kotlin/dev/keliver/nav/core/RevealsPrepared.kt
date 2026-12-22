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
package dev.keliver.nav.core

import androidx.compose.runtime.Composable
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.extras.revealsPreparedWire
import dev.keliver.compose.ui.Modifier
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.LocalKeliverNavRevealsPrepared

/**
 * The row's click opens [kind]'s screen, which the host has prepared: on a tap the host shows it at once and the click then binds
 * it (NF5 B4c, docs/SHOW_BEFORE_COMPUTE.md 3.2). The row's click stays Compose's own:
 *
 * ```
 * Row(Modifier.clickable { nav.navigate(Route.Order(id)) }.revealsPrepared(OrderKind)) { … }
 * Card(onClick = { nav.navigate(Route.Order(id)) }, modifier = Modifier.revealsPrepared(OrderKind)) { … }
 * ```
 *
 * Mark only a row whose click navigates to [kind]'s route synchronously: a click that checks or loads first is answered "no
 * navigation" and opens the screen the ordinary way, after the shell was shown for nothing. Where the host does not reveal
 * (no `keliver.nav.reveal@1`, no kinds, a frame that cannot carry it), this returns the modifier unchanged and sends nothing; the
 * order in the chain does not matter.
 */
@ExperimentalKeliverNavKindApi
@OptIn(KeliverExperimentalApi::class)
@Composable
public fun Modifier.revealsPrepared(kind: KeliverNavKind<*, *>): Modifier =
  if (LocalKeliverNavRevealsPrepared.current && kind.revealable) revealsPreparedWire(kind.id) else this
