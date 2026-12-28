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
package dev.keliver.material.composeui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.material.modifier.Alpha
import dev.keliver.material.modifier.AnimateContentSize
import dev.keliver.material.modifier.AspectRatio
import dev.keliver.material.modifier.Background
import dev.keliver.material.modifier.Blur
import dev.keliver.material.modifier.Border
import dev.keliver.material.modifier.CornerRadius
import dev.keliver.material.modifier.CornerRadiusEach
import dev.keliver.material.modifier.FillMaxHeight
import dev.keliver.material.modifier.FillMaxSize
import dev.keliver.material.modifier.FillWidth
import dev.keliver.material.modifier.GradientBackground
import dev.keliver.material.modifier.Offset
import dev.keliver.material.modifier.Padding
import dev.keliver.material.modifier.PaddingEach
import dev.keliver.material.modifier.Rotate
import dev.keliver.material.modifier.Scale
import dev.keliver.material.modifier.SelectionTag
import dev.keliver.material.modifier.Shadow
import dev.keliver.material.modifier.Size

/**
 * Translates a widget's keliver [RedwoodModifier] chain into a real Compose
 * [Modifier], applied in the order the guest declared — the keliver answer to
 * native `Modifier.background().clip().border().padding()`. Every keliver-material
 * widget renderer calls `incoming.applyKeliverVisuals(modifier)`.
 *
 * Corner radius is pre-scanned so `shadow`/`border`/`clip` share one rounded
 * shape regardless of chain order (matches how a dev reasons about a rounded
 * card with a shadow + border).
 */
public fun Modifier.applyKeliverVisuals(keliver: RedwoodModifier): Modifier {
  var radiusDp = 0
  keliver.forEachUnscoped { if (it is CornerRadius) radiusDp = it.radiusDp }
  val shape = RoundedCornerShape(radiusDp.guestDistance)

  var m = this
  keliver.forEachUnscoped { element ->
    m = when (element) {
      is Shadow -> m.shadow(element.elevationDp.dp, shape, clip = false)
      is CornerRadius -> m.clip(shape)
      is Background -> m.background(Color(element.colorArgb), shape)
      is GradientBackground -> m.background(
        Brush.verticalGradient(listOf(Color(element.startArgb), Color(element.endArgb))),
        shape,
      )
      is Border -> m.border(element.widthDp.guestDistance, Color(element.colorArgb), shape)
      is CornerRadiusEach -> m.clip(
        RoundedCornerShape(
          element.topStartDp.guestDistance,
          element.topEndDp.guestDistance,
          element.bottomEndDp.guestDistance,
          element.bottomStartDp.guestDistance,
        ),
      )
      is Size -> {
        var s = m
        if (element.widthDp > 0) s = s.width(element.widthDp.guestSize)
        if (element.heightDp > 0) s = s.height(element.heightDp.guestSize)
        s
      }
      is FillWidth -> m.fillMaxWidth()
      is FillMaxHeight -> m.fillMaxHeight()
      is FillMaxSize -> m.fillMaxSize()
      // Compose refuses a ratio that is not above 0; such a ratio is left out.
      is AspectRatio -> if (element.ratio > 0f && element.ratio.isFinite()) m.aspectRatio(element.ratio) else m
      is Offset -> m.offset(element.xDp.dp, element.yDp.dp)
      is Rotate -> m.rotate(element.degrees.toFloat())
      is Scale -> m.scale(element.percent / 100f)
      is Blur -> m.blur(element.radiusDp.dp)
      is AnimateContentSize -> m.animateContentSize()
      is Alpha -> m.alpha(element.pct / 100f)
      // P3-11: editor-injected geometry reporter (never present on devices).
      is SelectionTag -> m.then(SelectionTagElement(element.handle))
      is Padding -> m.padding(element.allDp.guestDistance)
      is PaddingEach -> m.padding(
        element.startDp.guestDistance,
        element.topDp.guestDistance,
        element.endDp.guestDistance,
        element.bottomDp.guestDistance,
      )
      else -> m // Reuse + any modifier this host doesn't render: ignore.
    }
  }
  return m
}

/**
 * P3-11: reports this widget's bounds for [handle] as its own reporter, and
 * withdraws them when the widget leaves the composition, so a handle drawn by
 * several widgets (a component instance, a Repeat's rows) keeps every rect.
 */
private data class SelectionTagElement(val handle: Int) : ModifierNodeElement<SelectionTagNode>() {
  override fun create(): SelectionTagNode = SelectionTagNode(handle)
  override fun update(node: SelectionTagNode) {
    node.retag(handle)
  }
}

private class SelectionTagNode(private var handle: Int) :
  Modifier.Node(),
  GlobalPositionAwareModifierNode {
  override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
    // The full rect also off screen (boundsInRoot clips to what is visible, which is empty
    // below the fold), and the visible part separately: only that answers a click.
    val full = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
    SelectionRegistry.report(handle, this, full, coordinates.boundsInRoot())
  }

  override fun onDetach() {
    SelectionRegistry.remove(this)
  }

  fun retag(newHandle: Int) {
    if (newHandle != handle) {
      SelectionRegistry.remove(this)
      handle = newHandle
    }
  }
}
