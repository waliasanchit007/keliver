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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.StartOffset
import dev.keliver.compose.animation.core.StartOffsetType
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.dp

// MS4-05c (KNOWN_BUGS U73): Google's InfiniteProgressIndicator as a same-source pair. The native copy differs only in its imports.

@Composable
private fun Dot(scale: State<Float>) {
  Box(
    Modifier.padding(5.dp)
      .size(20.dp)
      .graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
      }
      .background(Color.Gray, shape = CircleShape),
  )
}

/** Three dots from ONE infinite transition, the 2nd and 3rd with a start offset ([fastForward]: FastForward, else Delay). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun StaggeredDots(fastForward: Boolean) {
  val kind = if (fastForward) StartOffsetType.FastForward else StartOffsetType.Delay
  val infiniteTransition = rememberInfiniteTransition()
  val scale1 = infiniteTransition.animateFloat(0.2f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse))
  val scale2 = infiniteTransition.animateFloat(0.2f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse, initialStartOffset = StartOffset(150, kind)))
  val scale3 = infiniteTransition.animateFloat(0.2f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse, initialStartOffset = StartOffset(300, kind)))
  Row {
    Dot(scale1)
    Dot(scale2)
    Dot(scale3)
  }
}
