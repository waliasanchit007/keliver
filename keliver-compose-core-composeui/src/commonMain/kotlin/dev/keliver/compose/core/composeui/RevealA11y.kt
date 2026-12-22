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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.restoreFocusedChild
import androidx.compose.ui.focus.saveFocusedChild
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp

/*
 * NF5 B4e (docs/SHOW_BEFORE_COMPUTE.md 3.2, "Accessibility", docs/nf5-b4/DESIGN.md 4c): what a reveal is for a screen reader, a
 * keyboard and focus. Nothing here is public, and an app without reveals never reaches it.
 */

/** The live region starts this long after the tap, so a reveal that goes live sooner never queues a announcement behind the pane's title. */
internal const val REVEAL_LIVE_REGION_DELAY_MS: Long = 500L

/**
 * The ONE node an inert shell has in semantics (the layer over it carries it; the shell's own nodes and the entry shown before the
 * tap are cleared). It is an indeterminate progress bar: the platform names that in the user's language ("In progress" on Android),
 * and no host or guest code adds a string. Compose has no "busy" property; an indeterminate progress bar is what it has. [live] makes it
 * a polite live region (from [REVEAL_LIVE_REGION_DELAY_MS]); [onDismiss], when given, is the escape gesture (VoiceOver's two-finger scrub).
 * It has no click and no focusable child.
 */
internal fun Modifier.revealLoadingSemantics(live: Boolean, onDismiss: (() -> Boolean)?): Modifier = clearAndSetSemantics {
  progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
  if (live) liveRegion = LiveRegionMode.Polite
  // The action answers what the reveal's back answered: a back that consumed nothing is not "handled".
  if (onDismiss != null) dismiss { onDismiss() }
}

/** One entry slot's focus: whether a field in it has it, whether the slot is unreachable, and what a reveal took from it. */
internal class FocusHolder {
  var hasFocus = false
  var hidden = false

  /** A field here had focus when a reveal made the slot unreachable, and the reveal has not ended live (yet). */
  var restoreAfterReveal = false

  /** Whether the keyboard was up when that field lost focus. */
  var keyboardWasOpen = false

  /** Made only for a slot of a container whose guest can reveal (an ordinary screen never asks for it). */
  val requester by lazy(LazyThreadSafetyMode.NONE) { FocusRequester() }

  /**
   * The slot's focus rule, run after each composition of it. An unreachable slot must not keep focus (or the keyboard a focused text
   * field holds). If that is a reveal doing it, the focus is owed back unless the reveal ends with the detail live (then the slot
   * stays unreachable, and the debt is dropped: an ordinary hide never gives focus back).
   */
  fun keepOrDropFocus(unreachable: Boolean, revealing: Boolean, keeper: FocusKeeper?, focusManager: FocusManager) {
    hidden = unreachable
    if (!unreachable) return
    if (hasFocus) {
      restoreAfterReveal = revealing && keeper != null
      if (restoreAfterReveal && keeper != null) {
        keyboardWasOpen = keeper.keyboardOpen()
        // The group remembers which of its children had focus; a plain clear forgets it.
        requester.saveFocusedChild()
        focusManager.clearFocus(force = true)
        // Focus waits on the keeper's own node while the reveal is on, so that "nobody else took it" can be seen at the end.
        keeper.hold()
      } else {
        focusManager.clearFocus(force = true)
      }
    } else if (!revealing) {
      restoreAfterReveal = false
    }
  }

  /**
   * After layout, in the frame the slot is placed again: focus goes back to the exact field that had it, or nowhere. It is not given
   * back if something else took the focus meanwhile ([FocusKeeper.held] is false), nor to a container (when Compose cannot name the
   * field, `restoreFocusedChild` answers false and the keeper's hold ends with its layer: nothing is focused). The keyboard is hidden
   * only if it was down.
   */
  fun restoreIfDue(keeper: FocusKeeper?) {
    if (!restoreAfterReveal || hidden || keeper == null) return
    restoreAfterReveal = false
    val held = keeper.held
    keeper.held = false
    if (!held) return
    if (requester.restoreFocusedChild()) keeper.restores++
    if (!keyboardWasOpen) keeper.hideKeyboard()
  }
}

/** Names the slot's focus group (put BEFORE `focusGroup()`), so the group can remember which child had focus. None without a [keeper]. */
internal fun Modifier.nameFocusGroup(focus: FocusHolder, keeper: FocusKeeper?): Modifier =
  if (keeper == null) this else focusRequester(focus.requester)

/**
 * Put AFTER `focusGroup()`: the slot's group takes focus back to the field that had it ([FocusHolder.restoreIfDue], in the frame the
 * slot is placed). With no [keeper] (a guest that cannot reveal) this is [Modifier] itself: no position callback.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.giveFocusBack(focus: FocusHolder, keeper: FocusKeeper?): Modifier =
  if (keeper == null) this else onGloballyPositioned { focus.restoreIfDue(keeper) }

/**
 * B4e, focus (docs/nf5-b4/DESIGN.md 4c): what the container needs to give a text field's focus back after a reveal that ended without
 * the detail going live. The keyboard's state is read where it is known (the window's insets) and written where it is known (the
 * platform's keyboard controller), both bound by [BindFocusKeeper]; a test sets them.
 */
internal class FocusKeeper {
  /** Whether the soft keyboard is up now. */
  var keyboardOpen: () -> Boolean = { false }

  /** Hides it. */
  var hideKeyboard: () -> Unit = {}

  /** How often focus was given back (a plain counter; a test reads it). */
  var restores = 0

  /** The node focus waits on while a reveal is on (in the layer over the shell), and whether it has focus now. */
  val sentinel = FocusRequester()
  var held = false

  /** Whether the machine still wants the layer (an inert shell is drawn); set by the container. */
  var layerWanted: () -> Boolean = { false }

  /** Takes focus to the sentinel. A layer not composed (yet) means nothing is held and nothing will be given back. */
  fun hold() {
    held = false
    pending = !tryRequest()
  }

  /** The sentinel is new in the frame of the tap: if it could not take focus before it was placed, it does so when it is. */
  fun holdIfPending() {
    if (pending) pending = !tryRequest()
  }

  private var pending = false

  private fun tryRequest(): Boolean = try {
    sentinel.requestFocus()
  } catch (_: IllegalStateException) {
    false // no layer yet
  }
}

/** The keeper's node: focusable, no semantics, no size to speak of. Whoever else takes focus makes [FocusKeeper.held] false. */
@Composable
internal fun FocusSentinel(keeper: FocusKeeper) {
  Box(
    Modifier
      .size(1.dp)
      .focusRequester(keeper.sentinel)
      .onFocusChanged {
        // The layer's own removal also ends its focus: that is not "someone else took it" (the machine no longer wants the layer).
        if (it.isFocused) {
          keeper.held = true
        } else if (keeper.layerWanted()) {
          keeper.held = false
        }
      }
      .focusTarget()
      .onGloballyPositioned { keeper.holdIfPending() }
      .clearAndSetSemantics {},
  )
}

/** Binds [keeper] to the window's keyboard. Composed only while the guest can reveal (an ordinary screen composes none of it). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BindFocusKeeper(keeper: FocusKeeper) {
  val controller = LocalSoftwareKeyboardController.current
  val insets = WindowInsets.ime
  val density = LocalDensity.current
  SideEffect {
    keeper.keyboardOpen = { insets.getBottom(density) > 0 }
    keeper.hideKeyboard = { controller?.hide() }
  }
}
