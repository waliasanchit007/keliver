/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.compose.ui.unit

import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches

/** The densities the renderers' limits on lengths and sizes are made for, and the font scales text is measured with. */
private val DENSITIES = 0.5f..5f
private val FONT_SCALES = 0.1f..5f

/**
 * What a part of the screen gets for the density a guest asks for (docs/COMPOSE_GENERATOR_DESIGN.md §61): the nearest one a layout can hold,
 * or null when a number is not finite and positive, and then the part keeps the density around it. Both are reported, once. The density
 * around ([aroundDensity], [aroundFontScale]) is always allowed, whatever the display's is.
 *
 * The guest calls it before it provides and sends a density, the host with what arrives: one function, so what the code reads is what the
 * screen is drawn with. Its limits are part of the contract with released hosts: a guest with wider ones would read a number that an older
 * host limits.
 */
@KeliverGeneratedApi
public fun limitedDensity(density: Float, fontScale: Float, aroundDensity: Float, aroundFontScale: Float): Density? {
  if (!density.isFinite() || !fontScale.isFinite() || density <= 0f || fontScale <= 0f) {
    WireMismatches.report("a density that is not two positive numbers; this part keeps the density around it")
    return null
  }
  val limited = Density(density.within(DENSITIES, aroundDensity), fontScale.within(FONT_SCALES, aroundFontScale))
  if (limited.density != density || limited.fontScale != fontScale) {
    WireMismatches.report(
      "a density outside ${DENSITIES.start} to ${DENSITIES.endInclusive}, or a font scale outside ${FONT_SCALES.start} to " +
        "${FONT_SCALES.endInclusive}, is limited to that",
    )
  }
  return limited
}

private fun Float.within(range: ClosedFloatingPointRange<Float>, around: Float): Float =
  coerceIn(minOf(range.start, around), maxOf(range.endInclusive, around))
