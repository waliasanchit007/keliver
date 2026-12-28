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
package dev.keliver.material.composeui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The guest's numbers reach these renderers as it sent them. Compose throws on some of them while it composes, lays out or draws,
 * where nothing catches it and the app ends; a faulty guest must at most draw its own screen wrong. These keep them in range.
 */

/** A distance Compose needs at least 0 (a corner, a padding, a border): a negative one is 0. */
internal val Int.guestDistance: Dp get() = coerceAtLeast(0).dp

/** A width or height: layout's constraints hold about 32,000 pixels on each of two axes, which [MAX_GUEST_SIZE_DP] keeps under. */
internal val Int.guestSize: Dp get() = coerceIn(0, MAX_GUEST_SIZE_DP).dp

/** 8,000 dp is 32,000 pixels at the densest screens (4x), and far taller than any one widget of a real screen. */
internal const val MAX_GUEST_SIZE_DP = 8_000

/** A repeated animation's length: Compose divides by it, so one of no length runs for one millisecond. */
internal val Int.guestDurationMillis: Int get() = coerceAtLeast(1)
