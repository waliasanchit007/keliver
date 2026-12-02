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

package dev.keliver.compose.ui.graphics

import androidx.compose.runtime.Composable
import dev.keliver.calls.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.GraphicsLayerScope
import dev.keliver.calls.compose.ui.graphics.RecordingGraphicsLayerScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.core.compose.ExtraGraphicsLayerImpl
import dev.keliver.compose.internal.BlockRecording
import dev.keliver.compose.internal.ModifierRecordedElement
import dev.keliver.compose.internal.rememberRecordedBlock
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.hostDrawsRecordings

/**
 * MS4-22 (G3): Compose's `Modifier.graphicsLayer { … }`, written against the guest's recorded
 * `GraphicsLayerScope`: the setters run in the guest and the host applies them to its real layer.
 * A read of `density` or `fontScale` is an error stub (the host's, until the size report carries them).
 *
 * Unlike `drawBehind`, the first recording is made at once, at the size zero, and applies until the
 * host reports the real size: a layer that starts at `alpha = 0f` must not flash at full opacity for a
 * round trip. A block that uses `size` is recorded again at the real size.
 */
@Composable
public fun Modifier.graphicsLayer(block: GraphicsLayerScope.() -> Unit): Modifier {
  val hosted = hostDrawsRecordings("Modifier.graphicsLayer")
  val recorded = rememberRecordedBlock(recordAtZero = true) { w, h ->
    val scope = RecordingGraphicsLayerScope(CommandStack(Size(w, h)))
    scope.block()
    BlockRecording(scope.recorded.toString(), scope.stack.sizeRead)
  }
  if (!hosted) return this
  return then(ModifierRecordedElement(recorded) { json, handle -> ExtraGraphicsLayerImpl(block = json, onSize = handle) })
}
