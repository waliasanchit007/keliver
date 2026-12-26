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

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraSharedElement
import dev.keliver.compose.core.widget.ExtraSharedTransitionLayout

/*
 * MS4-48 slice 1, shared elements within a screen (docs/COMPOSE_GENERATOR_DESIGN.md §42). The renderer calls Compose's real
 * `SharedTransitionLayout` and `Modifier.sharedElement`, so lookahead, matching, the bounds animation and the overlay are
 * Compose's own and nothing crosses the bridge while a transition runs. The layout gives its real `SharedTransitionScope` to
 * the scope chain (design §31); the modifier names its scopes by distance on that chain (the guest computed it where the
 * widget that carries the modifier was emitted), and `AnimatedVisibility`'s and `AnimatedContent`'s own scopes are on it too.
 */

/** `SharedTransitionLayout`: see the file comment. */
internal class ComposeUiExtraSharedTransitionLayout :
  ExtraSharedTransitionLayout<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  override val content: ScopedChildren = ScopedChildren()

  init {
    // A slot that gives a `SharedTransitionScope` provides it down the composition, for the modifiers below it.
    ScopeChain.need(SharedTransitionScope::class)
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val owner = this
    SharedTransitionLayout(modifier = incoming.applyGenerated(modifier, owner)) {
      content.Render(this)
    }
  }
}

private const val SHARED_ELEMENT = 0

/**
 * `Modifier.sharedElement(…)` at its place in the chain. The two scopes are the `layout`-th enclosing `SharedTransitionScope` and
 * the `visibility`-th enclosing `AnimatedVisibilityScope` (0 = the nearest). A tree this host renders differently (a scope that is
 * not on the chain) is reported once and the modifier left out: the widget is drawn, and never a throw in the host's composition.
 * So is an element in a window (a sheet, a dialog, a popup) whose `SharedTransitionLayout` is outside of it: Compose itself throws
 * there ("layouts are not part of the same hierarchy"), so the host leaves the element unshared.
 */
@Composable
internal fun Modifier.applyExtraSharedElement(e: ExtraSharedElement, owner: GeneratedWidget?): Modifier {
  if (e.kind != SHARED_ELEMENT) {
    GeneratedMismatches.report("shared element kind ${e.kind} (this host builds sharedElement only)")
    return this
  }
  val enclosing = nthScope(SharedTransitionScope::class, e.layout)
  val layout = enclosing?.scope as? SharedTransitionScope
  val visibility = nthScope(AnimatedVisibilityScope::class, e.visibility)?.scope as? AnimatedVisibilityScope
  if (layout == null || visibility == null) {
    reportMissingModifierScope("Modifier.sharedElement", if (layout == null) "SharedTransitionScope" else "AnimatedVisibilityScope", null)
    return this
  }
  if (!enclosing.sameWindow) {
    reportMismatchOnce(
      "Modifier.sharedElement: the element is in a sheet, a dialog or a popup and its SharedTransitionLayout is outside of it, where " +
        "Compose cannot share; the element is drawn unshared. Put the SharedTransitionLayout inside the window",
    )
    return this
  }
  val placeholder = if (e.placeholderSize == 1) {
    SharedTransitionScope.PlaceholderSize.AnimatedSize
  } else {
    SharedTransitionScope.PlaceholderSize.ContentSize
  }
  val chain = this
  return with(layout) {
    val state = rememberSharedContentState(e.key)
    chain.sharedElement(
      sharedContentState = state,
      animatedVisibilityScope = visibility,
      placeholderSize = placeholder,
      renderInOverlayDuringTransition = e.renderInOverlayDuringTransition,
      zIndexInOverlay = e.zIndexInOverlay,
    )
  }
}
