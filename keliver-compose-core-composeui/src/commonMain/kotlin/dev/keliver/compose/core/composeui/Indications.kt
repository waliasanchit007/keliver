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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.unit.DpCodec
import dev.keliver.compose.wire.WireDepth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The host's half of a click's `indication` (design §46): "" is none (`indication = null`), `theme` is the theme's
 * (`LocalIndication.current`), else the guest's recorded `ripple(bounded, radius, color)`, made with Compose's own `ripple`. A theme
 * colour (`MaterialTheme.colorScheme.primary`) is resolved here, from the host's theme. A record this host cannot read draws the
 * theme's indication, reported once: a click that shows feedback is better than one that shows none.
 */
@Composable
internal fun String.toIndication(): Indication? {
  if (isEmpty()) return null
  if (this == "theme") return LocalIndication.current
  val record = remember(this) { ripple(this) } ?: return LocalIndication.current
  val color = record.color?.toCompose() ?: Color.Unspecified
  return remember(this, color) {
    androidx.compose.material3.ripple(bounded = record.bounded, radius = record.radius, color = color)
  }
}

private class Ripple(val bounded: Boolean, val radius: Dp, val color: dev.keliver.compose.ui.graphics.Color?)

/** The values call tag of `ripple` (values.lock.json). */
private const val RIPPLE_CALL = 305

/** A recorded `ripple` call, or null when [wire] is not one this host can read (reported once). Every part is decoded here. */
private fun ripple(wire: String): Ripple? = try {
  val call = WireDepth.parse(wire).jsonObject
  require(call["call"]?.jsonPrimitive?.int == RIPPLE_CALL) { "not a ripple call" }
  val args = call["args"]?.jsonObject ?: JsonObject(emptyMap())
  Ripple(
    bounded = args["bounded"]?.jsonPrimitive?.boolean ?: true,
    radius = args["radius"]?.let { DpCodec.fromJson(it).toCompose() } ?: Dp.Unspecified,
    color = args["color"]?.let { ColorCodec.fromJson(it) },
  )
} catch (e: IllegalArgumentException) {
  reportMismatchOnce("an indication this host cannot read (${e::class.simpleName}); the theme's indication instead")
  null
}
