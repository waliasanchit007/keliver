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

import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.AlignmentCodec
import dev.keliver.compose.ui.BiasAlignment
import dev.keliver.compose.ui.HorizontalAlignmentCodec
import dev.keliver.compose.ui.VerticalAlignmentCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/** A number a guest's own types never send (`NaN`, `"Infinity"`, `1e999`, `1e39` as a Float) is refused, and a codec gives its default. */
class WireNumbersTest {
  private val notFinite = listOf("\"NaN\"", "\"Infinity\"", "\"-Infinity\"", "1e999", "-1e999", "1e39")

  private fun quietly(block: () -> Unit) {
    val before = WireMismatches.sink
    WireMismatches.reset()
    WireMismatches.sink = {}
    try {
      block()
    } finally {
      WireMismatches.sink = before
      WireMismatches.reset()
    }
  }

  @Test fun theReadersRefuseWhatIsNotFinite() {
    for (text in notFinite) {
      val json = Json.parseToJsonElement(text)
      assertNull(WireNumbers.finiteFloatOrNull(json), text)
      assertFailsWith<IllegalArgumentException>(text) { WireNumbers.finiteFloat(json, "a test's number") }
      if (text != "1e39") assertNull(WireNumbers.finiteDoubleOrNull(json), text)
    }
    assertNull(WireNumbers.finiteFloatOrNull(JsonPrimitive(Float.NaN)))
    assertNull(WireNumbers.finiteFloatOrNull(JsonNull))
    assertNull(WireNumbers.finiteFloatOrNull(null))
    assertNull(WireNumbers.finiteFloatOrNull(Json.parseToJsonElement("[1]")))
    assertEquals(1.5f, WireNumbers.finiteFloatOrNull(JsonPrimitive(1.5f)))
    assertEquals(-2.5f, WireNumbers.finiteFloat(Json.parseToJsonElement("-2.5"), "a test's number"))
    assertEquals(1e300, WireNumbers.finiteDoubleOrNull(Json.parseToJsonElement("1e300")))

    assertEquals(5, WireNumbers.intOrNull(JsonPrimitive(5), 0..10))
    assertNull(WireNumbers.intOrNull(JsonPrimitive(11), 0..10))
    assertNull(WireNumbers.intOrNull(JsonPrimitive(1.5), 0..10))
    assertNull(WireNumbers.intOrNull(Json.parseToJsonElement("3000000000"), Int.MIN_VALUE..Int.MAX_VALUE))
    assertFailsWith<IllegalArgumentException> { WireNumbers.int(JsonPrimitive(-1), 0..10, "a test's index") }

    assertEquals(2f, WireNumbers.finiteOr(Float.NaN, 2f))
    assertEquals(2f, WireNumbers.finiteOr(Float.NEGATIVE_INFINITY, 2f))
    assertEquals(0.5f, WireNumbers.finiteOr(0.5f, 2f))
  }

  @Test fun anAlignmentThatIsNotFiniteIsItsDefault() = quietly {
    for (text in notFinite) {
      assertEquals(Alignment.TopStart, Json.decodeFromString(AlignmentCodec, "[$text,0]"), text)
      assertEquals(Alignment.TopStart, Json.decodeFromString(AlignmentCodec, "[0,$text]"), text)
      assertEquals(Alignment.Start, Json.decodeFromString(HorizontalAlignmentCodec, text), text)
      assertEquals(Alignment.Top, Json.decodeFromString(VerticalAlignmentCodec, text), text)
    }
    assertEquals(BiasAlignment(0.5f, -0.25f), Json.decodeFromString(AlignmentCodec, "[0.5,-0.25]"))
  }

  @Test fun aRangeThatIsNotFiniteIsTheDefault() = quietly {
    for (text in notFinite) {
      assertEquals(FloatRangeWire(0f, 1f), Json.decodeFromString(FloatRangeWire.Codec, "[$text,1]"), text)
      assertEquals(FloatRangeWire(0f, 1f), Json.decodeFromString(FloatRangeWire.Codec, "[0,$text]"), text)
    }
    assertEquals(FloatRangeWire(2f, 8f), Json.decodeFromString(FloatRangeWire.Codec, "[2,8]"))
    assertEquals(0f..1f, FloatRangeWire(Float.NaN, 1f).toRange())
    assertEquals(0f..1f, FloatRangeWire(0f, Float.POSITIVE_INFINITY).toRange())
    assertEquals(2f..2f, FloatRangeWire(2f, 1f).toRange())
  }
}
