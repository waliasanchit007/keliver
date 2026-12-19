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
package dev.keliver.compose.foundation.gestures

import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.perframe.perFrameFloat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** MS4-47 remainder (design §41.4): what an `AnchoredDraggableState` sends as per-frame forms and as fling thresholds. */
@OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
class AnchoredPerFrameFormTest {
  private fun state(): AnchoredDraggableState<String> = AnchoredDraggableState(
    "A",
    DraggableAnchors {
      "A" at 0f
      "B" at 160f
    },
  )

  @Test fun theOffsetIsAPerFrameInputOfTheHandWrittenClass() {
    val state = state()
    val form = perFrameFloat("test offset", { state.requireOffset() }, null).json.toString()
    assertTrue("\"remote\":{\"obj\":\"${state.remote.id}\",\"cls\":1005,\"m\":4}" in form, form)
    assertTrue("\"pass\":true" in form, "a pass-through of the offset: $form")
  }

  @Test fun progressBetweenTwoAnchorsIsAFormOfTheOffsetToo() {
    val state = state()
    val form = try {
      perFrameFloat("test progress", { state.progress("A", "B") }, true).json.toString()
    } catch (e: dev.keliver.compose.perframe.PerFrameLambdaException) {
      throw AssertionError("refused: ${e.message}")
    }
    assertTrue("\"cls\":1005,\"m\":4" in form, "an input of the offset: $form")
    assertTrue("0.00625" in form, "a line of slope 1/160: $form")
  }

  @Test fun theGuestsOwnCopyIsReadOutsideAProbe() {
    val state = state()
    assertEquals(0f, state.offset)
    assertEquals(0f, state.requireOffset())
  }

  @Test fun theFlingBehaviorAnswersTheThresholdAtTheDistancesBetweenNeighbouringAnchors() {
    val state = AnchoredDraggableState(
      "A",
      DraggableAnchors {
        "A" at 0f
        "B" at 100f
        "C" at 300f
      },
    )
    val fling = AnchoredDraggableDefaults.flingBehavior(state, positionalThreshold = { it * 0.25f }, animationSpec = tween(durationMillis = 123))
    val o: JsonObject = kotlinx.serialization.json.Json.parseToJsonElement(fling.json()).jsonObject
    val pt: JsonArray = o.getValue("pt").jsonArray
    val table = pt.associate { it.jsonArray[0].jsonPrimitive.float to it.jsonArray[1].jsonPrimitive.float }
    assertEquals(mapOf(0f to 0f, 100f to 25f, 200f to 50f), table, "0 and the two neighbouring distances")
    assertTrue("123" in o.getValue("spec").toString(), "the snap spec rides along: ${o["spec"]}")
  }
}
