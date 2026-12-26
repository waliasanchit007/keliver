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

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VectorizedAnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.InfiniteRepeatableSpec
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.snap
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
import dev.keliver.compose.foundation.layout.paddingFrom
import dev.keliver.compose.foundation.layout.paddingFromBaseline
import dev.keliver.compose.foundation.layout.requiredSize
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.grid.items
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.PageSize
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.PrimaryTabRow
import dev.keliver.compose.material3.RangeSlider
import dev.keliver.compose.material3.SecondaryTabRow
import dev.keliver.compose.material3.Slider
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TimePicker
import dev.keliver.compose.material3.rememberTimePickerState
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.layout.FirstBaseline
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Numbers out of range, which a bundle can send: the host clamps or ignores them, and never throws. */
private const val DAY = 86_400_000L

@OptIn(ExperimentalTestApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
class OutOfRangeValuesTest {
  private val cases: List<Pair<String, @Composable () -> Unit>> = listOf(
    "a corner over 100 percent" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape(150))) },
    "a negative corner percent" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape(-5))) },
    "a negative corner size" to { Box(Modifier.size(40.dp).background(Color.Red, RoundedCornerShape((-4).dp))) },
    "a negative padding" to { Box(Modifier.padding((-4).dp).size(40.dp)) },
    "a NaN padding" to { Box(Modifier.padding(Float.NaN.dp).size(40.dp)) },
    "a negative distance from a baseline" to { Text("a", Modifier.paddingFromBaseline(top = (-4).dp)) },
    "a negative sp distance from a baseline" to { Text("a", Modifier.paddingFromBaseline(top = (-4).sp)) },
    "an em distance from a baseline" to { Text("a", Modifier.paddingFrom(FirstBaseline, before = 2.em, after = 1.em)) },
    "a NaN sp distance from a baseline" to { Text("a", Modifier.paddingFromBaseline(top = Float.NaN.sp)) },
    "a huge distance from a baseline in a scroll" to {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("a", Modifier.paddingFromBaseline(top = 1e30f.dp, bottom = 1e30f.dp))
        Text("a", Modifier.paddingFromBaseline(top = 1e30f.sp, bottom = 1e30f.sp))
      }
    },
    "a huge negative sp distance from a baseline in a scroll" to {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("a", Modifier.paddingFromBaseline(top = (-1e30f).sp, bottom = (-1e30f).sp))
      }
    },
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
    "a range slider above its range" to { RangeSlider(value = 5f..6f, onValueChange = {}) },
    "a range slider below its range" to { RangeSlider(value = -6f..-5f, onValueChange = {}) },
    // A date out of range and a range that ends before it starts are refused by the guest's factories, as by Compose's
    // (`WindowsAndDatesTest`); what another guest could send is in [aDateRangeWireWithABadEndIsMade] and in that test.
    "a time out of range" to { TimePicker(state = rememberTimePickerState(initialHour = 99, initialMinute = -1)) },
    "a huge required size" to { Box(Modifier.requiredSize(1e30f.dp)) },
    "a huge height in a scroll" to { Column(Modifier.verticalScroll(rememberScrollState())) { Box(Modifier.height(1e30f.dp).width(4.dp)) } },
    "a negative tab index" to { PrimaryTabRow(selectedTabIndex = -1) { twoTabs() } },
    "a tab index past the last tab" to { PrimaryTabRow(selectedTabIndex = 5) { twoTabs() } },
    "a secondary tab index past the last tab" to { SecondaryTabRow(selectedTabIndex = 5) { twoTabs() } },
    "a negative secondary tab index" to { SecondaryTabRow(selectedTabIndex = -1) { twoTabs() } },
    "a tab row with no tabs" to { PrimaryTabRow(selectedTabIndex = 0) {} },
    "a tab index past a row with a Box" to {
      PrimaryTabRow(selectedTabIndex = 5) {
        twoTabs()
        Box(Modifier.size(8.dp))
      }
    },
    "a tab index past a row with a Box that has content" to { PrimaryTabRow(selectedTabIndex = 5) { Box { Text("a") } } },
    "a tab index past a row with a Row" to { SecondaryTabRow(selectedTabIndex = 5) { Row { Text("a") } } },
    "a tab index past a row with a Column" to { PrimaryTabRow(selectedTabIndex = 5) { Column { Text("a") } } },
    "a tab index past a row with a Surface" to {
      SecondaryTabRow(selectedTabIndex = 5) {
        twoTabs()
        Surface { Text("c") }
      }
    },
    "a tab index past a row with a clickable Surface" to { PrimaryTabRow(selectedTabIndex = 5) { Surface(onClick = {}) { Text("a") } } },
    "a grid of a huge number of cells" to {
      LazyVerticalGrid(GridCells.Fixed(Int.MAX_VALUE), Modifier.size(100.dp)) { items(listOf(1, 2)) { Text("$it") } }
    },
    "a staggered grid of a huge number of lanes" to {
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(Int.MAX_VALUE), Modifier.size(100.dp)) { items(2) { Text("$it") } }
    },
    "a grid of tiny cells" to {
      LazyVerticalGrid(GridCells.Adaptive(1e-30f.dp), Modifier.size(100.dp)) { items(listOf(1, 2)) { Text("$it") } }
    },
    "a grid of tiny fixed cells" to {
      LazyVerticalGrid(GridCells.FixedSize(1e-30f.dp), Modifier.size(100.dp)) { items(listOf(1, 2)) { Text("$it") } }
    },
    "huge steps" to { Slider(value = 0.5f, onValueChange = {}, steps = Int.MAX_VALUE) },
    "huge steps of a range slider" to { RangeSlider(value = 0.2f..0.8f, onValueChange = {}, steps = Int.MAX_VALUE - 2) },
    "huge minLines" to { Text("a", minLines = Int.MAX_VALUE) },
    "a flow row of a huge count" to { FlowRow(maxItemsInEachRow = Int.MAX_VALUE, maxLines = Int.MAX_VALUE) { Text("a") } },
    "a pager of a huge count" to { HorizontalPager(rememberPagerState { Int.MAX_VALUE }, Modifier.size(40.dp)) { Text("a") } },
    "a pager at its huge end" to {
      HorizontalPager(rememberPagerState(initialPage = Int.MAX_VALUE) { Int.MAX_VALUE }, Modifier.size(40.dp)) { Text("a") }
    },
    "a pager of pages of no size" to {
      HorizontalPager(rememberPagerState { Int.MAX_VALUE }, Modifier.size(40.dp), pageSize = PageSize.Fixed(0.dp)) { Text("a") }
    },
    "a pager of pages of a negative size" to {
      HorizontalPager(rememberPagerState { Int.MAX_VALUE }, Modifier.size(40.dp), pageSize = PageSize.Fixed((-4).dp)) { Text("a") }
    },
    "duplicate lazy keys" to { LazyColumn { items(listOf(1, 1, 2), key = { it }) { Text("$it") } } },
    "duplicate lazy grid keys" to {
      LazyVerticalGrid(GridCells.Fixed(2), Modifier.size(100.dp)) { items(listOf(1, 1, 2), key = { it }) { Text("$it") } }
    },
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

  /** A range slider state has no widget today, so its factory is called directly: a command on it must not throw. */
  @Test fun aRangeSliderStateOutsideItsRangeTakesCommands() {
    val thrown = mutableListOf<String>()
    for ((from, to) in listOf(-6f to -5f, 5f to 6f, 0.8f to 0.2f)) {
      try {
        runComposeUiTest {
          val init = JsonObject(mapOf("activeRangeStart" to JsonPrimitive(from), "activeRangeEnd" to JsonPrimitive(to)))
          var state: androidx.compose.material3.RangeSliderState? = null
          setContent {
            state = GeneratedRemoteObjects.hostRangeSliderState(RemoteObjectWire("r", 11, init, emptyList(), emptyList())) {}
          }
          waitForIdle()
          runOnIdle {
            state!!.activeRangeStart = 0.5f
            state!!.activeRangeEnd = 0.5f
          }
        }
      } catch (e: Throwable) {
        thrown += "$from..$to: ${e::class.simpleName}: ${e.message?.take(100)}"
      }
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

  /** The date range factory with what a guest of another version could send: an end with no start, or before it. */
  @Test fun aDateRangeWireWithABadEndIsMade() {
    val thrown = mutableListOf<String>()
    for ((name, init) in listOf(
      "an end and no start" to mapOf("initialSelectedEndDateMillis" to JsonPrimitive(DAY)),
      "an unreadable start" to mapOf("initialSelectedStartDateMillis" to JsonPrimitive(Long.MIN_VALUE), "initialSelectedEndDateMillis" to JsonPrimitive(DAY)),
      "an end before the start" to mapOf("initialSelectedStartDateMillis" to JsonPrimitive(DAY * 10), "initialSelectedEndDateMillis" to JsonPrimitive(DAY)),
    )) {
      try {
        runComposeUiTest {
          var state: Any? = null
          setContent {
            MaterialTheme {
              state = dev.keliver.compose.material3pickers.composeui.GeneratedRemoteObjects.hostDateRangePickerState(
                RemoteObjectWire("d", 2, JsonObject(init), emptyList(), emptyList()),
              ) {}
              androidx.compose.material3.DateRangePicker(state = state as androidx.compose.material3.DateRangePickerState)
            }
          }
          waitForIdle()
          assertTrue(state != null)
        }
      } catch (e: Throwable) {
        thrown += "$name: ${e::class.simpleName}: ${e.message?.take(100)}"
      }
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

  private val twoTabs: @Composable () -> Unit = {
    Tab(selected = true, onClick = {}) { Text("a") }
    Tab(selected = false, onClick = {}) { Text("b") }
  }

  @Composable
  private fun Repeating(spec: InfiniteRepeatableSpec<Float>) {
    val value by rememberInfiniteTransition().animateFloat(0f, 1f, spec)
    Text("a", Modifier.alpha(value))
  }

  /** A repeat of zero length divides by zero in Compose when its second frame is read: the host holds the value. */
  @Test fun anInfiniteRepeatOfNoLengthRunsItsFrames() {
    val thrown = mutableListOf<String>()
    val specs: List<Pair<String, InfiniteRepeatableSpec<Float>>> = listOf(
      "a tween of no time" to infiniteRepeatable(tween(0)),
      "a snap" to infiniteRepeatable(snap()),
      "a reversed tween of no time" to infiniteRepeatable(tween(0), RepeatMode.Reverse),
    )
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.sink = {}
    try {
      for ((name, spec) in specs) {
        try {
          runComposeUiTest {
            mainClock.autoAdvance = false
            val host = guestOnHost { Repeating(spec) }
            try {
              setContent { MaterialTheme { host.root.Render(null) } }
              repeat(10) {
                mainClock.advanceTimeByFrame()
                host.pump()
              }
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
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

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
      // A tween with a length: a repeat of none ends at once before its iterations are looked at.
      val wire = AnimationSpecWire(Json.parseToJsonElement("""{"repeat":[$iterations,{"tween":[100,0,"linear"]},0,0,0]}"""))
      val spec = composeSpec<Float>(wire) { null }.vectorize(Float.VectorConverter)
      runFrames(spec)
    }
  }

  private fun runFrames(spec: VectorizedAnimationSpec<AnimationVector1D>) {
    val zero = AnimationVector1D(0f)
    for (frame in 0L..2L) spec.getValueFromNanos(frame * 16_000_000L, zero, AnimationVector1D(1f), zero)
  }

  /** A repeat whose inner animation has no length, finite or infinite: Compose divides by it. */
  @Test fun aRepeatOfNoLengthRunsItsFrames() {
    val thrown = mutableListOf<String>()
    for ((name, json) in listOf(
      "repeat of a snap" to """{"repeat":[2,{"snap":0},0,0,0]}""",
      "repeat of a tween of no time" to """{"repeat":[2,{"tween":[0,0,"linear"]},0,0,0]}""",
      "infinite snap" to """{"infinite":[{"snap":0},0,0,0]}""",
      "infinite tween of no time" to """{"infinite":[{"tween":[0,0,"linear"]},0,0,0]}""",
    )) {
      try {
        runFrames(composeSpec<Float>(AnimationSpecWire(Json.parseToJsonElement(json))) { null }.vectorize(Float.VectorConverter))
      } catch (e: Throwable) {
        thrown += "$name: ${e::class.simpleName}: ${e.message?.take(100)}"
      }
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

  /** The smallest cell is still a pixel on a screen of low density (0.75 is Android's `ldpi`). */
  @Test fun aGridOfTinyCellsIsDrawnAtALowDensity() {
    val thrown = mutableListOf<String>()
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.sink = {}
    try {
      for ((name, content) in cases.filter { "tiny" in it.first }) {
        try {
          runComposeUiTest {
            val host = guestOnHost { content() }
            try {
              setContent {
                CompositionLocalProvider(LocalDensity provides Density(0.75f)) { MaterialTheme { host.root.Render(null) } }
              }
              waitForIdle()
              host.pump()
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
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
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
