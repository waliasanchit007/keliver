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
import dev.keliver.compose.core.compose.extraRevealBack
import dev.keliver.compose.material3.IconButton
import dev.keliver.compose.ui.Modifier
import dev.keliver.nav.ExperimentalKeliverNavKindApi

/**
 * For a CUSTOM shell only: the shell's own back button (NF5 B4d, docs/SHOW_BEFORE_COMPUTE.md 3.2). While the host shows a revealed
 * screen's shell, nothing reaches the guest, and a tap on a widget marked with this is the host's back: the list is shown, the guest
 * is told to undo the navigation. In a live screen it is an ordinary widget and its own click runs, as always:
 *
 * ```
 * IconButton(onClick = { nav.pop() }, modifier = Modifier.revealBack()) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
 * ```
 *
 * A screen built on core's `TopAppBar` family writes nothing: the host takes a tap on the `navigationIcon` slot as back. An ordinary
 * modifier function, like `revealsPrepared`: the mark travels with the widget, and a host that does not reveal ignores it.
 */
@ExperimentalKeliverNavKindApi
public fun Modifier.revealBack(): Modifier = extraRevealBack()

/**
 * An `IconButton` for a custom shell's back button, marked [revealBack] by itself (the host does not act on the mark while [enabled]
 * is false, as the button does nothing then either). [onClick] is
 * the ordinary back (`nav.pop()`): it runs in a live screen, and in the shell the host takes the tap as back before the guest could.
 */
@ExperimentalKeliverNavKindApi
@Composable
public fun KeliverNavBackButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  content: @Composable () -> Unit,
) {
  IconButton(onClick = onClick, modifier = modifier.extraRevealBack(enabled), enabled = enabled, content = content)
}
