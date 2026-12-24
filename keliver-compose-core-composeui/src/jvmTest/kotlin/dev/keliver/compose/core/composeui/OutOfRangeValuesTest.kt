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
package dev.keliver.compose.core.composeui

import androidx.compose.animation.core.VectorConverter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.FlowRow
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.aspectRatio
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.RangeSlider
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** Numbers out of range, which a bundle can send: the host clamps or ignores them, and never throws. */
@OptIn(ExperimentalTestApi::class)
class OutOfRangeValuesTest {
  private val cases: List<Pair<String, @Composable () -> Unit>> = listOf(
    "a corner over 100 percent" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape(150))) },
    "a negative corner percent" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape(-5))) },
    "a negative corner size" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape((-4).dp))) },
    "a negative padding" to { Box(Modifier.padding((-4).dp).size(40.dp)) },
    "a NaN padding" to { Box(Modifier.padding(Float.NaN.dp).size(40.dp)) },
    "a negative content padding" to { LazyColumn(contentPadding = PaddingValues((-4).dp)) { item { Text("a") } } },
    "no items in a flow row" to { FlowRow(maxItemsInEachRow = 0) { Text("a") } },
    "a zero weight" to { Row { Box(Modifier.weight(0f).size(4.dp)) } },
    "a negative weight" to { Row { Box(Modifier.weight(-1f).size(4.dp)) } },
    // NaN and infinity as a plain Float do not cross the wire: the guest's encoder refuses them.
    "a zero aspect ratio" to { Box(Modifier.aspectRatio(0f)) },
    "a huge fraction" to { Box(Modifier.fillMaxWidth(1e30f).height(4.dp)) },
    "a negative size" to { Box(Modifier.size((-4).dp)) },
    "a NaN size" to { Box(Modifier.width(Float.NaN.dp).height(4.dp)) },
    "a huge size" to { Box(Modifier.size(1e30f.dp)) },
    "a negative border" to { Box(Modifier.size(40.dp).border((-1).dp, Color.Red)) },
    "a negative spacing" to { Column(verticalArrangement = Arrangement.spacedBy((-100).dp)) { Text("a") } },
    "zero maxLines" to { Text("a", maxLines = 0) },
    "negative minLines" to { Text("a", minLines = -1) },
    "minLines over maxLines" to { Text("a", minLines = 3, maxLines = 1) },
    "negative steps" to { Slider(value = 0.5f, onValueChange = {}, steps = -1) },
    "a reversed slider range" to { Slider(value = 0.5f, onValueChange = {}, valueRange = 1f..0f) },
    "an empty slider range" to { Slider(value = 0.5f, onValueChange = {}, valueRange = 1f..1f, steps = 3) },
    "a reversed range slider" to { RangeSlider(value = 0.8f..0.2f, onValueChange = {}) },
    "a negative line height" to { Text("a", lineHeight = (-4).sp) },
    "a negative font size" to { Text("a", fontSize = (-4).sp) },
    "a NaN font size" to { Text("a", fontSize = Float.NaN.sp) },
    "a gradient of one colour" to { Box(Modifier.size(40.dp).background(Brush.linearGradient(listOf(Color.Red)))) },
    "a gradient of no colour" to { Box(Modifier.size(40.dp).background(Brush.linearGradient(emptyList()))) },
    "a negative gradient radius" to {
      Box(Modifier.size(40.dp).background(Brush.radialGradient(listOf(Color.Red, Color.Blue), radius = -1f)))
    },
    "a zero gradient radius" to {
      Box(Modifier.size(40.dp).background(Brush.radialGradient(listOf(Color.Red, Color.Blue), radius = 0f)))
    },
    // A negative line height in a `TextStyle`, a ratio out of range and `repeatable(0)` are refused by the guest's own classes,
    // as by Compose's; the host's decoder builds the same classes, so it draws the harmless value.
    "a spring of negative numbers" to { Animated(spring(dampingRatio = -1f, stiffness = -1f)) },
    "a tween of negative times" to { Animated(tween(durationMillis = -5, delayMillis = -5)) },
    "a negative first item" to { LazyColumn(state = rememberLazyListState(-1, -1)) { item { Text("a") } } },
    "a page offset out of range" to {
      HorizontalPager(rememberPagerState(initialPage = -1, initialPageOffsetFraction = 2f) { 2 }, Modifier.size(40.dp)) { Text("a") }
    },
  )

  @Composable
  private fun Animated(spec: AnimationSpec<Float>) {
    var target by remember { mutableFloatStateOf(0.5f) }
    LaunchedEffect(Unit) { target = 1f }
    val value by animateFloatAsState(target, spec)
    Text("a", Modifier.alpha(value))
  }

  /** A repeat of fewer than one iteration, which only a newer guest can send: Compose refuses it when it starts to run. */
  @Test fun aRepeatOfNoIterationsRuns() {
    for (iterations in listOf(0, -1)) {
      val wire = AnimationSpecWire(Json.parseToJsonElement("""{"repeat":[$iterations,{"snap":0},0,0,0]}"""))
      composeSpec<Float>(wire) { null }.vectorize(Float.VectorConverter)
    }
  }

  @Test fun noNumberThrowsInTheHost() {
    val thrown = mutableListOf<String>()
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.sink = {}
    try {
      for ((name, content) in cases) {
        try {
          runComposeUiTest {
            val host = guestOnHost { content() }
            try {
              setContent { MaterialTheme { host.root.Render(null) } }
              repeat(3) {
                waitForIdle()
                host.pump()
              }
              waitForIdle()
            } finally {
              host.close()
            }
          }
        } catch (e: Throwable) {
          thrown += "$name: ${e::class.simpleName}: ${e.message?.take(100)}"
        }
      }
    } finally {
      GeneratedMismatches.sink = sink
      GeneratedMismatches.reset()
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} of ${cases.size} throw:\n" + thrown.joinToString("\n"))
  }
}
