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
@file:OptIn(
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  kotlinx.coroutines.ExperimentalCoroutinesApi::class,
)

package dev.keliver.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.gestures.DraggableAnchors
import dev.keliver.compose.foundation.gestures.DraggableState
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.TransformableState
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.transformable
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.text.input.TextFieldState
import dev.keliver.compose.internal.HostWords
import dev.keliver.compose.internal.ModifierRemoteElement
import dev.keliver.compose.internal.splitModifierEvents
import dev.keliver.compose.material3.ShownSnackbars
import dev.keliver.compose.material3.SnackbarDuration
import dev.keliver.compose.material3.TopAppBarScrollBehavior
import dev.keliver.compose.material3.TopAppBarState
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.semantics.onFillData
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.compose.ui.semantics.semanticsActionHash
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.input.textFieldValue
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.wire.FloatRangeWire
import dev.keliver.compose.wire.ImageStateWire
import dev.keliver.compose.wire.TextFieldValueWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * One report of each kind a host sends, written out, and read by the guest's own reader. A 0.5.0 guest must work with every
 * later host, so a later host sends these shapes and numbers as they stand: a literal here is never changed, only added to.
 *
 * In the word reports a float is either its two 16-bit halves (exact: the drag, transform and anchored reports) or its bits
 * shifted right by one ([HostWords.float]).
 */
class ReleasedHostReportsTest {
  private fun report(json: String): RemoteReport = Json.decodeFromString(RemoteReport.serializer(), json)

  private fun json(text: String) = Json.parseToJsonElement(text)

  /** One host event: `-1 - word` for each word, then the handle (the chain's only lambda is handle 0). */
  private fun send(events: (Int) -> Unit, vararg words: Int) {
    for (w in words) events(-1 - w)
    events(0)
  }

  private data class Probe(val handle: Int) : dev.keliver.Modifier.UnscopedElement

  @Test
  fun fieldsAndSettledValuesWithAKeyFromANewerHost() {
    val state = TextFieldState()
    state.onHostReport(report("""{"fields":{"1":"héllo 😀","2":1,"3":4},"a later key":{"x":1}}"""))
    assertEquals("héllo 😀", state.text)
    assertEquals(TextRange(1, 4), state.selection)
    state.onHostReport(report("""{"settled":{"1":"settled","2":7,"3":7}}"""))
    assertEquals("settled", state.text)
    assertEquals(TextRange(7), state.selection)
  }

  @Test
  fun doneFailedAndCancelledCommands() = runTest(UnconfinedTestDispatcher()) {
    val remote = RemoteObject("r", 1)
    remote.attach()
    val done = async { remote.call(1, buildJsonObject {}) }
    val failed = async { runCatching { remote.call(2, buildJsonObject {}) }.exceptionOrNull()?.message }
    val cancelled = async(Dispatchers.Unconfined) { remote.call(3, buildJsonObject {}) }
    val (a, b, c) = remote.wire.commands.map { it.seq }
    remote.onHostReport(report("""{"done":{"$a":2.5},"failed":{"$b":"no such item"},"cancelled":[$c]}"""))
    assertEquals(JsonPrimitive(2.5), done.await())
    assertEquals("no such item", failed.await())
    cancelled.join()
    assertEquals(true, cancelled.isCancelled)
  }

  /** A negative field key is the answer to something the guest asked ahead, not a field. */
  @Test
  fun whatTheGuestAskedAhead() {
    val remote = RemoteObject("r", 1)
    val asked = mutableListOf<String>()
    remote.onAsked = { asked += it.toString() }
    remote.onHostReport(report("""{"fields":{"-1":[4,true]}}"""))
    assertEquals(listOf("[4,true]"), asked)
  }

  @Test
  fun commandsAcknowledgedInWords() = runTest(UnconfinedTestDispatcher()) {
    val remote = RemoteObject("r", 1)
    remote.attach()
    val failures = mutableListOf<String>()
    val split = splitModifierEvents(
      ModifierRemoteElement(null, "Modifier.test", remote, onFailed = { failures += it }) { _, handle -> Probe(handle) },
    )
    val done = async { remote.call(1, buildJsonObject {}) }
    val failed = async { runCatching { remote.call(2, buildJsonObject {}) } }
    val cancelled = async { remote.call(3, buildJsonObject {}) }
    val (a, b, c) = remote.wire.commands.map { it.seq }
    // seq * 4 + status: 0 done, 1 failed, 2 cancelled.
    send(checkNotNull(split.events), a * 4 + 0, b * 4 + 1, c * 4 + 2)
    assertEquals(JsonNull, done.await())
    assertEquals(true, failed.await().isFailure)
    assertEquals(1, failures.size)
    cancelled.join()
    assertEquals(true, cancelled.isCancelled)
  }

  @Test
  fun scrollStateWords() = runTest(UnconfinedTestDispatcher()) {
    val state = ScrollState(0)
    state.remote.attach()
    // payload * 8 + kind: value 40, max 500, viewport 300, flags 3; kind 7 is from a newer host and is left out.
    state.onHostWords(intArrayOf(321, 4002, 2403, 30, 15))
    assertEquals(40, state.value)
    assertEquals(500, state.maxValue)
    assertEquals(300, state.viewportSize)
    assertEquals(true, state.canScrollForward)
    assertEquals(true, state.canScrollBackward)
    // What a scrollBy consumed, in 1/256 px (kinds 4 and 5, the sign by the kind), then the acknowledgement without a result.
    for ((word, consumed) in listOf(5124 to 2.5f, 5125 to -2.5f)) {
      val scroll = async { state.scrollByWire(10f, false, null) }
      state.onHostWords(intArrayOf(word))
      state.remote.onHostReport(report("""{"done":{"${state.remote.wire.commands.last().seq}":null}}"""))
      assertEquals(consumed, scroll.await())
    }
  }

  @Test
  fun lazyListLayoutInfo() {
    val state = LazyListState()
    state.remote.onHostReport(
      report(
        """{"fields":{"1":12,"2":true,"3":true,"4":false,"6":3,"7":true,"8":false,""" +
          """"5":{"t":100,"s":-16,"e":600,"w":400,"h":616,"v":false,"r":false,"b":16,"a":8,"g":4,""" +
          """"i":[[3,-12,120],[4,112,121]],"later":1}}}""",
      ),
    )
    assertEquals(3, state.firstVisibleItemIndex)
    assertEquals(12, state.firstVisibleItemScrollOffset)
    assertEquals(true, state.canScrollBackward)
    assertEquals(true, state.canScrollForward)
    assertEquals(false, state.isScrollInProgress)
    assertEquals(true, state.lastScrolledForward)
    assertEquals(false, state.lastScrolledBackward)
    val info = state.layoutInfo
    assertEquals(100, info.totalItemsCount)
    assertEquals(-16, info.viewportStartOffset)
    assertEquals(600, info.viewportEndOffset)
    assertEquals(IntSize(400, 616), info.viewportSize)
    assertEquals(16, info.beforeContentPadding)
    assertEquals(8, info.afterContentPadding)
    assertEquals(4, info.mainAxisItemSpacing)
    assertEquals(listOf(Triple(3, -12, 120), Triple(4, 112, 121)), info.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) })
  }

  /** The top app bar's behaviour carries its state's own report as its field 1. */
  @Test
  fun aReportInsideAReport() {
    val state = TopAppBarState(RemoteObject("r", 1))
    TopAppBarScrollBehavior(state, 0).onHostReport(report("""{"fields":{"1":{"fields":{"3":-12.5,"5":40.0}}}}"""))
    assertEquals(-12.5f, state.heightOffset)
    assertEquals(40f, state.contentOffset)
  }

  @Test
  fun snackbarOnShow() {
    val remote = RemoteObject("r", 1)
    val snackbars = ShownSnackbars(remote, 1, 2, 3)
    remote.onHostReport(report("""{"fields":{"1":{"k":"h1","m":"Saved","a":"Undo","w":true,"d":"Long","later":1}}}"""))
    val visuals = checkNotNull(snackbars.current).visuals
    assertEquals("Saved", visuals.message)
    assertEquals("Undo", visuals.actionLabel)
    assertEquals(true, visuals.withDismissAction)
    assertEquals(SnackbarDuration.Long, visuals.duration)
  }

  @Test
  fun imageStateTextFieldValueAndRange() {
    val image = ImageStateWire.Codec.fromJson(json("""{"s":"error","w":3,"h":4,"m":"404","r":7,"later":1}"""))
    assertEquals(listOf("error", 3, 4, "404", 7), listOf(image.state, image.width, image.height, image.message, image.request))
    val value = textFieldValue(TextFieldValueWire.Codec.fromJson(json("""["héllo",1,4,0,2]""")))
    assertEquals("héllo", value.text)
    assertEquals(TextRange(1, 4), value.selection)
    assertEquals(TextRange(0, 2), value.composition)
    assertEquals(0.25f..0.75f, FloatRangeWire.Codec.fromJson(json("[0.25,0.75]")).toRange())
  }

  @Test
  fun hostWords() {
    assertEquals(true, HostWords.boolean(intArrayOf(1)))
    assertEquals(false, HostWords.boolean(intArrayOf(0)))
    assertEquals(IntSize(320, 48), HostWords.intSize(intArrayOf(320, 48)))
    // size, root/window/parent position, root/window/parent bounds; 532676608 is 1f, 536870912 is 2f, 541065216 is 4f.
    val at = checkNotNull(
      HostWords.layoutCoordinates(
        intArrayOf(
          100, 50,
          532676608, 536870912,
          541065216, 532676608,
          0, 536870912,
          0, 532676608, 536870912, 541065216,
          532676608, 536870912, 541065216, 541065216,
          0, 0, 532676608, 536870912,
        ),
      ),
    )
    assertEquals(IntSize(100, 50), at.size)
    assertEquals(Offset(1f, 2f), at.rootPosition)
    assertEquals(Offset(4f, 1f), at.windowPosition)
    assertEquals(Offset(0f, 2f), at.parentPosition)
    assertEquals(Rect(0f, 1f, 2f, 4f), at.rootBounds)
    assertEquals(Rect(1f, 2f, 4f, 4f), at.windowBounds)
    assertEquals(Rect(0f, 0f, 1f, 2f), at.parentBounds)
  }

  /** Word 0 the kind: 0 a delta, 1 started (the position), 2 stopped (the velocity). */
  @Test
  fun dragWords() {
    val seen = mutableListOf<Any>()
    val split = splitModifierEvents(
      Modifier.draggable(
        DraggableState { seen += it },
        Orientation.Horizontal,
        onDragStarted = { seen += it },
        onDragStopped = { seen += "velocity $it" },
      ),
    )
    val events = checkNotNull(split.events)
    send(events, 1, 16320, 0, 16400, 0) // started at 1.5, 2.25
    send(events, 0, 48896, 0) // delta -0.5
    send(events, 2, 17096, 0) // stopped at 100
    assertEquals(listOf<Any>(Offset(1.5f, 2.25f), -0.5f, "velocity 100.0"), seen)
  }

  /** Kind 0: zoom, pan x, pan y, rotation. Kind 1: whether a transform is going on. */
  @Test
  fun transformWords() {
    val seen = mutableListOf<Any>()
    val state = TransformableState { zoom, pan, rotation -> seen.add(listOf(zoom, pan, rotation)) }
    val events = checkNotNull(splitModifierEvents(Modifier.transformable(state)).events)
    send(events, 1, 1)
    assertEquals(true, state.isTransformInProgress)
    send(events, 0, 16320, 0, 16400, 0, 48896, 0, 17096, 0)
    send(events, 1, 0)
    assertEquals(false, state.isTransformInProgress)
    assertEquals(listOf<Any>(listOf(1.5f, Offset(2.25f, -0.5f), 100f)), seen)
  }

  /**
   * Kind 1, the ids of the current, settled and target values (the initial value is 0, then the anchors in order), the offset,
   * the velocity, whether it animates, the anchors' generation, and which of offset (1) and velocity (2) are in the report.
   */
  @Test
  fun anchoredDraggableSnapshot() {
    val state = AnchoredDraggableState(
      "closed",
      DraggableAnchors {
        "closed" at 0f
        "open" at 100f
      },
    )
    state.remote.wire
    state.onHostReport(intArrayOf(1, 1, 0, 1, 16320, 0, 17096, 0, 1, 1, 3))
    assertEquals("open", state.currentValue)
    assertEquals("closed", state.settledValue)
    assertEquals("open", state.targetValue)
    assertEquals(1.5f, state.requireOffset())
    assertEquals(100f, state.lastVelocity)
    assertEquals(true, state.isAnimationRunning)
  }

  /** Position in the list, the action's hash (the guest's own, echoed), then the arguments: a text is its length and UTF-16 units. */
  @Test
  fun semanticsActionWords() {
    val seen = mutableListOf<String?>()
    val split = splitModifierEvents(
      Modifier.semantics {
        onFillData {
          seen += it.textValue?.toString()
          true
        }
      },
    )
    val hash = semanticsActionHash("onFillData", null)
    send(checkNotNull(split.events), 0, hash, 1, 3, 'h'.code, 0xD83D, 0xDE00)
    assertEquals(listOf<String?>("h😀"), seen)
  }
}
