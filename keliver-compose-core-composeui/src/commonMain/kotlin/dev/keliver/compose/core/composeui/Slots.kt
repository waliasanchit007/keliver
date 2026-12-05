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
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keliver.RedwoodCodegenApi

/*
 * MS4-09: what a slot that takes a value needs on the host (docs/COMPOSE_GENERATOR_DESIGN.md §9).
 * The generated renderers call these three; each is the host side of one slot kind. The two a renderer of an optional
 * group calls (`BottomSheetScaffold`'s padded content, MS4-18) are public for generated code only (@RedwoodCodegenApi).
 */

/**
 * The host-measured paddings in scope, by the handle the guest named: what `HostPaddingValues` resolves to.
 * A handle that is not in it was used outside the slot it came from (the host reports it once and draws zero padding: [resolveHostPadding]).
 */
internal val LocalHostPaddings = compositionLocalOf<Map<Int, PaddingValues>> { emptyMap() }

/**
 * K6, `Scaffold`'s content: [content] sees the real [padding] under the guest's [handle], so a
 * `Modifier.padding(innerPadding)` or `contentPadding = innerPadding` inside it resolves in the same
 * composition, with no round trip. An outer scaffold's handle stays resolvable inside an inner one.
 */
@Composable
@RedwoodCodegenApi
public fun ProvideHostPadding(handle: Int, padding: PaddingValues, content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalHostPaddings provides (LocalHostPaddings.current + (handle to padding)), content)
}

/**
 * The padding the guest's [handle] names, in the slot that was passed it. A handle the host has no padding for
 * (the guest used `innerPadding` outside the slot it came from, or after its `Scaffold` left) is a contract
 * violation of the guest's, but never a crash of the host: it is reported once to the mismatch channel
 * ([reportMismatchOnce]) and draws zero padding.
 */
@Composable
internal fun resolveHostPadding(handle: Int): PaddingValues = LocalHostPaddings.current[handle]
  ?: run {
    reportMismatchOnce(
      "Scaffold innerPadding (handle $handle): the host has no padding for it; zero padding instead. " +
        "innerPadding is valid only inside the Scaffold content it was passed to; do not keep it or hand it to another slot.",
    )
    PaddingValues(0.dp)
  }

/**
 * K6, the host's report back to the guest (review of #351, M2): when the guest asked for it ([asked]: it read a
 * value of `innerPadding`, so its stub set the report event), sends [padding]'s start, top, end and bottom in Dp
 * after layout, and again when they change. Nothing is sent otherwise, so `Modifier.padding(innerPadding)` costs
 * no message.
 */
@Composable
@RedwoodCodegenApi
public fun ReportHostPadding(padding: PaddingValues, asked: Boolean, report: (Float, Float, Float, Float) -> Unit) {
  if (!asked) return
  val latest by rememberUpdatedState(report)
  val direction = LocalLayoutDirection.current
  val start = padding.calculateStartPadding(direction).value
  val top = padding.calculateTopPadding().value
  val end = padding.calculateEndPadding(direction).value
  val bottom = padding.calculateBottomPadding().value
  LaunchedEffect(start, top, end, bottom) { latest(start, top, end, bottom) }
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
