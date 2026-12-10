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
import androidx.compose.runtime.rememberCoroutineScope
import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.carousel.CarouselItemScope
import dev.keliver.compose.material3.carousel.CarouselState
import dev.keliver.compose.material3.carousel.HorizontalCenteredHeroCarousel
import dev.keliver.compose.material3.carousel.HorizontalMultiBrowseCarousel
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val ItemColors = listOf(0xFFCC6633, 0xFF33AA66, 0xFF3366CC, 0xFFAA33AA, 0xFFCCAA33, 0xFF33AAAA, 0xFF996633, 0xFF669933)

/**
 * MS4-50b: a carousel of [ITEMS] items on its state. Every item is clipped by the scope's own `maskClip` (and the first draws a
 * `maskBorder`) and a tap on any item sends `scrollToItem(3)` to the host's state. [kind] picks the carousel: 0 multi-browse,
 * 1 uncontained, 2 centered hero. [onState] hands the state out, so a test can read its observed fields.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CarouselPanel(kind: Int, variant: Int = 0, onState: (CarouselState) -> Unit = {}) {
  val state = rememberCarouselState { ITEMS }
  onState(state)
  val scope = rememberCoroutineScope()
  val item: @Composable CarouselItemScope.(Int) -> Unit = { i ->
    val color = Color(ItemColors[i % ItemColors.size])
    val tap = Modifier.clickable { scope.launch { state.scrollToItem(3) } }
    when (variant) {
      // The mask comes right after the height (order changes nothing here).
      0 -> Box(
        Modifier.height(160.dp)
          .maskClip(RoundedCornerShape(16.dp))
          .let { if (i == 0) it.maskBorder(BorderStroke(2.dp, Color(0xFF000000)), RoundedCornerShape(16.dp)) else it }
          .background(color)
          .then(tap),
        contentAlignment = Alignment.Center,
      ) { Text("Item $i") }
      // Order (MS4-50b M2): the mask AFTER a padding clips the padded box only.
      1 -> Box(Modifier.height(160.dp).padding(8.dp).maskClip(RoundedCornerShape(16.dp)).background(color).then(tap), contentAlignment = Alignment.Center) { Text("Item $i") }
      // Order: a background BEFORE the mask is not clipped by it.
      2 -> Box(Modifier.height(160.dp).background(Color(0xFFDDDDDD)).maskClip(RoundedCornerShape(24.dp)).padding(12.dp).background(color).then(tap), contentAlignment = Alignment.Center) { Text("Item $i") }
      // Nested (MS4-50b M1): the mask is on a widget inside the item, and finds the item's scope.
      else -> Box(Modifier.height(160.dp).then(tap), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().maskClip(RoundedCornerShape(16.dp)).background(color), contentAlignment = Alignment.Center) { Text("Item $i") }
      }
    }
  }
  Box(Modifier.fillMaxSize()) {
    when (kind) {
      0 -> HorizontalMultiBrowseCarousel(state, preferredItemWidth = 140.dp, modifier = Modifier.height(160.dp), itemSpacing = 8.dp, content = item)
      1 -> HorizontalUncontainedCarousel(state, itemWidth = 140.dp, modifier = Modifier.height(160.dp), itemSpacing = 8.dp, content = item)
      else -> HorizontalCenteredHeroCarousel(state, modifier = Modifier.height(160.dp), itemSpacing = 8.dp, content = item)
    }
  }
}

const val ITEMS = 8
