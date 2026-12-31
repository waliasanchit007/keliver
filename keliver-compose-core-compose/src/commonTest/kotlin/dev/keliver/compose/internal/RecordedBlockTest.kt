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
package dev.keliver.compose.internal

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

/**
 * Review of #471, item 4: a block recorded at once (`graphicsLayer`, [RecordedBlock]'s `recordAtZero`) is recorded again at the
 * host's size report only when it read `size`. A `graphicsLayer` recording runs the block several times (the per-frame probe), so
 * the second recording was the cost; a block that did not read `size` has the same recording at any size.
 */
class RecordedBlockTest {
  private data class SizeProbe(val handle: Int) : dev.keliver.Modifier.UnscopedElement

  /** §57: a later host may append words; the size stays words 0 and 1. */
  @Test fun aSizeReportWithAThirdWordStillGivesTheSize() {
    val block = RecordedBlock({ w, h -> BlockRecording("[${w.toInt()},${h.toInt()}]", readSize = true) }, recordAtZero = true)
    var handle = -1
    val split = splitModifierEvents(
      ModifierRecordedElement(block) { _, given ->
        handle = given
        SizeProbe(given)
      },
    )
    for (event in intArrayOf(-1 - 100, -1 - 50, -1 - 7, handle)) split.events!!(event)
    assertEquals("[100,50]", block.json)
  }

  @Test fun aBlockThatDidNotReadSizeIsNotRecordedAgainAtTheHostsReport() {
    var calls = 0
    val block = RecordedBlock({ _, _ ->
      calls++
      BlockRecording("[0]", readSize = false)
    }, recordAtZero = true)
    assertEquals("[0]", block.json)
    block.onSize(100, 50)
    assertEquals("[0]", block.json)
    assertEquals(1, calls, "the report of a size it did not read costs no recording")
  }

  @Test fun aBlockThatDidNotReadSizeStillFollowsTheStateItReads() {
    var calls = 0
    val alpha = mutableStateOf(0.5f)
    val block = RecordedBlock({ _, _ ->
      calls++
      BlockRecording("[${alpha.value}]", readSize = false)
    }, recordAtZero = true)
    assertEquals("[0.5]", block.json)
    block.onSize(100, 50)
    Snapshot.withMutableSnapshot { alpha.value = 0.75f }
    assertEquals("[0.75]", block.json)
    assertEquals(2, calls)
  }

  @Test fun aBlockThatReadSizeIsRecordedAgainAtTheReportedSize() {
    val sizes = ArrayList<Pair<Float, Float>>()
    val block = RecordedBlock({ w, h ->
      sizes += w to h
      // Whole numbers: a Float prints "0.0" on the JVM and "0" on JS; `sizes` below checks the exact values.
      BlockRecording("[${w.toInt()},${h.toInt()}]", readSize = true)
    }, recordAtZero = true)
    assertEquals("[0,0]", block.json)
    block.onSize(100, 50)
    assertEquals("[100,50]", block.json)
    assertEquals(listOf(0f to 0f, 100f to 50f), sizes)
  }

  /** On Kotlin/JS a negative array size is the engine's own `RangeError`, which is a `Throwable` and no `Exception`. */
  @Test fun aBlockThatFailsAtTheSizeZeroWaitsWhateverItThrows() {
    fun bars(width: Float) = FloatArray((width / 8f).toInt() - 1)
    assertNull(recordUnlessItNeedsASize(0f, 0f, { true }) { bars(0f) }, "it had read its size: it waits")
    assertEquals(11, recordUnlessItNeedsASize(96f, 10f, { true }) { bars(96f) }?.size)
    assertFails("it had not read its size") { recordUnlessItNeedsASize(0f, 0f, { false }) { bars(0f) } }
    assertFails("a real size") { recordUnlessItNeedsASize(4f, 4f, { true }) { bars(4f) } }
  }
}
