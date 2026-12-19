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
package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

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
