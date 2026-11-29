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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.IntOffset as GuestIntOffset
import dev.keliver.compose.ui.unit.IntSize as GuestIntSize

/**
 * MS4-09 (K11, review of #351, M3): the reverse decoder, end to end for each type it supports. The host
 * has the Compose value; [toGuest] makes the mirror; the mirror's serializer writes the argument the event
 * sends; the guest reads it back and gets the same value. (`IntSize` has one wire format, `[w,h]`.)
 */
class ReverseDecodersTest {
  private val json = Json

  @Test fun intSizeRoundTripsAsOneTwoElementList() {
    val guest = IntSize(320, 480).toGuest()
    val wire = json.encodeToString(GuestIntSize.serializer(), guest)
    assertEquals("[320,480]", wire)
    assertEquals(GuestIntSize(320, 480), json.decodeFromString(GuestIntSize.serializer(), wire))
  }

  @Test fun intOffsetRoundTripsAsOneTwoElementList() {
    val guest = IntOffset(-12, 40).toGuest()
    val wire = json.encodeToString(GuestIntOffset.serializer(), guest)
    assertEquals("[-12,40]", wire)
    assertEquals(GuestIntOffset(-12, 40), json.decodeFromString(GuestIntOffset.serializer(), wire))
  }

  @Test fun dpRoundTrips() {
    val guest = Dp(16.5f).toGuest()
    val wire = json.encodeToString(GuestDp.serializer(), guest)
    assertEquals(GuestDp(16.5f), json.decodeFromString(GuestDp.serializer(), wire))
  }

  @Test fun colorRoundTripsWithItsAlpha() {
    val guest = Color(0x80FF8000).toGuest()
    val wire = json.encodeToString(GuestColor.serializer(), guest)
    assertEquals(GuestColor(0x80FF8000.toInt()), json.decodeFromString(GuestColor.serializer(), wire))
  }
}
