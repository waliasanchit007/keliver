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

import dev.keliver.compose.foundation.pager.PageSize
import dev.keliver.compose.foundation.pager.PageSizeCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** A value nested deeper than a stack can follow is not read: the host reports it once and uses a default. */
class WireDepthTest {
  private fun arrays(levels: Int) = "[".repeat(levels) + "]".repeat(levels)

  private fun nested(levels: Int): JsonElement = (1..levels).fold(JsonPrimitive(1) as JsonElement) { inner, _ -> JsonArray(listOf(inner)) }

  @Test fun aValueIsReadUpToTheLimit() {
    assertTrue(WireDepth.isWithin(JsonPrimitive(1)))
    assertTrue(WireDepth.isWithin(nested(WireDepth.MAX)))
    assertFalse(WireDepth.isWithin(nested(WireDepth.MAX + 1)))
    assertFalse(WireDepth.isWithin(nested(100_000)))
  }

  @Test fun aTextIsReadUpToTheLimit() {
    assertTrue(WireDepth.isWithin(WireDepth.parse(arrays(WireDepth.MAX))))
    for (levels in listOf(WireDepth.MAX + 1, 100_000)) assertFailsWith<IllegalArgumentException> { WireDepth.parse(arrays(levels)) }
    assertFailsWith<IllegalArgumentException> { WireDepth.parse("[".repeat(100_000)) }
    // A bracket in a string is not a level.
    val text = "\"" + "[{\\\"".repeat(1_000) + "\""
    assertEquals(Json.parseToJsonElement(text), WireDepth.parse(text))
  }

  @Test fun theCommandsThatAreTooDeepAreLeftOut() {
    var left = 0
    fun commands(text: String) = WireDepth.parseCommands(text) { left++ }.toString()
    for (text in listOf("[]", " [ ] ", """[1,"a]",{"b":[2,3]}]""", "[${arrays(WireDepth.MAX)}]")) {
      assertEquals(Json.parseToJsonElement(text).toString(), commands(text))
    }
    assertEquals(0, left)

    val deep = arrays(100_000)
    assertEquals("""[1,{"b":[2]},"]"]""", commands("""[$deep, 1, {"b":[2]}, {"a":$deep}, "]", $deep]"""))
    assertEquals("[]", commands("[$deep]"))
    assertEquals(2, left, "said once for each text")
  }

  @Test fun aTextThatIsNotJsonIsRefused() {
    for (text in listOf("", "[1", "[1]]", "[".repeat(100_000), "[1," + "[".repeat(100_000), "]".repeat(300) + arrays(100_000))) {
      assertFailsWith<IllegalArgumentException>(text.take(20)) { WireDepth.parseCommands(text) {} }
    }
  }

  /** Json reads the whole text before a codec sees its value, and refuses a deeper one than its own bound (docs/KNOWN_BUGS.md, U92). */
  @Test fun aTextDeeperThanJsonsOwnBoundIsRefusedByJson() {
    for (levels in listOf(401, 100_000)) {
      assertFailsWith<SerializationException> { Json.decodeFromString(PageSizeCodec, arrays(levels)) }
    }
  }

  /** From text, as a value arrives: deeper than a value may be, and within what Json reads. */
  @Test fun aCodecGivesItsDefaultAndReportsItOnce() {
    val reported = mutableListOf<String>()
    val before = WireMismatches.sink
    WireMismatches.reset()
    WireMismatches.sink = { reported += it }
    try {
      for (levels in listOf(WireDepth.MAX + 1, 300)) {
        assertEquals(PageSize.Fill, Json.decodeFromString(PageSizeCodec, arrays(levels)))
      }
    } finally {
      WireMismatches.sink = before
      WireMismatches.reset()
    }
    assertEquals(1, reported.size, "$reported")
    assertTrue("nested deeper than ${WireDepth.MAX} levels" in reported.single(), "$reported")
  }
}
