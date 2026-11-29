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

package dev.keliver.compose.ui.draw

import androidx.compose.runtime.Composable
import dev.keliver.calls.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.drawscope.ContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.core.compose.ExtraDrawBehindImpl
import dev.keliver.compose.core.compose.ExtraDrawWithContentImpl
import dev.keliver.compose.internal.ModifierRecordedElement
import dev.keliver.compose.internal.rememberRecordedBlock
import dev.keliver.compose.ui.Modifier

/*
 * MS4-22 (G3): Compose's `Modifier.drawBehind` and `drawWithContent`, written against the guest's
 * generated `DrawScope` (the recorded scope, in keliver-compose-calls). The block runs in the guest,
 * recording each call; the recording crosses as JSON text and the host replays it on Compose's own
 * scope. `size` is the host's laid-out size in pixels, reported after layout: the block is recorded
 * again when the host reports a new size and whenever state it reads changes.
 *
 * Like the rest of the core group's extras, these are composable functions (the block's size is
 * composition state), so they are written inside a composable, as Compose code writes them.
 */

/** Draws behind this element's content; nothing is drawn until the guest has recorded at the host's real size. */
@Composable
public fun Modifier.drawBehind(onDraw: DrawScope.() -> Unit): Modifier {
  val block = rememberRecordedBlock(recordAtZero = false) { w, h ->
    RecordingDrawScope(hostSize = Size(w, h)).also(onDraw).recorded.toString()
  }
  return then(ModifierRecordedElement(block) { json, handle -> ExtraDrawBehindImpl(block = json, onSize = handle) })
}

/**
 * Draws this element's content wherever [onDraw] calls `drawContent()`. Until the guest has recorded at
 * the host's real size the host draws the content alone.
 */
@Composable
public fun Modifier.drawWithContent(onDraw: ContentDrawScope.() -> Unit): Modifier {
  val block = rememberRecordedBlock(recordAtZero = false) { w, h ->
    RecordingContentDrawScope(hostSize = Size(w, h)).also(onDraw).recorded.toString()
  }
  return then(ModifierRecordedElement(block) { json, handle -> ExtraDrawWithContentImpl(block = json, onSize = handle) })
}
