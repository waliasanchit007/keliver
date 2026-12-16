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
@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.core.compose.ExtraDraggableImpl
import dev.keliver.compose.core.compose.GenOnSizeChanged1Impl
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.layout.onSizeChanged
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * U64 (6), design §41.3: a modifier event in flight when the guest changes the chain is dropped, not given to the element
 * that now has its index. The host's half only echoes the handle (core-composeui's GestureTest runs the real gesture).
 */
class ModifierEventGenerationsTest {
  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private enum class Chain { Drag, Size, SizeOther, Nothing, DragAndSize }

  private class Harness(private val scope: TestScope) {
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoNodes(), recomposer)
    private var frame = 0L

    var chain by mutableStateOf(Chain.Drag)
    var split: SplitModifier? = null
    val deltas = mutableListOf<Float>()
    val sizes = mutableListOf<Pair<Int, Int>>()
    private val onSize: (dev.keliver.compose.ui.unit.IntSize) -> Unit = { sizes += it.width to it.height }
    private val onSizeOther: (dev.keliver.compose.ui.unit.IntSize) -> Unit = { sizes += -it.width to -it.height }

    init {
      scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
      composition.setContent {
        val state = rememberDraggableState { deltas += it }
        val drag = Modifier.draggable(state, Orientation.Horizontal)
        val modifier = when (chain) {
          Chain.Drag -> drag
          Chain.Size -> Modifier.onSizeChanged(onSize)
          Chain.SizeOther -> Modifier.onSizeChanged(onSizeOther)
          Chain.Nothing -> Modifier
          Chain.DragAndSize -> drag.onSizeChanged(onSize)
        }
        split = rememberModifierEvents(modifier)
      }
      settle()
    }

    fun settle() {
      repeat(3) {
        Snapshot.sendApplyNotifications()
        scope.runCurrent()
        frame += 16_000_000L
        clock.sendFrame(frame)
        scope.runCurrent()
      }
    }

    /** The handles of the chain's wire elements, in order. */
    fun handles(): List<Int> {
      val out = mutableListOf<Int>()
      split!!.modifier.forEach {
        when (it) {
          is ExtraDraggableImpl -> out += it.onEvent
          is GenOnSizeChanged1Impl -> out += it.onSizeChanged
          else -> Unit
        }
      }
      return out
    }

    /** What the host sends for one drag delta (kind 0, the float as two 16-bit words, then the handle), by the handle it knew. */
    fun hostSendsDelta(handle: Int, delta: Float) {
      val events = split!!.events!!
      val bits = delta.toRawBits()
      events(-1 - 0)
      events(-1 - ((bits ushr 16) and 0xFFFF))
      events(-1 - (bits and 0xFFFF))
      events(handle)
    }

    fun hostSendsSize(handle: Int, width: Int, height: Int) {
      val events = split!!.events!!
      events(-1 - width)
      events(-1 - height)
      events(handle)
    }

    fun close() {
      composition.dispose()
      recomposer.cancel()
    }
  }

  @AfterTest fun resetCount() {
    StaleModifierEvents.dropped = 0
  }

  @Test fun aDragsDeltasInFlightWhenTheGuestSwapsItForOnSizeChangedNeverReachTheSizeCallback() = runTest {
    val h = Harness(this)
    try {
      val dragHandle = h.handles().single()
      h.hostSendsDelta(dragHandle, 12.5f)
      assertEquals(listOf(12.5f), h.deltas)

      // The guest drops `draggable` and adds `onSizeChanged` at the same index; the host's deltas are still on their way.
      h.chain = Chain.Size
      h.settle()
      val sizeHandle = h.handles().single()
      assertNotEquals(dragHandle, sizeHandle, "the element at index 0 changed kind: a new generation")

      h.hostSendsDelta(dragHandle, 7.25f)
      h.hostSendsDelta(dragHandle, -3f)
      assertEquals(listOf(12.5f), h.deltas, "a stale delta is not a drag's any more")
      assertEquals(emptyList(), h.sizes, "the size callback never read the drag's words")
      assertEquals(2, StaleModifierEvents.dropped)

      // The new element works, and nothing the dropped events left behind (their words) leaks into its report.
      h.hostSendsSize(sizeHandle, 300, 200)
      assertEquals(listOf(300 to 200), h.sizes)
    } finally {
      h.close()
    }
  }

  @Test fun anElementRemovedAndAddedBackIsANewElementToo() = runTest {
    val h = Harness(this)
    try {
      val first = h.handles().single()
      h.chain = Chain.Nothing
      h.settle()
      h.chain = Chain.Drag
      h.settle()
      val second = h.handles().single()
      assertNotEquals(first, second, "an event of the drag that was removed is not the new drag's")
      h.hostSendsDelta(first, 1f)
      assertEquals(emptyList(), h.deltas)
      h.hostSendsDelta(second, 2f)
      assertEquals(listOf(2f), h.deltas)
    } finally {
      h.close()
    }
  }

  @Test fun anIndexShiftedByARemovalDropsTheOldHandleOfTheElementThatMovedIntoIt() = runTest {
    val h = Harness(this)
    try {
      h.chain = Chain.DragAndSize
      h.settle()
      val (dragHandle, sizeHandle) = h.handles()
      h.chain = Chain.Size // the size callback moves from index 1 to index 0
      h.settle()
      val now = h.handles().single()
      h.hostSendsSize(sizeHandle, 5, 6) // sent for index 1 of the old chain: nothing is there
      h.hostSendsDelta(dragHandle, 1f)
      assertEquals(emptyList(), h.sizes)
      assertEquals(emptyList(), h.deltas)
      h.hostSendsSize(now, 5, 6)
      assertEquals(listOf(5 to 6), h.sizes)
    } finally {
      h.close()
    }
  }

  @Test fun aChainThatNeverChangesKeepsPositionHandlesAndAChangedCallbackKeepsTheWire() = runTest {
    val h = Harness(this)
    try {
      assertEquals(listOf(0), h.handles())
      h.chain = Chain.Size
      h.settle()
      val size = h.handles().single()
      val wire = h.split!!.modifier
      h.chain = Chain.SizeOther // the same kind of element with another callback: same handle, so nothing is resent
      h.settle()
      assertEquals(listOf(size), h.handles())
      assertEquals(wire, h.split!!.modifier)
      h.hostSendsSize(size, 3, 4)
      assertEquals(listOf(-3 to -4), h.sizes, "the NEW callback ran")
      assertEquals(0, StaleModifierEvents.dropped)
    } finally {
      h.close()
    }
  }

  @Test fun outsideCompositionNothingIsKeptAndEveryHandleIsItsPosition() {
    val split = splitModifierEvents(Modifier.onSizeChanged { })
    var size: Int? = null
    split.modifier.forEach { if (it is GenOnSizeChanged1Impl) size = it.onSizeChanged }
    assertEquals(0, size)
  }
}
