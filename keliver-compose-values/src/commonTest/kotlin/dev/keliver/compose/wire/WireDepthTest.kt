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

import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.foundation.pager.PageSize
import dev.keliver.compose.foundation.pager.PageSizeCodec
import dev.keliver.compose.remote.RemoteObjectWire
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

  /** A recording is replayed on every draw: the commands after the first 10,000, or past 100,000 arrays and objects, are left out. */
  @Test fun theCommandsPastTheCapAreLeftOut() {
    var left = 0
    fun commands(text: String) = WireDepth.parseCommands(text) { left++ } as JsonArray
    val command = """{"c":820,"a":{"start":[0,0],"end":[1,1]}}"""

    val honest = "[" + List(WireDepth.MAX_COMMANDS) { command }.joinToString(",") + "]"
    assertEquals(Json.parseToJsonElement(honest), commands(honest))
    assertEquals(0, left)

    val many = "[" + List(100_000) { "{\"c\":$it}" }.joinToString(",") + "]"
    val kept = commands(many)
    assertEquals(WireDepth.MAX_COMMANDS, kept.size)
    assertEquals(Json.parseToJsonElement("""{"c":9999}"""), kept.last())
    assertEquals(1, left)

    // One command whose nested block holds more than a recording may: left out, and with it the smaller commands after it.
    val block = """{"c":1,"b":{"block":[""" + List(WireDepth.MAX_COMMAND_VALUES) { "{\"c\":2}" }.joinToString(",") + "]}}"
    assertEquals(Json.parseToJsonElement("""[{"c":0},{"c":0}]"""), commands("[{\"c\":0},{\"c\":0},$block,{\"c\":3}]"))
    assertEquals(2, left)

    // Values add up across commands: the command that would pass the cap is left out, and every one after it.
    val half = """{"c":1,"b":{"block":[""" + List(WireDepth.MAX_COMMAND_VALUES / 2 - 3) { "{\"c\":2}" }.joinToString(",") + "]}}"
    val leftAt = commands("[$half,$half,$half,{\"c\":4}]")
    assertEquals(2, leftAt.size)
    assertEquals(3, left)

    // A command left out for its depth takes nothing from the budget: the commands after it are kept.
    val deep = "{\"c\":5,\"b\":" + arrays(WireDepth.MAX + 1) + "}"
    assertEquals(Json.parseToJsonElement("""[{"c":6}]"""), commands("[$deep,{\"c\":6}]"))
    assertEquals(4, left)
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

  /**
   * A remote object and its commands are plain @Serializable classes, read by no codec: their JSON is checked when they are made,
   * so the decoding of a deeper one throws (the batch is refused, as the protocol host refuses any batch it cannot take).
   */
  @Test fun aRemoteObjectOrCommandTooDeepIsRefusedWhenDecoded() {
    fun obj(init: String, args: String) =
      """{"id":"a","type":1,"init":{"x":$init},"observed":[],"commands":[{"seq":1,"member":2,"args":{"spec":$args}}]}"""
    val within = arrays(WireDepth.MAX - 2)
    Json.decodeFromString(RemoteObjectWire.serializer(), obj(within, within))
    for (deep in listOf(arrays(WireDepth.MAX), arrays(300))) {
      assertFailsWith<IllegalArgumentException> { Json.decodeFromString(RemoteObjectWire.serializer(), obj(deep, "1")) }
      assertFailsWith<IllegalArgumentException> { Json.decodeFromString(RemoteObjectWire.serializer(), obj("1", deep)) }
    }
  }

  /** `repeat` inside `repeat`, which only a faulty guest sends: the decoding throws before it recurses, and a host falls back. */
  @Test fun anAnimationSpecTooDeepIsNotDecoded() {
    fun repeats(levels: Int): JsonElement = (1..levels).fold(Json.parseToJsonElement("""{"tween":[300,0,null]}""")) { inner, _ ->
      Json.parseToJsonElement("""{"repeat":[2,$inner,0,0,0]}""")
    }
    assertFailsWith<IllegalArgumentException> { AnimationSpecWire(repeats(150)).decode() }
    assertFailsWith<IllegalArgumentException> { AnimationSpecWire(repeats(WireDepth.MAX)).decode() }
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
