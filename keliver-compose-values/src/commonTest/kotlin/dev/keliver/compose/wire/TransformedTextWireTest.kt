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

package dev.keliver.compose.wire

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** The offsets of a transformed text as breaks: what goes in comes out, and whatever a guest sends, a reader gets offsets Compose can measure between. */
class TransformedTextWireTest {
  private fun breaks(vararg numbers: Int) = JsonArray(numbers.map { JsonPrimitive(it) })

  @Test fun offsetsGoRound() {
    for (offsets in listOf(intArrayOf(0), intArrayOf(0, 1, 2, 3), intArrayOf(0, 1, 2, 3, 5, 6, 7, 8, 10), intArrayOf(1, 2, 3), intArrayOf(0, 0, 0), intArrayOf(4, 4, 9))) {
      assertContentEquals(offsets, TransformedTextWire.offsets(TransformedTextWire.breaks(offsets), offsets.size - 1, offsets.last()))
    }
    assertNull(TransformedTextWire.breaks(intArrayOf(0, 1, 2)), "each its own offset: nothing is sent")
    assertEquals(breaks(4, 5, 8, 10), TransformedTextWire.breaks(intArrayOf(0, 1, 2, 3, 5, 6, 7, 8, 10)), "one break per separator")
  }

  @Test fun offsetsOutsideTheTextOrFallingAreMadeUsable() {
    assertContentEquals(intArrayOf(0, 3, 3, 3), TransformedTextWire.offsets(breaks(1, 99), last = 3, max = 3))
    assertContentEquals(intArrayOf(0, 0, 1, 2), TransformedTextWire.offsets(breaks(0, -5, 1, 0), last = 3, max = 3))
    assertContentEquals(intArrayOf(5, 6, 6, 6), TransformedTextWire.offsets(breaks(0, 5, 2, 1), last = 3, max = 9))
    assertContentEquals(intArrayOf(0, 1, 2), TransformedTextWire.offsets(breaks(7), last = 2, max = 9), "half a break says nothing")
    assertContentEquals(intArrayOf(9, 9), TransformedTextWire.offsets(breaks(0, Int.MAX_VALUE), last = 1, max = 9))
    assertContentEquals(intArrayOf(0, 0), TransformedTextWire.offsets(breaks(0, Int.MIN_VALUE), last = 1, max = 9))
  }

  @Test fun theWireNeverSaysItsText() {
    val wire = TransformedTextWire.of(TransformedTextWire.result(JsonPrimitive("4242"), intArrayOf(0), intArrayOf(0)), emptyList())
    assertFalse("4242" in wire.toString())
    val read = Json.decodeFromString(TransformedTextWire.Codec, Json.encodeToString(TransformedTextWire.Codec, wire))
    assertEquals(wire, read)
  }
}
