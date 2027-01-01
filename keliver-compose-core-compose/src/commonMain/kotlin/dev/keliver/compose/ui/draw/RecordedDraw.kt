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
@file:OptIn(InternalCallApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.ui.draw

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.drawscope.ContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.calls.runtime.leaveOutFailedCommands
import dev.keliver.calls.runtime.recordFlat
import dev.keliver.calls.runtime.recordFlatContent
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.compose.ExtraDrawBehindImpl
import dev.keliver.compose.core.compose.ExtraDrawWithContentImpl
import dev.keliver.compose.internal.BlockRecording
import dev.keliver.compose.internal.ModifierRecordedElement
import dev.keliver.compose.internal.RecordedBlock
import dev.keliver.compose.internal.WaitsForSize
import dev.keliver.compose.internal.recordUnlessItNeedsASize
import dev.keliver.compose.internal.rememberRecordedBlock
import dev.keliver.compose.perframe.DrawingRun
import dev.keliver.compose.perframe.FlatRecording
import dev.keliver.compose.perframe.MovingDrawing
import dev.keliver.compose.perframe.perFrameDebugHost
import dev.keliver.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray

/*
 * MS4-22 (G3): Compose's `Modifier.drawBehind` and `drawWithContent`, written against the guest's
 * generated `DrawScope` (the recorded scope, in keliver-compose-calls). The block runs in the guest,
 * recording each call; the recording crosses as JSON text and the host replays it on Compose's own
 * scope. `size` is the host's laid-out size in pixels, reported after layout: the block is recorded
 * again when the host reports a new size and whenever state it reads changes. A block that never reads
 * `size` is sent at once, before any report; one that does is sent once the size is known.
 *
 * These are composable functions (the block's size is composition state), so they are written inside a
 * composable. That is a difference from Compose's plain-function modifiers, tracked before the 0.5.0
 * freeze: the plain-function design keeps the recording on the widget stub instead.
 *
 * A host that has not declared `keliver.recordedDraw@1` ([KeliverHostFeatures.RECORDED_DRAW_1]) does not
 * know the modifiers' tags (502 to 504): they are not sent, so nothing is drawn (`drawWithContent`: the
 * content alone), and the guest says so once.
 */

/**
 * Whether the host this composition is shown on declares the recorded draw modifiers; if it does not,
 * says so once (the host cannot: it never sees the modifier).
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun hostDrawsRecordings(what: String): Boolean {
  val declared = KeliverHostFeatures.RECORDED_DRAW_1 in LocalHostFeatures.current
  if (!declared) {
    remember(what) {
      println("keliver: `$what` needs the host feature ${KeliverHostFeatures.RECORDED_DRAW_1}, which this host has not declared; it is not sent, so it has no effect.")
    }
  }
  return declared
}

/** Whether the host moves the numbers of a recording that come from an animation (docs/MOVING_DRAWINGS.md). */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
private fun hostFollowsAnimations(): Boolean = KeliverHostFeatures.RECORDED_DRAW_2 in LocalHostFeatures.current

/** The block [block] at [size]: [json] runs it on the stack it is given and returns the commands, [flat] writes them down as numbers. */
private class BlockRun(
  private val size: Size,
  override val debug: Boolean,
  private val json: (CommandStack) -> JsonArray,
  private val flat: (CommandStack, FlatRecording) -> Unit,
) : DrawingRun {
  var sizeRead = false
    private set

  private inline fun <R> once(trial: Boolean, run: (CommandStack) -> R): R {
    // What this build leaves out of the drawing it leaves out of a trial run too, but for a whole command: then the drawing does not follow.
    val stack = CommandStack(size).leaveOutFailedCommands(debug)
    if (trial) stack.conversionFailure = { throw it }
    try {
      return run(stack)
    } finally {
      sizeRead = sizeRead || stack.sizeRead
    }
  }

  override fun still(): JsonArray = once(trial = false, json)
  override fun trial(): JsonArray = once(trial = true, json)
  override fun flat(into: FlatRecording) = once(trial = true) { flat(it, into) }

  // A drawing that reads its size is recorded at 0 x 0 first, only to learn that.
  override val ready: Boolean get() = !(sizeRead && size == Size.Zero)

  override fun needsSize() {
    sizeRead = true
  }
}

/** Asks for frames while [drawing] has work left. */
private class DrawingFrames(private val drawing: MovingDrawing, private val scope: CoroutineScope) {
  private var asked = false

  fun ask() {
    if (asked) return
    asked = true
    scope.launch {
      // [asked] is cleared in the frame itself: a recording made later in that frame can ask again.
      while (withFrameNanos { nanos -> drawing.frame(nanos).also { asked = it } }) Unit
    }
  }
}

/** How [onDraw], drawn at a place called [place] in messages, is recorded at each size. */
@Composable
private fun <S> recordedBlock(
  place: String,
  onDraw: S.() -> Unit,
  json: (CommandStack, S.() -> Unit) -> JsonArray,
  flat: (CommandStack, FlatRecording, S.() -> Unit) -> Unit,
): RecordedBlock {
  val debug = perFrameDebugHost()
  val moving = remember(place) { MovingDrawing(place) }
  val scope = rememberCoroutineScope()
  val frames = remember(moving, scope) { DrawingFrames(moving, scope) }
  val follows = hostFollowsAnimations()
  // Captured by the recording's lambda, so that another value records again.
  val references = moving.references()
  return rememberRecordedBlock(recordAtZero = false) { w, h ->
    val size = Size(w, h)
    val run = BlockRun(size, debug, { json(it, onDraw) }) { stack, into -> flat(stack, into, onDraw) }
    recordUnlessItNeedsASize(w, h, { run.sizeRead }) {
      val commands = if (follows) moving.record(listOf(onDraw, size, references), run, frames::ask) else moving.still(debug, run::still)
      BlockRecording(commands.toString(), run.sizeRead)
    } ?: WaitsForSize
  }
}

/** Draws behind this element's content; nothing is drawn until the guest has recorded at the host's real size. */
@Composable
public fun Modifier.drawBehind(onDraw: DrawScope.() -> Unit): Modifier = drawBehindAt("Modifier.drawBehind { … }", onDraw)

/** [drawBehind], called [place] in a message (`Canvas` is one too). */
@Composable
internal fun Modifier.drawBehindAt(place: String, onDraw: DrawScope.() -> Unit): Modifier {
  val hosted = hostDrawsRecordings("Modifier.drawBehind")
  val block = recordedBlock(place, onDraw, { stack, draw -> RecordingDrawScope(stack).apply(draw).recorded }) { stack, into, draw -> recordFlat(stack, into, draw) }
  if (!hosted) return this
  return then(ModifierRecordedElement(block) { json, handle -> ExtraDrawBehindImpl(block = json, onSize = handle) })
}

/**
 * Draws this element's content wherever [onDraw] calls `drawContent()`. Until the guest has recorded at
 * the host's real size the host draws the content alone.
 */
@Composable
public fun Modifier.drawWithContent(onDraw: ContentDrawScope.() -> Unit): Modifier {
  val hosted = hostDrawsRecordings("Modifier.drawWithContent")
  val block = recordedBlock("Modifier.drawWithContent { … }", onDraw, { stack, draw -> RecordingContentDrawScope(stack).apply(draw).recorded }) { stack, into, draw ->
    recordFlatContent(stack, into, draw)
  }
  if (!hosted) return this
  return then(ModifierRecordedElement(block) { json, handle -> ExtraDrawWithContentImpl(block = json, onSize = handle) })
}
