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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import dev.keliver.compose.foundation.ScrollStateWords
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.widget.EventReport
import dev.keliver.widget.EventReportMerge

/*
 * §57: every host report (words, then the handle of the guest's lambda) crosses to the guest as ONE event, and what a newer
 * report does to one the guest has not taken yet is said where it is sent:
 *
 * - a state (a position, a size): the newest replaces the older ([EventReportMerge.Newest]);
 * - a drag's deltas: added up while they go the same way ([DragDeltas]);
 * - a pinch's changes: one change that stands for both ([Transforms]);
 * - a scroll state's fields: the newest of each field ([ScrollStateFields]);
 * - an anchored draggable's snapshot: the newest, unless a settled value would be lost ([AnchoredSnapshots]);
 * - everything else (a start or a stop, whether a pinch is in progress, a visibility or focus change, a semantics action, what a
 *   scroll command consumed, a command's acknowledgement): always delivered (null).
 */

/** Sends [words] (each 0 or more) and then [handle] as one event. */
internal fun ((Int) -> Unit).report(words: IntArray, handle: Int, merge: EventReportMerge? = null) {
  EventReport.send(this, words, handle, merge)
}

internal const val DRAG_DELTA = 0
internal const val DRAG_STARTED = 1
internal const val DRAG_STOPPED = 2

/** A float as two 16-bit words at [at]: exact. */
internal fun IntArray.putExact(at: Int, value: Float) {
  val bits = value.toRawBits()
  this[at] = (bits ushr 16) and 0xFFFF
  this[at + 1] = bits and 0xFFFF
}

internal fun IntArray.exact(at: Int): Float = Float.fromBits((this[at] shl 16) or (this[at + 1] and 0xFFFF))

/**
 * Two deltas of one drag that wait together arrive as their sum. Compose promises the callback the distance, not the number of
 * calls (it already gives one delta per frame, however many times the finger was sampled). Only deltas that go the SAME way
 * are added: a callback that clamps (`(offset + delta).coerceIn(0f, max)`, Compose's own sample) ends at the same place then,
 * and would not for a drag past the end and back. A start or a stop is never merged, and no delta passes one.
 */
internal val DragDeltas = EventReportMerge { older, newer ->
  if (older.size != 3 || newer.size != 3 || older[0] != DRAG_DELTA || newer[0] != DRAG_DELTA) return@EventReportMerge null
  val a = older.exact(1)
  val b = newer.exact(1)
  if (a < 0f && b > 0f || a > 0f && b < 0f) return@EventReportMerge null
  IntArray(3).also {
    it[0] = DRAG_DELTA
    it.putExact(1, a + b)
  }
}

internal const val TRANSFORM_CHANGE = 0
internal const val TRANSFORM_PROGRESS = 1
private const val TRANSFORM_WORDS = 9

/** The words of one change of a pinch: the kind, then the four numbers, exact. */
internal fun transformWords(zoom: Float, panX: Float, panY: Float, rotation: Float): IntArray = IntArray(TRANSFORM_WORDS).also {
  it[0] = TRANSFORM_CHANGE
  it.putExact(1, zoom)
  it.putExact(3, panX)
  it.putExact(5, panY)
  it.putExact(7, rotation)
}

/**
 * Two changes of one pinch that wait together arrive as one: the zoom is a ratio of finger distances, so the zooms multiply, and
 * the pan and the rotation are differences, so they add up. It is what Compose itself gives for the two steps when its thread was
 * late for the first. Across a turn too, unlike [DragDeltas]: the numbers of a pinch jitter around "no change", so a rule that
 * stops at a turn would hardly ever merge, and a slow guest would fall behind by every frame of the pinch. Whether a pinch is in
 * progress is never merged, and no change passes it.
 */
internal val Transforms = EventReportMerge { older, newer ->
  if (older.size != TRANSFORM_WORDS || newer.size != TRANSFORM_WORDS) return@EventReportMerge null
  if (older[0] != TRANSFORM_CHANGE || newer[0] != TRANSFORM_CHANGE) return@EventReportMerge null
  transformWords(
    zoom = older.exact(1) * newer.exact(1),
    panX = older.exact(3) + newer.exact(3),
    panY = older.exact(5) + newer.exact(5),
    rotation = older.exact(7) + newer.exact(7),
  )
}

/** An anchored draggable's snapshot: how many words, and where the ones the merge reads are. Written in Gestures.kt. */
internal const val ANCHORED_WORDS = 11
internal const val ANCHORED_KIND = 0
internal const val ANCHORED_SETTLED = 2
internal const val ANCHORED_FLAGS = 10

/**
 * An anchored draggable's snapshot replaces an older one: it holds every field. Not when the settled value differs (the guest
 * must see each value the state settled at), nor when the older one carries an offset or a velocity the newer leaves out.
 */
internal val AnchoredSnapshots = EventReportMerge { older, newer ->
  val replaces = older.size == ANCHORED_WORDS &&
    newer.size == ANCHORED_WORDS &&
    older[ANCHORED_KIND] == newer[ANCHORED_KIND] &&
    older[ANCHORED_SETTLED] == newer[ANCHORED_SETTLED] &&
    older[ANCHORED_FLAGS] and newer[ANCHORED_FLAGS].inv() == 0
  if (replaces) newer else null
}

/**
 * A scroll state's fields, settled ones included: each report has only the fields that changed, so the newer value of a field
 * replaces the older one, and a field that only the older report has is kept.
 */
internal val ScrollStateFields = EventReportMerge { older, newer ->
  val said = newer.map(ScrollStateWords::kindOf)
  older.filter { ScrollStateWords.kindOf(it) !in said }.toIntArray() + newer
}

/**
 * The words that acknowledge the commands of [report], after [prefix]: the sequence number times 4, plus 0 when it ran, 1 when
 * it failed, 2 when it was cancelled. Null when it acknowledges none.
 */
internal fun acknowledgements(report: RemoteReport, vararg prefix: Int): IntArray? {
  val words = report.done.keys.map { it * 4 } + report.failed.keys.map { it * 4 + 1 } + report.cancelled.map { it * 4 + 2 }
  return if (words.isEmpty()) null else prefix + words
}
