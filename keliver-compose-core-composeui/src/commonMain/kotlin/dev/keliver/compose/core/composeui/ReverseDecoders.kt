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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.IntOffset as GuestIntOffset
import dev.keliver.compose.ui.unit.IntSize as GuestIntSize

/*
 * MS4-09 (K11), the reverse decoders: a Compose value the host passes to a guest's event becomes the
 * guest's mirror, which the event's serializer then writes. The generator's `TypeMap.reverse` names them
 * (`a.toGuest()`); `ReverseDecodersTest` runs each through its wire and back. A group that generates a
 * K11 event with another value type adds its decoder next to its converters.
 */

internal fun Dp.toGuest(): GuestDp = GuestDp(value)

internal fun IntSize.toGuest(): GuestIntSize = GuestIntSize(width, height)

internal fun IntOffset.toGuest(): GuestIntOffset = GuestIntOffset(x, y)

/** An sRGB colour as its ARGB number; a colour in another space is converted by `toArgb`. */
internal fun Color.toGuest(): GuestColor = GuestColor(toArgb())
