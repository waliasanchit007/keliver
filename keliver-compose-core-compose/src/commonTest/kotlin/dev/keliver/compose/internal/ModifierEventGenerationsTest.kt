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
@file:OptIn(ExperimentalCoroutinesApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.compose.ExtraDraggableImpl
import dev.keliver.compose.core.compose.ExtraInteractionImpl
import dev.keliver.compose.core.compose.GenCombinedClickable1Impl
import dev.keliver.compose.core.compose.GenOnSizeChanged1Impl
import dev.keliver.compose.foundation.combinedClickable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.interaction.InteractionBits
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.interaction.collectIsPressedAsState
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.layout.onSizeChanged
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject

private fun newRemote() = RemoteObject(id = "r", type = 1)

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

  private enum class Chain { Drag, Size, SizeOther, Nothing, DragAndSize, Remote, Combined, Press, RememberedPress }

  /** What a remote element's factory sends: only its handle matters here. */
  private data class RemoteProbe(val handle: Int) : dev.keliver.Modifier.UnscopedElement

  private class Harness(private val scope: TestScope) {
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoNodes(), recomposer)
    private var frame = 0L

    var chain by mutableStateOf(Chain.Drag)
    var remote by mutableStateOf(newRemote())
    var longClickPresent by mutableStateOf(true)
    val pressSource = MutableInteractionSource()
    var pressedNow = false

    /** The interaction element on the wire, if the chain has one. */
    fun interaction(): ExtraInteractionImpl? {
      var out: ExtraInteractionImpl? = null
      split!!.modifier.forEach { if (it is ExtraInteractionImpl) out = it }
      return out
    }

    /** What the host sends for a state: the bits as one word, then the handle. */
    fun hostSendsState(handle: Int, bits: Int) {
      val events = split!!.events!!
      events(-1 - bits)
      events(handle)
    }
    val clicks = mutableListOf<String>()
    val longClicks = mutableListOf<String>()
    private val onClick: () -> Unit = { clicks += "click" }
    private val onLongClick: () -> Unit = { longClicks += "long" }

    /** The long click's and the click's handles on the wire (0: absent). */
    fun combinedHandles(): Pair<Int, Int> {
      var out: Pair<Int, Int>? = null
      split!!.modifier.forEach { if (it is GenCombinedClickable1Impl) out = it.onLongClick to it.onClick }
      return out!!
    }

    /** Bumped to recompose the chain with everything else unchanged. */
    var tick by mutableStateOf(0)

    /** Whether the remote element takes reports (word 0 is then the kind) or only acknowledgements. */
    var withReport = true
    val reports = mutableListOf<List<Int>>()
    val failures = mutableListOf<String>()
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
          Chain.Combined -> Modifier.combinedClickable(onLongClick = if (longClickPresent) onLongClick else null, onClick = onClick)
          Chain.Press -> interactionReport(pressSource)
          Chain.RememberedPress -> remember { interactionReport(pressSource) }
          Chain.Remote -> {
            tick // read, so a bump recomposes
            ModifierRemoteElement(
              feature = null,
              what = "TestRemote",
              remote = remote,
              onFailed = { failures += it },
              onReport = if (withReport) ({ reports += it.toList() }) else null,
            ) { _, handle -> RemoteProbe(handle) }
          }
        }
        split = rememberModifierEvents(modifier)
        if (chain == Chain.Press || chain == Chain.RememberedPress) {
          val pressed = pressSource.collectIsPressedAsState().value
          SideEffect { pressedNow = pressed }
        }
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
          is RemoteProbe -> out += it.handle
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

    /** Words (each sent as `-1 - word`), then the handle, as the host sends a remote element's report or acknowledgement. */
    fun hostSendsWords(handle: Int, vararg words: Int) {
      val events = split!!.events!!
      for (w in words) events(-1 - w)
      events(handle)
    }

    fun close() {
      composition.dispose()
      recomposer.cancel()
    }
  }

  @Test fun aNewRemoteObjectAtTheSameIndexIsANewElementAndTheOldOnesReportIsDropped() = runTest {
    val h = Harness(this)
    try {
      h.chain = Chain.Remote
      h.settle()
      val first = h.handles().single()
      h.hostSendsWords(first, 1, 5) // kind 1: a report of the object's fields
      assertEquals(listOf(listOf(1, 5)), h.reports)

      // The guest keeps the SAME object across a recomposition: the same generation, so a late event is still the object's.
      h.tick++
      h.settle()
      assertEquals(listOf(first), h.handles())
      h.hostSendsWords(first, 1, 6)
      assertEquals(listOf(listOf(1, 5), listOf(1, 6)), h.reports)
      assertEquals(0, StaleModifierEvents.dropped)

      // A NEW object (a new requester or state) at the same index: the old object's report is not the new one's.
      h.reports.clear()
      h.remote = newRemote()
      h.settle()
      val second = h.handles().single()
      assertNotEquals(first, second, "a new remote object at this index is a new generation")
      h.hostSendsWords(first, 1, 7)
      assertEquals(emptyList(), h.reports)
      assertEquals(1, StaleModifierEvents.dropped)
      h.hostSendsWords(second, 1, 8)
      assertEquals(listOf(listOf(1, 8)), h.reports)
    } finally {
      h.close()
    }
  }

  @Test fun aNewRemoteObjectAtTheSameIndexDropsTheOldOnesAcknowledgement() = runTest {
    val h = Harness(this)
    try {
      h.withReport = false
      h.chain = Chain.Remote
      h.settle()
      val first = h.handles().single()
      h.remote = newRemote()
      h.settle()
      val second = h.handles().single()
      assertNotEquals(first, second)
      val failed = (7 shl 2) or 1 // command 7 failed
      h.hostSendsWords(first, failed)
      assertEquals(emptyList(), h.failures, "the old object's acknowledgement does not reach the new one")
      assertEquals(1, StaleModifierEvents.dropped)
      h.hostSendsWords(second, failed)
      assertEquals(1, h.failures.size)
    } finally {
      h.close()
    }
  }

  @BeforeTest fun clearCount() {
    StaleModifierEvents.dropped = 0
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

  @Test fun aLongPressInFlightWhenOnLongClickBecomesNullNeverRunsOnClick() = runTest {
    val h = Harness(this)
    try {
      h.chain = Chain.Combined
      h.settle()
      val (longHandle, clickHandle) = h.combinedHandles()
      h.longClickPresent = false
      h.settle()
      val (absent, clickAfter) = h.combinedHandles()
      assertEquals(0, absent)
      assertEquals(clickHandle, clickAfter, "onClick keeps its slot: its place does not move when another event goes")
      h.split!!.events!!(longHandle) // the long press the host sent before it knew
      assertEquals(emptyList(), h.clicks)
      assertEquals(emptyList(), h.longClicks)
      assertEquals(1, StaleModifierEvents.dropped)
      h.split!!.events!!(clickAfter)
      assertEquals(listOf("click"), h.clicks)
    } finally {
      h.close()
    }
  }

  @Test fun aTapInFlightWhenOnLongClickAppearsStillRunsOnClickAndNotOnLongClick() = runTest {
    val h = Harness(this)
    try {
      h.longClickPresent = false
      h.chain = Chain.Combined
      h.settle()
      val (absent, clickHandle) = h.combinedHandles()
      assertEquals(0, absent)
      h.longClickPresent = true
      h.settle()
      val (longHandle, clickAfter) = h.combinedHandles()
      assertNotEquals(longHandle, clickAfter)
      assertEquals(clickHandle, clickAfter)
      h.split!!.events!!(clickHandle) // the tap the host sent before the long click existed
      assertEquals(listOf("click"), h.clicks)
      assertEquals(emptyList(), h.longClicks)
      h.split!!.events!!(longHandle)
      assertEquals(listOf("long"), h.longClicks)
    } finally {
      h.close()
    }
  }

  @Test fun theSourceIsSentOnlyOnceTheStateIsReadAndEachReportIsAcknowledged() = runTest {
    val h = Harness(this)
    try {
      // A source nothing reads sends nothing.
      var sent = false
      splitModifierEvents(interactionReport(MutableInteractionSource())).modifier.forEach { if (it is ExtraInteractionImpl) sent = true }
      assertEquals(false, sent)
      // A modifier remembered before anyone read the state (`remember { Modifier.clickable(source, …) }`) still reports.
      h.chain = Chain.RememberedPress
      h.settle()
      assertNotNull(h.interaction())
      h.chain = Chain.Press
      h.settle()
      val first = h.interaction()!!
      assertEquals(InteractionBits.PRESSED, first.mask)
      assertEquals(0, first.target)
      h.hostSendsState(first.onState, InteractionBits.PRESSED)
      h.settle()
      assertEquals(true, h.pressedNow)
      // The guest took one report: the host may send the next.
      assertEquals(first.ack + 1, h.interaction()!!.ack)
      h.hostSendsState(first.onState, 0)
      h.settle()
      assertEquals(false, h.pressedNow)
      assertEquals(first.ack + 2, h.interaction()!!.ack)
      // Pressed, and the element leaves the chain: the state is not left behind.
      h.hostSendsState(first.onState, InteractionBits.PRESSED)
      h.settle()
      h.chain = Chain.Nothing
      h.settle()
      h.chain = Chain.Press
      h.settle()
      assertEquals(false, h.pressedNow)
    } finally {
      h.close()
    }
  }

  @Test fun anAcknowledgementOfAnUnknownStatusIsSaidAndTheCommandIsCancelled() = runTest {
    val h = Harness(this)
    val said = mutableListOf<String>()
    val sink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { said += it }
    try {
      h.chain = Chain.Remote
      h.settle()
      h.remote.send(1, JsonObject(emptyMap()))
      h.settle()
      val seq = h.remote.wire.commands.single().seq
      // Kind 0 (acknowledgements), then the command's number with status 3.
      h.hostSendsWords(h.handles().single(), 0, seq * 4 + 3)
      h.settle()
      assertEquals(false, h.remote.hasPending)
      assertEquals(emptyList(), h.failures)
      assertEquals(1, said.count { "status 3" in it }, said.toString())
    } finally {
      AnimationMismatches.sink = sink
      AnimationMismatches.reset()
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
