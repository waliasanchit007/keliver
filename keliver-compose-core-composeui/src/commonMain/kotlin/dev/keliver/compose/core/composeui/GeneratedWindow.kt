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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import dev.keliver.RedwoodCodegenApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalContentShown

// A window (a dialog, a sheet, a menu, a popup, a tooltip) is a root of its own, over everything: neither the retained container's
// "not measured, not placed" nor the cached frame's "not drawn" reaches it. So a window of a screen the user does not see is not
// opened at all, here, in the one place every generated window goes through (`Emitter.isWindow`).

/** Whether the content is in an inert shell (a revealed entry that is placed but not live yet, NF5 B4b): drawn, but no window opens over it. */
internal val LocalRetainedInert = compositionLocalOf { false }

/**
 * Whether the content is in a retained entry that declares its state. Such an entry can be held by a section that registers while the
 * entry's content composes ([EntrySections]), after the container read the entry as shown: nothing is placed then, but a window composed in
 * the same pass would be open for a frame. So there a window opens one pass after the one it appears in.
 */
internal val LocalEntryDeclaresState = compositionLocalOf { false }

/** The registry a window's content saves in: the one around the window ([GeneratedWindow]), not the one the platform's window brings. */
private val LocalWindowSavedState = compositionLocalOf<SaveableStateRegistry?> { null }

/**
 * Whether a window may be open here: false in a hidden entry of a retained stack and in a prepared one ([LocalRetainedHidden]), in an inert
 * shell, and in the live content while a cached frame still covers it ([LocalContentShown]).
 */
@Composable
private fun windowsMayOpen(): Boolean {
  val shown = LocalContentShown.current && !LocalRetainedHidden.current && !LocalRetainedInert.current
  val waits = LocalEntryDeclaresState.current
  var composed by remember(shown) { mutableStateOf(!waits) }
  // The container reads its entries again after this pass, before the next one: if a new section holds this entry, it is hidden then.
  if (shown && !composed) SideEffect { composed = true }
  return shown && composed
}

/**
 * Every generated window: [window] calls the real Compose function (`AlertDialog`, `ModalBottomSheet`, `DropdownMenu`…). In content that is
 * not on screen the window is not opened, and nothing asks the guest to dismiss it; it opens when the content is shown. What the renderer
 * holds (the sheet's and the scroll's states, the guest's properties and children) stays composed around it; what the window's content
 * remembers with `rememberSaveable` (a list's position, a field's text) is kept while it is closed and given back.
 *
 * [onBack] is the guest's `windowBack` event: sent while a `BackHandler` inside the window is enabled (U86, the guest's `WindowBack`),
 * null when there is none.
 */
@Composable
@RedwoodCodegenApi
public fun GeneratedWindow(onBack: (() -> Unit)?, window: @Composable () -> Unit) {
  val kept = rememberSaveableStateHolder()
  val back = rememberUpdatedState(onBack)
  if (!windowsMayOpen()) return
  kept.SaveableStateProvider(WINDOW) {
    CompositionLocalProvider(
      LocalWindowSavedState provides LocalSaveableStateRegistry.current,
      LocalWindowBack provides back,
      content = window,
    )
  }
}

private const val WINDOW = "window"

/** The guest's back event of the window around ([GeneratedWindow]). */
private val LocalWindowBack = compositionLocalOf<State<(() -> Unit)?>?> { null }

/**
 * A `BackHandler` of the platform's, on the dispatcher that Compose's own `BackHandler` would use at this place: inside a window's content it
 * is newer than the window's dismissal, so back comes here first where it does in Compose.
 */
@Composable
internal expect fun WindowBackHandler(enabled: Boolean, onBack: () -> Unit)

/**
 * A window's slot ([ScopedChildren.Render] with `window`). Android gives a dialog a saved-state registry of its own, which would forget
 * with the window: the slot saves around it. Back inside the window: the guest's handlers are asked first ([WindowBackHandler]), and every
 * back of the content goes to the guest: the host's own back (NF1, the reveal's) belongs to the screen's dispatcher, not to a window's.
 */
@Composable
internal fun WindowSlot(content: @Composable () -> Unit) {
  val kept = LocalWindowSavedState.current
  val back = LocalWindowBack.current
  // A density the guest provided holds in a window too (§61).
  val density = LocalGuestDensity.current ?: LocalDensity.current
  if (kept == null || back == null) return CompositionLocalProvider(LocalDensity provides density, content = content)
  WindowBackHandler(enabled = back.value != null, onBack = remember(back) { { back.value?.invoke() } })
  CompositionLocalProvider(
    LocalSaveableStateRegistry provides kept,
    LocalHostBackDispatcher provides null,
    LocalRevealBackDispatcher provides null,
    LocalDensity provides density,
    content = content,
  )
}

/**
 * The content of a widget that is no window but takes back itself (a drawer's sheet, an expanded search bar), called INSIDE its slot. As in
 * [WindowSlot]: the guest's handlers in there ([onBack], its `windowBack` event, null while none is enabled) are newer than the widget's
 * own, so they are asked first, and every back of the content goes to the guest (KNOWN_BUGS U90). Content that is not on show takes none, as
 * no window opens there ([windowsMayOpen]).
 */
@Composable
@RedwoodCodegenApi
public fun ContentBack(onBack: (() -> Unit)?, content: @Composable () -> Unit) {
  val newest by rememberUpdatedState(onBack)
  val may = windowsMayOpen()
  WindowBackHandler(enabled = onBack != null && may, onBack = remember { { newest?.invoke() } })
  CompositionLocalProvider(LocalHostBackDispatcher provides null, LocalRevealBackDispatcher provides null, content = content)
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
