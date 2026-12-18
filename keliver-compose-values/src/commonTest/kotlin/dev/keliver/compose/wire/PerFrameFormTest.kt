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

import dev.keliver.compose.animation.core.AnimatedRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * MS4-51b: [PerFrameForm]'s wire, version 1, frozen at 0.5.0 (docs/COMPOSE_GENERATOR_DESIGN.md §37). The golden strings
 * below ARE the contract: a change to one is a change to the wire, which needs a new version and a new lock level.
 */
class PerFrameFormTest {
  private fun parse(s: String): JsonElement = Json.parseToJsonElement(s)

  /** A clamped inverted progress over an animated Float: the shape a guest writes and a host reads. */
  private val goldenClamp =
    """{"v":1,"in":{"anim":{"id":3},"t":"f","to":1},"out":[{"lines":[[1],[-1,1],[0]],"cuts":[0,1]}],"fb":[0]}"""

  /** An IntOffset following an animated Dp: x a rounded line, y a constant. */
  private val goldenOffset =
    """{"v":1,"in":{"anim":{"id":7},"t":"dp","to":0},"out":[{"lines":[[2.5,0.5]],"r":true},{"k":0}],"ctor":"IntOffset","fb":[0,0]}"""

  @Test fun theGuestWritesTheGoldenShapes() {
    val clamp = perFrameFormJson(
      PerFrameInput(AnimatedRef(3, null, label = "fade"), PerFrameForm.INPUT_FLOAT, 1f),
      listOf(PerFrameComponent.Lines(floatArrayOf(0f, 1f), floatArrayOf(0f, -1f, 0f), floatArrayOf(1f, 1f, 0f), booleanArrayOf(true, false, true), rounded = false)),
      null,
      floatArrayOf(0f),
    )
    assertEquals(goldenClamp, Json.encodeToString(PerFrameForm.Codec, clamp))
    val offset = perFrameFormJson(
      PerFrameInput(AnimatedRef(7, null), PerFrameForm.INPUT_DP, 0f),
      listOf(PerFrameComponent.Lines(FloatArray(0), floatArrayOf(2.5f), floatArrayOf(0.5f), BooleanArray(1), rounded = true), PerFrameComponent.Constant(0f)),
      PerFrameForm.CTOR_INT_OFFSET,
      floatArrayOf(0f, 0f),
    )
    assertEquals(goldenOffset, Json.encodeToString(PerFrameForm.Codec, offset))
    val constant = perFrameFormJson(null, listOf(PerFrameComponent.Constant(0.4f)), null, floatArrayOf(0.4f))
    assertEquals("""{"v":1,"out":[{"k":0.4}],"fb":[0.4]}""", Json.encodeToString(PerFrameForm.Codec, constant).replace("0.4000000059604645", "0.4"))
    val pass = perFrameFormJson(PerFrameInput(AnimatedRef(1, null), PerFrameForm.INPUT_FLOAT, 0.5f), listOf(PerFrameComponent.PassThrough), null, floatArrayOf(0.5f))
    assertEquals("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0.5},"out":[{"pass":true}],"fb":[0.5]}""", Json.encodeToString(PerFrameForm.Codec, pass))
  }

  @Test fun theHostReadsTheGoldenShapesAndEvaluatesThem() {
    val clamp = Json.decodeFromString(PerFrameForm.Codec, goldenClamp).compile()
    assertEquals(3, clamp.input!!.ref.id)
    // The label is not part of the form's wire (MS4-36 slice 2): a form an earlier guest wrote with one reads without it.
    assertEquals(null, clamp.input!!.ref.label)
    val labelled = Json.decodeFromString(PerFrameForm.Codec, goldenClamp.replace("\"id\":3", "\"id\":3,\"label\":\"fade\"")).compile()
    assertEquals(null, labelled.input!!.ref.label)
    assertEquals(1f, clamp.input!!.target)
    for ((x, y) in listOf(-0.5f to 1f, 0f to 1f, 0.25f to 0.75f, 1f to 0f, 2f to 0f)) assertEquals(y, clamp.eval(0, x), "at $x")
    val offset = Json.decodeFromString(PerFrameForm.Codec, goldenOffset).compile()
    assertEquals(PerFrameForm.CTOR_INT_OFFSET, offset.ctor)
    assertEquals(PerFrameForm.INPUT_DP, offset.input!!.type)
    // round(2.5 * 3 + 0.5) = 8; y is constant.
    assertEquals(8f, offset.eval(0, 3f))
    assertEquals(0f, offset.eval(1, 3f))
  }

  @Test fun aClampsBoundsAreReturnedExactly() {
    val f = Json.decodeFromString(PerFrameForm.Codec, goldenClamp).compile()
    // The middle piece is clamped between the constant pieces: no overshoot next to a corner.
    for (x in listOf(-1e-30f, 0f, Float.MIN_VALUE, 0.9999999f, 1f, 1.0000001f)) {
      val y = f.eval(0, x)
      assertTrue(y in 0f..1f, "at $x: $y")
    }
    assertEquals(0f.toRawBits(), f.eval(0, 5f).toRawBits())
  }

  private fun refused(json: String, expected: String) {
    val e = assertFailsWith<PerFrameFormException>(json) { PerFrameForm(parse(json)).compile() }
    assertTrue(expected in e.message!!, "${e.message} (expected '$expected')")
  }

  /** Version 2 (design §37.1): a remote object's per-frame field as the input. */
  private val goldenRemote =
    """{"v":2,"in":{"remote":{"obj":"r4","cls":9,"m":1}},"out":[{"lines":[[1],[-1,1],[0]],"cuts":[0,1]}],"fb":[0.5]}"""

  @Test fun aRemoteInputIsVersion2AndEveryOtherFormStaysVersion1() {
    val remote = perFrameFormJson(
      PerFrameRemoteInput("r4", 9, 1),
      listOf(PerFrameComponent.Lines(floatArrayOf(0f, 1f), floatArrayOf(0f, -1f, 0f), floatArrayOf(1f, 1f, 0f), booleanArrayOf(true, false, true), rounded = false)),
      null,
      floatArrayOf(0.5f),
    )
    assertEquals(goldenRemote, Json.encodeToString(PerFrameForm.Codec, remote))
    val c = Json.decodeFromString(PerFrameForm.Codec, goldenRemote).compile()
    assertEquals(PerFrameRemoteInput("r4", 9, 1), c.remote)
    assertEquals(null, c.input)
    assertEquals(0.75f, c.eval(0, 0.25f))
    // The goldens of version 1 are unchanged (theGuestWritesTheGoldenShapes), and decode with no remote input.
    assertEquals(null, Json.decodeFromString(PerFrameForm.Codec, goldenClamp).compile().remote)
    val offset = """{"v":2,"in":{"remote":{"obj":"r1","cls":9,"m":9}},"out":[{"k":0},{"lines":[[1,0]],"r":true}],"ctor":"IntOffset","fb":[0,0]}"""
    assertEquals(13, PerFrameForm(parse(offset)).compile().evalInt(1, 12.5f))
  }

  @Test fun theJsonIsClosed() {
    refused("""{"v":3,"out":[{"k":0}],"fb":[0]}""", "version 3")
    refused("""{"v":0,"out":[{"k":0}],"fb":[0]}""", "version 0")
    refused("""{"v":1,"in":{"remote":{"obj":"r4","cls":9,"m":1}},"out":[{"pass":true}],"fb":[0]}""", "needs version 2")
    refused("""{"v":2,"in":{"remote":{"obj":"r4","cls":9,"m":1,"args":[1]}},"out":[{"pass":true}],"fb":[0]}""", "unknown key 'args'")
    refused("""{"v":2,"in":{"remote":{"obj":"r4","cls":9,"m":1},"anim":{"id":1}},"out":[{"pass":true}],"fb":[0]}""", "unknown key 'anim'")
    refused("""{"v":2,"in":{"remote":{"obj":"r4","cls":"9","m":1}},"out":[{"pass":true}],"fb":[0]}""", "no integer 'cls'")
    refused("""{"v":2,"in":{"remote":{"obj":4,"cls":9,"m":1}},"out":[{"pass":true}],"fb":[0]}""", "no object id")
    refused("""{"v":2,"in":{"remote":"r4"},"out":[{"pass":true}],"fb":[0]}""", "'remote' is not an object")
    refused("""{"v":2,"in":{"remote":{"obj":"r4","cls":9,"m":1}},"out":[{"pass":true}],"ctor":"IntOffset","fb":[0,0]}""", "1 components")
    refused("""{"out":[{"k":0}],"fb":[0]}""", "no version")
    refused("""{"v":1,"out":[{"k":0}],"fb":[0],"extra":1}""", "unknown key 'extra'")
    refused("""{"v":1,"out":[{"ease":"in"}],"fb":[0]}""", "unknown kind")
    refused("""{"v":1,"out":[{"k":0,"r":true}],"fb":[0]}""", "unknown key 'r'")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[[1,0],[2,0]]}],"fb":[0]}""", "0 cuts for 2 pieces")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[[1],[1,0],[2]],"cuts":[1,0]}],"fb":[0]}""", "do not increase")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[[1e39,0]]}],"fb":[0]}""", "not finite")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[["1",0]]}],"fb":[0]}""", "not a number")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[[1,0,2]]}],"fb":[0]}""", "3 numbers")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"pass":true}]}""", "no 'fb'")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"px","to":0},"out":[{"pass":true}],"fb":[0]}""", "unknown input type")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0,"args":[1]},"out":[{"pass":true}],"fb":[0]}""", "unknown key 'args'")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"pass":true}],"ctor":"Offset","fb":[0]}""", "unknown constructor")
    refused("""{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"pass":true}],"ctor":"IntOffset","fb":[0,0]}""", "1 components")
    refused("""{"v":1,"out":[{"pass":true}],"fb":[0]}""", "must be constant")
    refused(
      """{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[[0],[1,0]],"cuts":[0],"r":true}],"fb":[0]}""",
      "rounds one line",
    )
    refused(
      """{"v":1,"in":{"anim":{"id":1},"t":"f","to":0},"out":[{"lines":[[0],[1,0],[1],[2,0],[3],[4,1]],"cuts":[0,1,2,3,4]}],"fb":[0]}""",
      "6 pieces",
    )
  }

  @Test fun theFallbackIsReadEvenFromAFormTheHostCannotEvaluate() {
    val newer = PerFrameForm(parse("""{"v":3,"out":[{"spline":[1,2]}],"fb":[0.25]}"""))
    assertEquals(0.25f, newer.fallback()!!.single())
    assertEquals(null, PerFrameForm(parse("""{"v":3}""")).fallback())
  }

  @Test fun equalFormsAreEqual() {
    assertEquals(PerFrameForm(parse(goldenClamp)), Json.decodeFromString(PerFrameForm.Codec, goldenClamp))
    assertEquals(PerFrameForm(parse(goldenClamp)).hashCode(), PerFrameForm(parse(goldenClamp)).hashCode())
  }
}
