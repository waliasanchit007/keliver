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
@file:OptIn(InternalCallApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.composeui.replayDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireDepth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A record nested deeper than a stack can follow is left out and reported once; the rest of its block is drawn. */
class DeepRecordsTest {
  private val reported = mutableListOf<String>()
  private val before = GeneratedMismatches.sink

  @BeforeTest fun listen() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = before
    GeneratedMismatches.reset()
  }

  private fun rect(color: Color): String =
    RecordingDrawScope(CommandStack(Size(4f, 4f))).also { it.drawRect(color = color) }.recorded.toString().removeSurrounding("[", "]")

  /** [command] in [blocks] `translate {}` blocks, one in the other: 3 levels each. */
  private fun nested(command: String, blocks: Int): String =
    """{"c":838,"b":{"block":[""".repeat(blocks) + command + "]}}".repeat(blocks)

  /** The colour the block leaves on a canvas, drawn on a thread with [stackBytes] of stack. */
  private fun drawn(block: String, stackBytes: Long = 0): HostColor {
    val image = ImageBitmap(4, 4)
    var thrown: Throwable? = null
    val replay = Runnable {
      try {
        val commands = parseBlock(block)!!
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(4f, 4f)) { replayDrawScope(commands) }
      } catch (e: Throwable) {
        thrown = e
      }
    }
    Thread(null, replay, "replay", stackBytes).apply { start() }.join()
    assertNull(thrown, "$thrown")
    return image.toPixelMap()[1, 1]
  }

  @Test fun aDeepCommandIsLeftOutAndTheRestIsDrawn() {
    val block = "[${rect(Color.Red)},${nested(rect(Color.Blue), 50_000)}]"
    repeat(2) { assertEquals(HostColor.Red, drawn(block)) }
    assertEquals(1, reported.size, "$reported")
    assertTrue("nested deeper than" in reported.single(), "$reported")
  }

  @Test fun aCommandAtTheLimitIsDrawnOnASmallStack() {
    val blocks = WireDepth.MAX / 3 - 1
    // Less than the smallest main stack there is (iOS: 1 MB), and with room: about 60 blocks fit in it.
    assertEquals(HostColor.Blue, drawn("[${nested(rect(Color.Blue), blocks)}]", stackBytes = 768 * 1024))
    assertEquals(emptyList(), reported)
  }

  @Test fun theOtherTextsOfAGuestFallBackToTheirDefaults() {
    for (deep in listOf("[".repeat(100_000), "[".repeat(100_000) + "]".repeat(100_000), """{"a":""".repeat(100_000) + "1" + "}".repeat(100_000))) {
      assertNull(hostFling(deep))
      assertNull(parseBlock(deep)?.firstOrNull())
      assertEquals(emptyList(), parseActions(deep))
      assertEquals(emptyList(), RevealWireText.answers(deep))
      assertNull(RevealWireText.ack(deep))
      assertNull(readScrollState(deep))
    }
  }
}
