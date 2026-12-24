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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.foundation

import androidx.compose.runtime.CompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.at
import dev.keliver.compose.wire.isPlaced

/**
 * The guest's `androidx.compose.foundation.Indication` (docs/COMPOSE_GENERATOR_DESIGN.md §46), closed: only Keliver makes one, so a
 * custom indication (which runs per frame on the host) is refused where it is written instead of silently drawing nothing. The values
 * are `null` (no ripple), `ripple(bounded, radius, color)` (`dev.keliver.compose.material3.ripple`) and `LocalIndication.current`
 * (the theme's, as the plain click overload has it).
 */
public sealed interface Indication

/** `LocalIndication.current`: the host's theme indication. */
private object ThemeIndication : Indication

/** A recorded `ripple(…)` call, as the JSON the host replays. */
private class CallIndication(val json: String) : Indication {
  override fun equals(other: Any?): Boolean = other is CallIndication && other.json == json
  override fun hashCode(): Int = json.hashCode()
}

/** A recorded `ripple(color = LocalContentColor.current)`: the widget that carries it says where that colour was read (design §51, "Places"). */
internal class PlacedIndication(private val color: Color, private val record: (Color) -> String) : Indication {
  val json: String = record(color)

  fun inPlace(use: Place): Indication = CallIndication(record(color.at(use)))

  override fun equals(other: Any?): Boolean = other is PlacedIndication && other.color == color && other.json == json
  override fun hashCode(): Int = json.hashCode()
}

/** The word on the wire for `LocalIndication.current`. */
private const val THEME_WIRE = "theme"

/**
 * Compose's `LocalIndication`, read-only here (it is a [CompositionLocal], not a `ProvidableCompositionLocal`): the host's theme owns
 * the indication, so a guest cannot provide another one.
 */
public val LocalIndication: CompositionLocal<Indication> = staticCompositionLocalOf<Indication> { ThemeIndication }

/** The host's recorded ripple, made by Keliver's `ripple()`: [record] gives the call with the ripple's [color]. */
@KeliverGeneratedApi
public fun indicationFromCall(color: Color, record: (Color) -> String): Indication =
  if (color.isPlaced) PlacedIndication(color, record) else CallIndication(record(color))

/** What the generated stubs send: "" for no ripple, `theme`, or the recorded call. */
@KeliverGeneratedApi
public fun indicationWire(indication: Indication?): String = when (indication) {
  null -> ""
  ThemeIndication -> THEME_WIRE
  is CallIndication -> indication.json
  is PlacedIndication -> indication.json
}
