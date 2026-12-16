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
package dev.keliver.compose.animation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember

// MS4-48 slice 1 (docs/COMPOSE_GENERATOR_DESIGN.md §42.2): scope identity. Every `AnimatedVisibility`, `AnimatedContent` and
// `SharedTransitionLayout` call makes its OWN scope object (no singleton), and records its place in a composition-local chain of
// the enclosing scopes of its kind. A shared-element modifier names its scopes by DISTANCE up that chain, computed where the
// widget that carries the modifier is emitted; the host walks its own chain (design §31) the same number of links.

/** One link of a chain of enclosing scopes of one kind (nearest first). */
internal class GuestScopeNode(val scope: Any, val parent: GuestScopeNode?) {
  /** How many links up from this one (0 = this one) [target] is, or -1 when it is not on the chain. */
  fun distanceTo(target: Any): Int {
    var node: GuestScopeNode? = this
    var distance = 0
    while (node != null) {
      if (node.scope === target) return distance
      node = node.parent
      distance++
    }
    return -1
  }
}

/** The enclosing `AnimatedVisibilityScope`s (an `AnimatedContentScope` is one). */
internal val LocalVisibilityScopes = compositionLocalOf<GuestScopeNode?> { null }

/** The enclosing `SharedTransitionScope`s. */
internal val LocalSharedTransitionScopes = compositionLocalOf<GuestScopeNode?> { null }

/** Composes [content] with [scope] as the nearest link of [local]'s chain. */
@Composable
internal fun ProvideScope(local: ProvidableCompositionLocal<GuestScopeNode?>, scope: Any, content: @Composable () -> Unit) {
  val parent = local.current
  val node = remember(scope, parent) { GuestScopeNode(scope, parent) }
  CompositionLocalProvider(local provides node) { content() }
}

private class AnimatedVisibilityScopeImpl : AnimatedVisibilityScope

/**
 * The scope of one `AnimatedVisibility` call, made for that call (the generator's `scopeWrappers`, core.json): [content] is
 * composed on it, and the call takes its place in the chain of enclosing visibility scopes.
 */
@Composable
internal fun withAnimatedVisibilityScope(content: @Composable (AnimatedVisibilityScope) -> Unit) {
  val scope = remember { AnimatedVisibilityScopeImpl() }
  ProvideScope(LocalVisibilityScopes, scope) { content(scope) }
}

/** As Compose's: `AnimatedContent`'s content is an `AnimatedVisibilityScope` too (`sharedElement` takes `this@AnimatedContent`). */
public interface AnimatedContentScope : AnimatedVisibilityScope

internal class AnimatedContentScopeImpl : AnimatedContentScope
