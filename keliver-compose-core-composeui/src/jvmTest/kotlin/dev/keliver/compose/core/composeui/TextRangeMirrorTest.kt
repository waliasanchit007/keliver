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

import androidx.compose.ui.text.TextRange as ComposeTextRange
import androidx.compose.ui.text.coerceIn as composeCoerceIn
import androidx.compose.ui.text.substring as composeSubstring
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.coerceIn
import dev.keliver.compose.ui.text.substring
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Design §45.2: the guest's `TextRange` against Compose's own, over a table of ranges: every public member the guest has
 * answers as Compose's does (the guest holds two `Int`s, Compose one packed `Long`).
 */
class TextRangeMirrorTest {
  private val offsets = listOf(0, 1, 2, 3, 5, 8, 13)
  private val ranges = offsets.flatMap { s -> offsets.map { e -> s to e } }

  @Test fun everyMemberAnswersAsComposeDoes() {
    for ((s, e) in ranges) {
      val guest = TextRange(s, e)
      val real = ComposeTextRange(s, e)
      val at = "TextRange($s, $e)"
      assertEquals(real.start, guest.start, at)
      assertEquals(real.end, guest.end, at)
      assertEquals(real.min, guest.min, at)
      assertEquals(real.max, guest.max, at)
      assertEquals(real.length, guest.length, at)
      assertEquals(real.collapsed, guest.collapsed, at)
      assertEquals(real.reversed, guest.reversed, at)
      assertEquals(real.toString(), guest.toString(), at)
      for (o in 0..14) assertEquals(o in real, o in guest, "$o in $at")
      for ((s2, e2) in ranges) {
        val guest2 = TextRange(s2, e2)
        val real2 = ComposeTextRange(s2, e2)
        assertEquals(real2 in real, guest2 in guest, "$s2,$e2 in $at")
        assertEquals(real.intersects(real2), guest.intersects(guest2), "$at intersects $s2,$e2")
        assertEquals(real == real2, guest == guest2, "$at == $s2,$e2")
      }
      assertEquals(composeCoerceIn(real, 2, 6).let { it.start to it.end }, guest.coerceIn(2, 6).let { it.start to it.end }, "$at coerceIn")
      assertEquals("abcdefghijklmnopqrstuvwxyz".composeSubstring(ComposeTextRange(s, e)), "abcdefghijklmnopqrstuvwxyz".substring(guest), "$at substring")
    }
  }

  @Test fun theFactoriesZeroAndEqualityMatch() {
    assertEquals(ComposeTextRange.Zero.start, TextRange.Zero.start)
    assertEquals(TextRange(0, 0), TextRange.Zero)
    assertEquals(TextRange(4, 4), TextRange(4))
    assertEquals(TextRange(4, 4).hashCode(), TextRange(4).hashCode())
    val real = assertFailsWith<IllegalArgumentException> { ComposeTextRange(-1, 2) }
    val guest = assertFailsWith<IllegalArgumentException> { TextRange(-1, 2) }
    assertEquals(real.message, guest.message, "a negative offset is refused with Compose's message")
  }
}
