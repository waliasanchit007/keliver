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
package dev.keliver.compose.core.composeui.sliderrange.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.RangeSlider
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17c: a slider with `valueRange = 0f..100f` and four steps, and a range slider over the same range. [onEvent]
 * reports each change (`"slider:50.0"`, `"range:20.0..60.0"`).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SliderRangePanel(onEvent: (String) -> Unit) {
  var slider by remember { mutableStateOf(40f) }
  var range by remember { mutableStateOf(25f..75f) }
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
    Slider(
      value = slider,
      onValueChange = {
        slider = it
        onEvent("slider:$it")
      },
      modifier = Modifier.fillMaxWidth(),
      valueRange = 0f..100f,
      steps = 3,
      onValueChangeFinished = { onEvent("slider-finished") },
    )
    RangeSlider(
      value = range,
      onValueChange = {
        range = it
        onEvent("range:${it.start}..${it.endInclusive}")
      },
      modifier = Modifier.fillMaxWidth(),
      valueRange = 0f..100f,
      steps = 3,
    )
  }
}
