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
@file:OptIn(dev.keliver.calls.runtime.InternalCallApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.material3

import dev.keliver.calls.compose.material3.ripple as recordRipple
import dev.keliver.compose.foundation.Indication
import dev.keliver.compose.foundation.indicationFromCall
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp

/**
 * Compose's `ripple(bounded, radius, color)` (design §46), for `Modifier.clickable(interactionSource = null, indication = ripple(…))`
 * and its kin: a recorded call (the values lock's `ripple`), which the host makes with Compose's own `ripple`, its theme colour
 * resolved from the host's theme. The `ColorProducer` overload is not available: it is a function the host would call every frame.
 */
public fun ripple(
  bounded: Boolean = true,
  radius: Dp = Dp.Unspecified,
  color: Color = Color.Unspecified,
): Indication = indicationFromCall(color) { drawn ->
  recordRipple(
    bounded = if (bounded) null else false,
    radius = if (radius == Dp.Unspecified) null else radius,
    color = if (drawn == Color.Unspecified) null else drawn,
  ).call.toJson().toString()
}
