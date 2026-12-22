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
import dev.keliver.compose.extras.revealBackWire
import dev.keliver.compose.material3.IconButton
import dev.keliver.compose.ui.Modifier
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.LocalKeliverNavRevealsPrepared

/**
 * The shell's own back button (NF5 B4d, docs/SHOW_BEFORE_COMPUTE.md 3.2): while the host shows a revealed screen's shell, nothing
 * reaches the guest, and a tap on a widget marked with this is the host's back: the list is shown, the guest is told to undo the
 * navigation. In a live screen it is an ordinary widget and its own click runs, as always:
 *
 * ```
 * IconButton(onClick = { nav.pop() }, modifier = Modifier.revealBack()) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
 * ```
 *
 * [KeliverNavBackButton] does it itself; a custom shell with its own back button marks that button. Where the host does not reveal
 * (no `keliver.nav.reveal@1`, no kinds), this returns the modifier unchanged and sends nothing.
 */
@ExperimentalKeliverNavKindApi
@OptIn(KeliverExperimentalApi::class)
@Composable
public fun Modifier.revealBack(): Modifier = if (LocalKeliverNavRevealsPrepared.current) revealBackWire() else this

/**
 * An `IconButton` for the screen's back button, marked [revealBack] by itself. [onClick] is the ordinary back (`nav.pop()`): it runs
 * in a live screen, and in the shell the host takes the tap as back before the guest could. An app writes it where it would write
 * `IconButton`, and nothing else changes.
 */
@ExperimentalKeliverNavKindApi
@Composable
public fun KeliverNavBackButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  content: @Composable () -> Unit,
) {
  IconButton(onClick = onClick, modifier = modifier.revealBack(), enabled = enabled, content = content)
}
