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
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The host's half of docs/MOVING_DRAWINGS.md: what a form means, what is refused, and what a frame makes anew. */
class RecordedDrawFormTest {
  private val still = Json.parseToJsonElement("""[{"c":1,"a":{"x":5,"y":[1,2]}},{"c":2,"a":{"color":4278190080,"t":"hi"}}]""") as JsonArray

  private fun form(parts: String, inputs: String = NUMBER) = """{"v":1,"in":[$inputs],"parts":[$parts]}"""

  private fun compile(form: String) = RecordedDrawForm.compile(Json.parseToJsonElement(form), still)

  private fun at(parts: String, x: Float, inputs: String = NUMBER) = compile(form(parts, inputs)).at(floatArrayOf(x, 0f, 0f, 0f))?.toString()

  private fun moved(x: String) = still.toString().replaceFirst("\"x\":5", "\"x\":$x")

  @Test fun theFormIsTheLastCommandAndNoOther() {
    val f = Json.parseToJsonElement(form(LINE))
    assertEquals(f, RecordedDrawForm.formOf(JsonArray(still + RecordedDrawForm.command(f))))
    assertEquals(null, RecordedDrawForm.formOf(JsonArray(listOf(RecordedDrawForm.command(f)) + still)))
    assertEquals(null, RecordedDrawForm.formOf(still))
  }

  @Test fun eachPieceIsWhatTheGrammarSays() {
    fun x(curve: String, x: Float) = at("""{"out":[{"at":[0,"a","x"],"n":{"i":0,"f":$curve}}]}""", x)
    assertEquals(moved("9"), x("""{"p":[[9]]}""", 3f))
    assertEquals(moved("7"), x("""{"p":[[1,2]]}""", 3f))
    assertEquals(moved("2"), x("""{"x":[3],"p":[[1],[2]]}""", 3f), "a cut belongs to the piece after it")
    assertEquals(moved("1"), x("""{"x":[3],"p":[[1],[2]]}""", 2.5f))
    assertEquals(moved("4"), x("""{"p":[{"q":[0,0,1,0,0,3]}]}""", 2f))
    assertEquals(moved("15"), x("""{"p":[{"q":[0,0,1,0,0,3]}]}""", 4f), "beyond its span, the tangent: 9 + 6")
    assertEquals(moved("3"), x("""{"p":[{"s":[1,5,2,1,3]}]}""", 3f))
  }

  @Test fun theFirstPartWhoseConditionsHoldIsDrawnAndNoneIsTheStillDrawing() {
    val parts = """{"when":[[0,null,1]],"do":[]},{"when":[[0,1,2]],"do":[{"c":9}]}"""
    assertEquals("[]", at(parts, 0f))
    assertEquals("""[{"c":9}]""", at(parts, 1f))
    assertEquals(null, at(parts, 2f))
  }

  @Test fun aNumberThatIsNotFiniteIsTheStillDrawing() {
    val steep = """{"out":[{"at":[0,"a","x"],"n":{"i":0,"f":{"p":[[0,1e30]]}}}]}"""
    assertEquals(null, at(steep, 1e20f))
    assertEquals(null, at(LINE, Float.NaN))
    assertNotNull(at(steep, 1f))
  }

  @Test fun aFrameChangesOnlyTheNumbersThatMove() {
    val compiled = compile(form(LINE))
    val first = assertNotNull(compiled.at(floatArrayOf(1f, 0f, 0f, 0f)))
    val before = first.toString()
    val unmoved = first[1]
    val number = (first[0] as kotlinx.serialization.json.JsonObject).getValue("a")
    val second = compiled.at(floatArrayOf(2f, 0f, 0f, 0f))
    assertSame(first, second, "the same array on every frame")
    assertSame(still[1], unmoved)
    assertSame(unmoved, first[1])
    assertSame(number, (first[0] as kotlinx.serialization.json.JsonObject).getValue("a"))
    assertNotSame(before, first.toString())
    assertEquals(moved("2"), first.toString())
    assertEquals("5", (still[0] as kotlinx.serialization.json.JsonObject).getValue("a").let { (it as kotlinx.serialization.json.JsonObject).getValue("x").toString() }, "the still drawing is untouched")
  }

  /** The replay leaves out for good a command object it could not decode: with other numbers it must be another object, nested or not. */
  @Test fun aCommandWhoseNumbersMoveIsAnotherObjectOnEachFrame() {
    val nested = Json.parseToJsonElement("""[{"c":1,"a":{"block":[{"c":7,"a":{"x":5}},{"c":8}]}},{"c":2}]""") as JsonArray
    val parts = """{"out":[{"at":[0,"a","block",0,"a","x"],"n":{"i":0,"f":{"p":[[0,1]]}}}]}"""
    val compiled = RecordedDrawForm.compile(Json.parseToJsonElement(form(parts)), nested)
    fun commands(x: Float): List<Any> {
      val all = assertNotNull(compiled.at(floatArrayOf(x, 0f, 0f, 0f)))
      val inner = ((all[0] as JsonObject).getValue("a") as JsonObject).getValue("block") as JsonArray
      return listOf(all[0], inner[0], inner[1], all[1])
    }
    val first = commands(1f)
    val second = commands(2f)
    assertEquals(listOf(false, false, true, true), first.indices.map { first[it] === second[it] }, "the moved command and the one around it are new")
    assertEquals("""{"c":7,"a":{"x":2}}""", second[1].toString())
    val same = commands(2f)
    assertTrue(second.indices.all { second[it] === same[it] }, "and nothing is when nothing moved")
  }

  @Test fun atItsTargetTheStillDrawingIsDrawn() {
    assertEquals(null, at(LINE, 8f))
    assertNotNull(at(LINE, 7.999f))
  }

  @Test fun aFormThisHostDoesNotKnowIsRefusedAndNeverGuessed() {
    val wrong = mapOf(
      "another version" to """{"v":2,"in":[$NUMBER]}""",
      "no version" to """{"in":[$NUMBER]}""",
      "no input" to """{"v":1,"in":[]}""",
      "a key more" to """{"v":1,"in":[$NUMBER],"z":1}""",
      "an input of another kind" to """{"v":1,"in":[{"anim":{"id":1},"t":"q","to":1}]}""",
      "a part's key" to form("""{"if":[]}"""),
      "a path to a text" to form("""{"out":[{"at":[1,"a","t"],"n":1}]}"""),
      "a path to an object" to form("""{"out":[{"at":[0,"a"],"n":1}]}"""),
      "a path to nowhere" to form("""{"out":[{"at":[7,"a","x"],"n":1}]}"""),
      "an empty path" to form("""{"out":[{"at":[],"n":1}]}"""),
      "a move of another kind" to form("""{"out":[{"at":[0,"a","x"],"z":1}]}"""),
      "three channels" to form("""{"out":[{"at":[1,"a","color"],"argb":[1,2,3]}]}"""),
      "cuts that do not increase" to form("""{"out":[{"at":[0,"a","x"],"n":{"i":0,"f":{"x":[1,1],"p":[[1],[2],[3]]}}}]}"""),
      "a cut too few" to form("""{"out":[{"at":[0,"a","x"],"n":{"i":0,"f":{"p":[[1],[2]]}}}]}"""),
      "a piece of another kind" to form("""{"out":[{"at":[0,"a","x"],"n":{"i":0,"f":{"p":[{"e":[1]}]}}}]}"""),
      "an input that is not there" to form("""{"out":[{"at":[0,"a","x"],"n":{"i":1,"f":{"p":[[1]]}}}]}"""),
      "a channel of a number" to form("""{"when":[[[0,1],0,1]]}"""),
      "a number as text" to form("""{"out":[{"at":[0,"a","x"],"n":"1"}]}"""),
    )
    for ((what, form) in wrong) assertFailsWith<PerFrameFormException>("$what: $form") { compile(form) }
    assertEquals(PerFrameRefusal.UNKNOWN_VERSION, assertFailsWith<PerFrameFormException> { compile(wrong.getValue("another version")) }.reason)
  }

  @Test fun aFormWithNoPartsOnlyNamesItsAnimations() {
    val compiled = compile("""{"v":1,"in":[$NUMBER]}""")
    assertTrue(!compiled.moves && compiled.inputs.size == 1)
  }

  private companion object {
    const val NUMBER = """{"anim":{"id":1},"t":"f","to":8}"""
    const val LINE = """{"out":[{"at":[0,"a","x"],"n":{"i":0,"f":{"p":[[0,1]]}}}]}"""
  }
}
