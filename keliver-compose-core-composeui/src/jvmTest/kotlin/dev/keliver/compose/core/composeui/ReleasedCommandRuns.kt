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
  androidx.compose.ui.test.ExperimentalTestApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.modifier.ExtraAnchoredDraggable
import dev.keliver.compose.remote.RemoteObjectWire
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Runs one released command on the host's own dispatcher and says what happened WHEN, so that the command's animation
// `spec` is part of what is read back: a host that no longer finds it plays its default, at other times.

/** Three anchors of a draggable: ids 1, 2, 3 at 0, 100 and 200 px. */
internal const val THREE_ANCHORS = """"anchors":[[1,0.0],[2,100.0],[3,200.0]],"gen":1"""

/** Each position [position] takes while [block] runs on a clock of 50 ms frames, with the time it was first seen. */
private fun played(position: () -> Float, block: suspend () -> Unit): String {
  val seen = ArrayList<String>()
  var last = position()
  val clock = object : MonotonicFrameClock {
    var millis = 0L
    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
      check(millis <= 10_000) { "the animation does not end" }
      val result = onFrame(millis * 1_000_000)
      if (position() != last) {
        last = position()
        seen += "${last.r()} at ${millis}ms"
      }
      millis += 50
      return result
    }
  }
  runBlocking(clock) { block() }
  return seen.joinToString()
}

/** A scroll command (`ScrollState`'s own, or `animateScrollBy` on anything that scrolls) as a guest sends it. */
internal fun scrollCommandRun(command: String, by: Boolean): String {
  val o = Json.parseToJsonElement(command).jsonObject
  val member = o.getValue("member").jsonPrimitive.int
  val args = o.getValue("args").jsonObject
  if (by) {
    var moved = 0f
    val scrollable = ScrollableState { delta -> delta.also { moved += it } }
    return played({ moved }) { scrollByCommand(scrollable, member, args) }
  }
  val state = ScrollState(0)
  return played({ state.value.toFloat() }) { ScrollStateRemote.invoke(state, member, args) { error(it) } }
}

private class Draggable(init: String, command: String) : ExtraAnchoredDraggable {
  override val state: RemoteObjectWire = Json.decodeFromString(
    RemoteObjectWire.serializer(),
    """{"id":"d","type":1005,"init":{"initial":1,$init},"observed":[],"commands":[$command]}""",
  )
  override val orientation: Int = 1
  override val enabled: Boolean = true
  override val reverseDirection: Int = 0
  override val onEvent: Int = 0
  override val fling: String = ""
}

/**
 * The newest state the host reports for a draggable made from [init] (beside `initial`: 1) after [command], read after
 * each of [afterMillis] (none: once it is idle).
 */
internal fun draggableRun(init: String, command: String, vararg afterMillis: Long): String {
  val words = ArrayList<Int>()
  val owner = object : GeneratedWidget {
    override var modifierEventSink: ((Int) -> Unit)? = { words += it }
  }
  // With times, the command arrives once the widget is up, as a guest's does: the animation then starts from the anchors.
  var element by mutableStateOf(Draggable(init, if (afterMillis.isEmpty()) command else ""))
  val read = ArrayList<String>()
  runComposeUiTest {
    setContent { Box(Modifier.size(100.dp).applyExtraAnchoredDraggable(element, owner, null)) }
    waitForIdle()
    if (afterMillis.isEmpty()) {
      read += lastSnapshot(words)
    } else {
      mainClock.autoAdvance = false
      element = Draggable(init, command)
      var now = 0L
      for (at in afterMillis) {
        mainClock.advanceTimeBy(at - now)
        now = at
        waitForIdle()
        read += "${at}ms: ${lastSnapshot(words).substringAfter("offset=").substringBefore(' ')}"
      }
    }
  }
  return read.joinToString()
}

/** The newest state snapshot (kind word 1) of a draggable's events: an event is its words, each as `-1 - word`, then the handle. */
private fun lastSnapshot(words: List<Int>): String {
  val events = ArrayList<List<Int>>()
  var event = ArrayList<Int>()
  for (w in words) {
    if (w < 0) {
      event.add(-1 - w)
    } else {
      events += event
      event = ArrayList()
    }
  }
  val s = events.last { it.firstOrNull() == 1 }
  return "current=${s[1]} settled=${s[2]} target=${s[3]} offset=${Float.fromBits((s[4] shl 16) or s[5])} gen=${s[9]}"
}
