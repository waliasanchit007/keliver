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
package dev.keliver.compose.core.composeui.clickmodifiers.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.gestures.AnchoredDraggableDefaults
import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.gestures.DraggableAnchors
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.anchoredDraggable
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.gestures.scrollable
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.interaction.collectIsDraggedAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.compose.ui.unit.dp

/** What [GestureSourcesPanel] shows, top to bottom: each is a box's test tag, and the tag and `state` that of its text. */
val GestureSources = listOf("draggable", "anchored", "anchoredReversed", "anchoredFling", "anchoredReversedFling", "scrollable", "scrollableOverscroll")

/** Every gesture modifier that takes an `interactionSource`: the guest copy differs from the native one in its imports only. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun GestureSourcesPanel() {
  Column {
    for (name in GestureSources) GestureSource(name)
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
private fun GestureSource(name: String) {
  val source = remember { MutableInteractionSource() }
  val dragged by source.collectIsDraggedAsState()
  val anchored = remember { AnchoredDraggableState(initialValue = 0) }
  SideEffect {
    anchored.updateAnchors(
      DraggableAnchors {
        0 at 0f
        1 at 160f
      },
    )
  }
  val fling = AnchoredDraggableDefaults.flingBehavior(anchored, positionalThreshold = { it * 0.25f })
  val scroll = rememberScrollState()
  val gesture = when (name) {
    "draggable" -> Modifier.draggable(rememberDraggableState { }, Orientation.Horizontal, interactionSource = source)
    "anchored" -> Modifier.anchoredDraggable(anchored, Orientation.Horizontal, interactionSource = source)
    "anchoredReversed" -> Modifier.anchoredDraggable(anchored, true, Orientation.Horizontal, interactionSource = source)
    "anchoredFling" -> Modifier.anchoredDraggable(anchored, Orientation.Horizontal, interactionSource = source, flingBehavior = fling)
    "anchoredReversedFling" -> Modifier.anchoredDraggable(anchored, true, Orientation.Horizontal, interactionSource = source, flingBehavior = fling)
    "scrollable" -> Modifier.scrollable(scroll, Orientation.Horizontal, interactionSource = source)
    else -> Modifier.scrollable(scroll, Orientation.Horizontal, overscrollEffect = null, interactionSource = source)
  }
  Box(Modifier.size(200.dp, 40.dp).background(Color.LightGray).testTag(name).then(gesture)) {
    Text("$dragged", Modifier.testTag("$name state"))
  }
}
