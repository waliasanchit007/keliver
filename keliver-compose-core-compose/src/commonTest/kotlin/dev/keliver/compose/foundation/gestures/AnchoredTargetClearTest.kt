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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.foundation.gestures

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/**
 * Review finding 3 of MS4-47 slice 3: the explicit target of `updateAnchors(anchors, target)` rides the wire until the host has applied
 * THOSE anchors. A host report that was sent before the host composed them (every frame during a drag or an animation) carries an offset
 * too, and must not clear the target: the follow-up wire would then say -1 and a host that composes once would settle at the default.
 */
class AnchoredTargetClearTest {
  private fun report(appliedAnchors: Int?): IntArray {
    val offset = 40f.toRawBits()
    val velocity = 0f.toRawBits()
    val words = intArrayOf(AnchoredDraggableState.KIND_SNAPSHOT, 0, 0, 0, (offset ushr 16) and 0xFFFF, offset and 0xFFFF, (velocity ushr 16) and 0xFFFF, velocity and 0xFFFF, 1)
    return if (appliedAnchors == null) words else words + appliedAnchors
  }

  private fun AnchoredDraggableState<String>.wireTarget(): Int = remote.wire.init.getValue("target").jsonPrimitive.int

  private fun AnchoredDraggableState<String>.wireGen(): Int = remote.wire.init.getValue("gen").jsonPrimitive.int

  @Test fun aReportThatPredatesTheNewAnchorsDoesNotClearTheTarget() {
    val state = AnchoredDraggableState("A")
    state.updateAnchors(
      DraggableAnchors {
        "A" at 0f
        "B" at 100f
      },
    )
    assertEquals(1, state.wireGen())
    state.onHostReport(report(appliedAnchors = 1))

    // Anchors again, settling at B; the wire carries the target and the new number.
    state.updateAnchors(
      DraggableAnchors {
        "A" at 0f
        "B" at 200f
      },
      "B",
    )
    assertEquals(2, state.wireGen())
    assertEquals(1, state.wireTarget(), "the explicit target (B is value id 1) is on the wire")

    // The host reports once more with the OLD anchors' number (it is animating: a report each frame): the target must stay.
    state.onHostReport(report(appliedAnchors = 1))
    assertEquals(1, state.wireTarget(), "a report that predates the new anchors left the target on the wire")
    // A host that composes now still sees the target.
    assertEquals(2, state.wireGen())

    // The report that says the host has the new anchors clears it.
    state.onHostReport(report(appliedAnchors = 2))
    assertEquals(-1, state.wireTarget(), "applied: cleared")
  }

  @Test fun aReportWithoutTheAppliedNumberNeverClearsAnExplicitTarget() {
    val state = AnchoredDraggableState("A")
    state.updateAnchors(
      DraggableAnchors {
        "A" at 0f
        "B" at 100f
      },
      "B",
    )
    state.onHostReport(report(appliedAnchors = null))
    assertEquals(1, state.wireTarget())
  }
}
