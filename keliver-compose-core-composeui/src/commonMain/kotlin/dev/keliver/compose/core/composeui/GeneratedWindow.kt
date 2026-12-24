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
@file:OptIn(ExperimentalMaterial3Api::class, KeliverFrameWidgetApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import dev.keliver.RedwoodCodegenApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalContentShown

// A window (a dialog, a sheet, a menu, a popup, a tooltip) is a root of its own, over everything: neither the retained container's
// "not measured, not placed" nor the cached frame's "not drawn" reaches it. So a window of a screen the user does not see is not
// opened at all, here, in the one place every generated window goes through (`Emitter.isWindow`).

/** Whether the content is in an inert shell (a revealed entry that is placed but not live yet, NF5 B4b): drawn, but no window opens over it. */
internal val LocalRetainedInert = compositionLocalOf { false }

/** The registry a window's content saves in: the one around the window ([GeneratedWindow]), not the one the platform's window brings. */
private val LocalWindowSavedState = compositionLocalOf<SaveableStateRegistry?> { null }

/**
 * Whether a window may be open here: false in a hidden entry of a retained stack and in a prepared one ([LocalRetainedHidden]), in an inert
 * shell, and in the live content while a cached frame still covers it ([LocalContentShown]).
 */
@Composable
private fun windowsMayOpen(): Boolean =
  LocalContentShown.current && !LocalRetainedHidden.current && !LocalRetainedInert.current

/**
 * Every generated window: [window] calls the real Compose function (`AlertDialog`, `ModalBottomSheet`, `DropdownMenu`…). In content that is
 * not on screen the window is not opened, and nothing asks the guest to dismiss it; it opens when the content is shown. What the renderer
 * holds (the sheet's and the scroll's states, the guest's properties and children) stays composed around it; what the window's content
 * remembers with `rememberSaveable` (a list's position, a field's text) is kept while it is closed and given back.
 */
@Composable
@RedwoodCodegenApi
public fun GeneratedWindow(window: @Composable () -> Unit) {
  val kept = rememberSaveableStateHolder()
  if (!windowsMayOpen()) return
  kept.SaveableStateProvider(WINDOW) {
    CompositionLocalProvider(LocalWindowSavedState provides LocalSaveableStateRegistry.current, content = window)
  }
}

private const val WINDOW = "window"

/** A window's slot ([ScopedChildren.Render] with `window`): Android gives a dialog a registry of its own, which would forget with the window. */
@Composable
internal fun WindowSlot(content: @Composable () -> Unit) {
  val kept = LocalWindowSavedState.current
  if (kept == null) content() else CompositionLocalProvider(LocalSaveableStateRegistry provides kept, content = content)
}

/**
 * The state a generated `TooltipBox` is called with: [state] itself (the guest's commands run on it), which reads as not visible while no
 * window may open. A tooltip box is not a window (it draws its anchor, which stays), its tooltip is: Compose opens it by `isVisible`.
 */
@Composable
@RedwoodCodegenApi
public fun rememberWindowTooltipState(state: TooltipState): TooltipState {
  val mayOpen = rememberUpdatedState(windowsMayOpen())
  return remember(state) {
    object : TooltipState by state {
      override val isVisible: Boolean get() = mayOpen.value && state.isVisible
    }
  }
}
