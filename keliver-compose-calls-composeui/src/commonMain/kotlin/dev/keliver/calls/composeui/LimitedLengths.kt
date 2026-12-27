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
 * Compose throws while it lays out on a size it cannot hold, where nothing can catch it, so the host's decoders limit the lengths and
 * text sizes a guest sends to what no screen reaches. `Unspecified` (NaN) means something in Compose and stays. The size modifiers have
 * a limit of their own, with `Infinity` (core's `toComposeSize`). The lengths of a per-frame form (`PerFrame.kt`) only place and draw, where
 * Compose takes any number: they are not limited. A text size in `em` multiplies the one around it, so spans within spans can still
 * reach a size no layout holds, each of them being within the limit.
 */

/**
 * About twenty screens. `Constraints` holds 262,142 pixels of one axis, which this on both sides (a padding) is not over at any density
 * up to 5.
 */
private const val MAX_LENGTH = 25_000f

/** A screen tall, for one line. */
private const val MAX_SP = 1_000f

/** Times the size of the text around. */
private const val MAX_EM = 10f

@KeliverGeneratedApi
public fun limitedLength(length: Dp): Dp {
  if (length.value.isNaN()) return length
  val kept = length.value.coerceIn(-MAX_LENGTH, MAX_LENGTH)
  if (kept == length.value) return length
  WireMismatches.report("a length of more than ${MAX_LENGTH.toInt()} dp is limited to that")
  return Dp(kept)
}

/** A recorded text's baseline shift, in heights of its font, as core's `asBaselineShift` limits a text's own. NaN is `BaselineShift.Unspecified`. */
internal fun limitedBaselineShift(multiplier: Float): Float {
  if (multiplier.isNaN() || multiplier in -10f..10f) return multiplier
  WireMismatches.report("a baseline shift of more than 10 times the text's size is limited to that")
  return multiplier.coerceIn(-10f, 10f)
}

/** A text size, line height or spacing. One that is not finite throws where text is measured: unspecified. */
@KeliverGeneratedApi
public fun limitedTextUnit(value: Float, isSp: Boolean): TextUnit {
  if (!value.isFinite()) return TextUnit.Unspecified
  val most = if (isSp) MAX_SP else MAX_EM
  val kept = value.coerceIn(-most, most)
  if (kept != value) WireMismatches.report("a text size of more than ${most.toInt()} ${if (isSp) "sp" else "em"} is limited to that")
  return if (isSp) kept.sp else kept.em
}
