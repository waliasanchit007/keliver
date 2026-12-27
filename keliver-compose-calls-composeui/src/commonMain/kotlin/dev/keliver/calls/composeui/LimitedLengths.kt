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
package dev.keliver.calls.composeui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches

/*
 * Compose throws while it lays out on a size it cannot hold, where nothing can catch it, so the host's decoders limit every length and
 * text size a guest sends to what no screen reaches. `Unspecified` (NaN) and `Infinity` mean something in Compose and stay.
 */

/** About forty screens. `Constraints` holds 262,142 pixels of one axis, which this is not over at any density up to 5. */
private const val MAX_LENGTH = 50_000f

/** Several screens tall, for one line. */
private const val MAX_SP = 5_000f

/** Times the size of the text around. */
private const val MAX_EM = 100f

@KeliverGeneratedApi
public fun limitedLength(length: Dp): Dp {
  val kept = kept(length.value, MAX_LENGTH)
  if (kept == length.value || length.value.isNaN()) return length
  WireMismatches.report("a length of more than ${MAX_LENGTH.toInt()} dp is limited to that")
  return Dp(kept)
}

/** A text size, line height or spacing. One that is not finite throws where text is measured: unspecified. */
@KeliverGeneratedApi
public fun limitedTextUnit(value: Float, isSp: Boolean): TextUnit {
  if (!value.isFinite()) return TextUnit.Unspecified
  val most = if (isSp) MAX_SP else MAX_EM
  val kept = kept(value, most)
  if (kept != value) WireMismatches.report("a text size of more than ${most.toInt()} ${if (isSp) "sp" else "em"} is limited to that")
  return if (isSp) kept.sp else kept.em
}

private fun kept(value: Float, most: Float): Float = if (value.isFinite()) value.coerceIn(-most, most) else value
