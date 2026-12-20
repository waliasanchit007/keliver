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
package dev.keliver.compose.foundation

import dev.keliver.compose.core.compose.ExtraProgressSemanticsImpl
import dev.keliver.compose.ui.Modifier

/**
 * MS4-45: `Modifier.progressSemantics(value, valueRange, steps)`. Compose sets `progressBarRangeInfo` from a
 * `ProgressBarRangeInfo` (whose range is not a call record), so this is its own wire element and the host
 * calls Compose's `progressSemantics` itself.
 */
public fun Modifier.progressSemantics(
  value: Float,
  valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
  steps: Int = 0,
): Modifier = then(
  ExtraProgressSemanticsImpl(
    value = value,
    rangeStart = valueRange.start,
    rangeEnd = valueRange.endInclusive,
    steps = steps,
    indeterminate = false,
  ),
)

/** MS4-45: `Modifier.progressSemantics()`: an indeterminate progress indicator. */
public fun Modifier.progressSemantics(): Modifier = then(
  ExtraProgressSemanticsImpl(value = 0f, rangeStart = 0f, rangeEnd = 1f, steps = 0, indeterminate = true),
)
