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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import dev.keliver.widget.EventReportMerge

/*
 * MS4-46 (K11): the host's half of the size and position callbacks (`onSizeChanged`, `onGloballyPositioned`,
 * `onPlaced`, `onVisibilityChanged`). The real Compose modifier runs on the host; its value goes to the guest
 * as payload words on the widget's modifier-event channel, then the handle, as G3's size reports do
 * (RecordedDraw.kt), so no widget carries another property. The guest's `HostWords` reads the words back.
 * They cross as one event (§47), and a position or a size the guest has not taken yet is replaced by the newer one.
 */

/** A host value's [words], and what it does to an older one the guest has not taken yet ([merge]; null: nothing, both arrive). */
internal class HostValue(val words: IntArray, val merge: EventReportMerge?)

/** The words of a host value, in the layouts the guest's `dev.keliver.compose.internal.HostWords` reads. */
internal object HostWords {
  /** A change (`onVisibilityChanged`): the guest gets each one, so an element that came and went was seen (§47). */
  fun of(value: Boolean): HostValue = HostValue(intArrayOf(if (value) 1 else 0), merge = EventReportMerge.Newest)

  fun of(size: IntSize): HostValue = HostValue(intArrayOf(size.width, size.height), EventReportMerge.Newest)

  /**
   * A snapshot of [coordinates]: the size, the position in the root, the window and the parent, and the
   * bounds in the root, the window and the parent. Taken here, in the callback, because Compose's
   * coordinates are read synchronously and the guest is a message away.
   */
  fun of(coordinates: LayoutCoordinates): HostValue {
    val words = IntArray(20)
    words[0] = coordinates.size.width
    words[1] = coordinates.size.height
    words.put(2, coordinates.positionInRoot())
    words.put(4, coordinates.positionInWindow())
    words.put(6, coordinates.positionInParent())
    words.put(8, coordinates.boundsInRoot())
    words.put(12, coordinates.boundsInWindow())
    words.put(16, coordinates.boundsInParent())
    return HostValue(words, EventReportMerge.Newest)
  }

  /** A float as a non-negative word: its bits shifted right by one (the lowest mantissa bit is dropped). */
  fun word(value: Float): Int = value.toRawBits() ushr 1

  private fun IntArray.put(at: Int, offset: Offset) {
    this[at] = word(offset.x)
    this[at + 1] = word(offset.y)
  }

  private fun IntArray.put(at: Int, rect: Rect) {
    this[at] = word(rect.left)
    this[at + 1] = word(rect.top)
    this[at + 2] = word(rect.right)
    this[at + 3] = word(rect.bottom)
  }
}

/**
 * Sends one modifier's host value to the guest **once per change**: Compose calls a size or position
 * callback again whenever the callback's lambda changes (its node resets what it last saw), and the
 * host's lambda is new on every recomposition of the renderer, so a value equal to the last one sent for
 * the same handle is not sent again. A new handle (the guest's chain changed) sends the value again,
 * since the handle now names another lambda in the guest.
 */
internal class HostWordsReport {
  var owner: GeneratedWidget? = null
  private var lastHandle = -1
  private var last: IntArray? = null
  private var lastSink: ((Int) -> Unit)? = null

  /** Forgets what was sent, so the next value is sent whatever it equals (a rebound sink, a new node). */
  fun reset() {
    lastHandle = -1
    last = null
    lastSink = null
  }

  fun send(handle: Int, value: HostValue) = send(handle, value.words, value.merge)

  fun send(handle: Int, words: IntArray, merge: EventReportMerge? = null) {
    val sink = owner?.modifierEventSink ?: return
    // A rebound sink (the guest reconnected) is a new receiver: it has seen nothing yet.
    if (sink !== lastSink) reset()
    if (handle == lastHandle && last.contentEquals(words)) return
    lastSink = sink
    lastHandle = handle
    last = words
    sink.report(words, handle, merge)
  }
}

/** The reporter of one modifier element of [owner]'s chain, kept across recompositions. */
@Composable
internal fun rememberHostWords(owner: GeneratedWidget?): HostWordsReport {
  val report = remember { HostWordsReport() }
  // The same reporter given another owner (a recycled node) starts afresh too.
  if (report.owner !== owner) report.reset()
  report.owner = owner
  return report
}
