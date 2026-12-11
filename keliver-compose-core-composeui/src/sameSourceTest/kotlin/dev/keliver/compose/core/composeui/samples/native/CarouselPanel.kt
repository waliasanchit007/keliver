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
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.CarouselState
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val ItemColors = listOf(0xFFCC6633, 0xFF33AA66, 0xFF3366CC, 0xFFAA33AA, 0xFFCCAA33, 0xFF33AAAA, 0xFF996633, 0xFF669933)

/** The native twin of the guest's `CarouselPanel` (MS4-50b): the same screen written against Compose itself. */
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
      0 -> Box(
        Modifier.height(160.dp)
          .maskClip(RoundedCornerShape(16.dp))
          .let { if (i == 0) it.maskBorder(BorderStroke(2.dp, Color(0xFF000000)), RoundedCornerShape(16.dp)) else it }
          .background(color)
          .then(tap),
        contentAlignment = Alignment.Center,
      ) { Text("Item $i") }
      1 -> Box(Modifier.height(160.dp).padding(8.dp).maskClip(RoundedCornerShape(16.dp)).background(color).then(tap), contentAlignment = Alignment.Center) { Text("Item $i") }
      2 -> Box(Modifier.height(160.dp).background(Color(0xFFDDDDDD)).maskClip(RoundedCornerShape(24.dp)).padding(12.dp).background(color).then(tap), contentAlignment = Alignment.Center) { Text("Item $i") }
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
