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

import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.Dp

/*
 * MS4-09: what a slot that takes a value needs on the host (docs/COMPOSE_GENERATOR_DESIGN.md §9).
 * The generated renderers call these three; each is the host side of one slot kind.
 */

/** The host-measured paddings in scope, by the handle the guest named: what `HostPaddingValues` resolves to. */
internal val LocalHostPaddings = compositionLocalOf<Map<Int, PaddingValues>> { emptyMap() }

/**
 * K6, `Scaffold`'s content: [content] sees the real [padding] under the guest's [handle], so a
 * `Modifier.padding(innerPadding)` or `contentPadding = innerPadding` inside it resolves in the same
 * composition, with no round trip. An outer scaffold's handle stays resolvable inside an inner one.
 */
@Composable
internal fun ProvideHostPadding(handle: Int, padding: PaddingValues, content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalHostPaddings provides (LocalHostPaddings.current + (handle to padding)), content)
}

/**
 * K6, `BoxWithConstraints`: reports the measured constraints to the guest when they change (Dp values;
 * `-1` for an unbounded maximum, as JSON has no infinity). One round trip: the guest composes its
 * content once it has them.
 */
@Composable
internal fun ReportConstraints(scope: BoxWithConstraintsScope, report: (Float, Float, Float, Float) -> Unit) {
  val latest by rememberUpdatedState(report)
  with(scope) {
    LaunchedEffect(minWidth, minHeight, maxWidth, maxHeight) {
      fun Dp.wire() = if (this == Dp.Infinity) -1f else value
      latest(minWidth.wire(), minHeight.wire(), maxWidth.wire(), maxHeight.wire())
    }
  }
}

/** The composables a slot that places one (K8: `decorationBox`'s `innerTextField`) offers its children, by name. */
internal val LocalSlotPlaceholders = compositionLocalOf<Map<String, @Composable () -> Unit>> { emptyMap() }

/** K8: [content] (the guest's decoration) can place [inner] where its `SlotPlaceholder(name)` is. */
@Composable
internal fun ProvideSlotPlaceholder(name: String, inner: @Composable () -> Unit, content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalSlotPlaceholders provides (LocalSlotPlaceholders.current + (name to inner)), content)
}
