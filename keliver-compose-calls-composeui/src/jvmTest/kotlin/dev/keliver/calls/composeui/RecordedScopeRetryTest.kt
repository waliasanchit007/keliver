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
@file:OptIn(InternalCallApi::class)

package dev.keliver.calls.composeui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.drawscope.inset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray

/** Review of #576: a command that failed because of the frame, not of its text, is drawn once the frame allows it. */
class RecordedScopeRetryTest {
  @Test fun anInsetTooLargeForOneSizeIsDrawnWhenTheSizeGrows() {
    val recorder = RecordingDrawScope(CommandStack(Size(100f, 100f)))
    recorder.inset(30f) { drawRect(color = Color.Red) }
    val commands = Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
    val reported = mutableListOf<String>()
    val sinkBefore = ScopeReplayMismatches.sink
    ScopeReplayMismatches.reset()
    ScopeReplayMismatches.sink = { reported += it }
    try {
      assertEquals(0, reds(commands, 40), "the inset does not fit in 40 px")
      assertEquals(0, reds(commands, 40))
      assertEquals(40 * 40, reds(commands, 100), "the same command objects, a size it fits in")
      assertEquals(1, reported.size, "reported once: $reported")
    } finally {
      ScopeReplayMismatches.sink = sinkBefore
      ScopeReplayMismatches.reset()
    }
  }

  /** How many pixels of a [side] x [side] canvas [commands] paint red. */
  private fun reds(commands: JsonArray, side: Int): Int {
    val image = ImageBitmap(side, side)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(side.toFloat(), side.toFloat())) {
      replayDrawScope(commands)
    }
    val map = image.toPixelMap()
    return (0 until side).sumOf { x -> (0 until side).count { y -> map[x, y] == HostColor.Red } }
  }
}
