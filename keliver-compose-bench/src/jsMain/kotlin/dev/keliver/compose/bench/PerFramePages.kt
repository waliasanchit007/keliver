/*
 * Copyright (C) 2027 Keliver contributors.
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
@file:OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.gestures.DraggableAnchors
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.anchoredDraggable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.BlurEffect
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.platform.LocalDensity
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlin.math.abs
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/*
 * What the per-frame lambdas of a page cost the guest (docs/COMPOSE_GENERATOR_DESIGN.md §37.8): pages an app has, each written as an
 * app writes it.
 */

/** A `-still` page: its layers have the values they have at rest and follow nothing. */
private var still = false

/** Nine cards on one drag: each card's place, height, tilt and scale follow the drag's offset. */
@Composable
private fun Strip(cards: Int = 9) {
  val step = 170f * LocalDensity.current.density
  val drop = 14f * LocalDensity.current.density
  val state = remember {
    AnchoredDraggableState(
      0,
      DraggableAnchors {
        repeat(9) { i -> i at -i * step }
      },
    )
  }
  Box(Modifier.height(220.dp).anchoredDraggable(state, Orientation.Horizontal)) {
    repeat(cards) { index -> StripCard(state, index, step, drop) }
  }
}

@Composable
private fun StripCard(state: AnchoredDraggableState<Int>, index: Int, step: Float, drop: Float) {
  Box(
    Modifier
      .graphicsLayer {
        val slots = ((if (still) 0f else state.requireOffset()) / step + index).coerceIn(-1.6f, 1.6f)
        translationX = (if (still) 0f else state.requireOffset()) + index * step
        translationY = abs(slots) * drop
        rotationZ = slots * 4f
        scaleX = 1f - abs(slots) * 0.01f
        scaleY = 1f - abs(slots) * 0.01f
      }
      .size(160.dp)
      .background(Color(0xFF6750A4 + index)),
  )
}

/** Three pages on one drag: the page beside the middle one is fainter, smaller and moved towards it; two are blurred. */
@Composable
private fun Carousel() {
  val width = 320f * LocalDensity.current.density
  val state = remember {
    AnchoredDraggableState(
      1,
      DraggableAnchors {
        repeat(3) { i -> i at -i * width }
      },
    )
  }
  Box(Modifier.height(180.dp).anchoredDraggable(state, Orientation.Horizontal)) {
    repeat(3) { page ->
      Box(
        Modifier
          .graphicsLayer {
            val away = page + (if (still) -width else state.requireOffset()) / width
            val distance = abs(away).coerceIn(0f, 1f)
            alpha = 1f - 0.5f * distance
            scaleX = 1f - 0.15f * distance
            scaleY = 1f - 0.15f * distance
            translationX = away * width * 0.9f
            if (page != 1) renderEffect = BlurEffect(8f, 8f)
          }
          .size(160.dp)
          .background(Color(0xFF6750A4 + page)),
      )
    }
  }
}

/** A small bar that opens and closes: two sizes, nine fades, one layer with four setters, and a glance that repeats. */
@Composable
private fun Bar(open: Boolean) {
  val width by animateDpAsState(if (open) 300.dp else 120.dp, tween(400), label = "width")
  val height by animateDpAsState(if (open) 64.dp else 36.dp, tween(400), label = "height")
  Row(Modifier.width(width).height(height).background(Color(0xFF1D1B20))) {
    repeat(9) { i -> Faded(open, i) }
    val popped = animateFloatAsState(if (open) 1f else 0f, tween(300), label = "pop")
    Box(
      Modifier
        .graphicsLayer {
          val p = if (still) 1f else popped.value
          alpha = p
          scaleX = 0.8f + 0.2f * p
          scaleY = 0.8f + 0.2f * p
          translationY = (1f - p) * 12f
        }
        .size(20.dp),
    )
    val glance = rememberInfiniteTransition(label = "glance")
      .animateFloat(-1f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Restart), label = "glance")
    Box(Modifier.graphicsLayer { translationX = (if (still) 1f else glance.value) * 120f }.size(20.dp))
  }
}

@Composable
private fun Faded(open: Boolean, index: Int) {
  val a = animateFloatAsState(if (open) 1f else 0f, tween(200, delayMillis = index * 30), label = "fade")
  val layer = if (still) Modifier.graphicsLayer { alpha = if (open) 1f else 0f } else Modifier.graphicsLayer { alpha = a.value }
  Box(layer.size(12.dp).background(Color.White))
}

/**
 * The bar's fades in one function that runs again in every frame, because it shows [tick] (a countdown). With [listed] the animations
 * are in a list, which is a new one each time: so is each block that reads it.
 */
@Composable
private fun TickingBar(open: Boolean, tick: Int, listed: Boolean) {
  Row(Modifier.height(36.dp + (tick % 2).dp)) {
    if (listed) {
      val all = List(9) { i -> animateFloatAsState(if (open) 1f else 0f, tween(200, delayMillis = i * 30), label = "fade") }
      repeat(9) { i -> Box(Modifier.graphicsLayer { alpha = all[i].value }.size(12.dp).background(Color.White)) }
    } else {
      repeat(9) { i ->
        val a = animateFloatAsState(if (open) 1f else 0f, tween(200, delayMillis = i * 30), label = "fade")
        Box(Modifier.graphicsLayer { alpha = a.value }.size(12.dp).background(Color.White))
      }
    }
  }
}

/** One ordinary fade. */
@Composable
private fun Fade(open: Boolean) {
  val a = animateFloatAsState(if (open) 1f else 0f, label = "fade")
  val layer = if (still) Modifier.graphicsLayer { alpha = if (open) 1f else 0f } else Modifier.graphicsLayer { alpha = a.value }
  Box(layer.size(96.dp).background(Color.White))
}

/**
 * One page, one host call per command: [first] is what the host waits for, [frame] each later frame, [flip] the frame in which the
 * page's state changed. The page is `strip`, `card` (one card of it), `carousel`, `bar`,
 * `fade` or `none`; `<page>-still` is the same page with layers that follow nothing, so the difference between the two is what the
 * per-frame lambdas cost; with `+ask` something on it asks for every frame, as
 * a clock or a countdown does. Between two frames the host answers the size reports that the last batch asked for; [resize] is a frame
 * after the host laid every block out at another size, as it does in each frame of an animated size.
 */
internal class PerFramePagesRun(spec: String) {
  private val kind = spec.substringBefore('+')
  private val asks = spec.endsWith("+ask")
  private val ticks = mutableStateOf(0)
  private val dispatcher = ManualDispatcher()
  private val clock = BroadcastFrameClock()
  private var frameNanos = 0L
  private val errors = ArrayList<Throwable>()
  private val scope = CoroutineScope(dispatcher + clock + Job() + CoroutineExceptionHandler { _, t -> errors += t })
  private var bytes = 0
  private var lastBatch = ""
  private var runs = PerFrameProbeStats.totalCalls
  private var probes = PerFrameProbeStats.runs
  private val open = mutableStateOf(false)
  private val sized = LinkedHashSet<Pair<Int, Int>>()
  private var width = 200
  private val adapter = ProfileAdapter(
    json = Json,
    hostVersion = guestRedwoodVersion,
    widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    encoding = Encoding.KOTLINX,
    timeCalls = false,
    collectSizeHandles = true,
    sendChanges = { changes ->
      lastBatch = JSON.stringify(changes)
      bytes += lastBatch.length
    },
  )
  private val composition = ProtocolRedwoodComposition(
    scope = scope,
    guestAdapter = adapter,
    widgetVersion = 1U,
    onBackPressedDispatcher = object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
        override fun cancel() = Unit
      }
    },
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration(density = 2.0)),
  )

  fun first(phases: Boolean = false): String {
    still = kind.endsWith("-still")
    if (phases) {
      PerFrameProbeStats.phaseReset()
      PerFrameProbeStats.profiling = true
    }
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) {
        Column {
          when (kind.removeSuffix("-still")) {
            "strip" -> Strip()
            "card" -> Strip(cards = 1)
            "carousel" -> Carousel()
            "bar" -> Bar(open.value)
            "fade" -> Fade(open.value)
            "ticking" -> TickingBar(open.value, ticks.value, listed = false)
            "listed" -> TickingBar(open.value, ticks.value, listed = true)
            "none" -> Unit
            else -> error("unknown page '$kind'")
          }
        }
        if (asks) LaunchedEffect(Unit) { while (true) withFrameNanos { ticks.value++ } }
      }
    }
    return sent()
  }

  fun flip(): String {
    open.value = !open.value
    return frame()
  }

  fun resize(): String {
    width++
    for (handle in sized) report(handle)
    return frame()
  }

  /** One frame of the host and the batch it gives; `{}` when nothing waits for a frame. */
  fun frame(): String {
    adapter.sizeHandles.forEach {
      sized += it
      report(it)
    }
    adapter.sizeHandles.clear()
    dispatcher.drain()
    if (!clock.hasAwaiters) return "{}"
    frameNanos += 16_666_667L
    clock.sendFrame(frameNanos)
    dispatcher.drain()
    return sent()
  }

  /** The last batch's text. */
  fun wire(): String = lastBatch

  /** The parts of the recognition so far: to be asked after it was turned on with `perpagePhases`. */
  fun phases(): String = PerFrameProbeStats.phaseReport().also { PerFrameProbeStats.profiling = false }

  private fun report(to: Pair<Int, Int>) {
    val (id, handle) = to
    if (!adapter.isLive(id)) return
    for (word in intArrayOf(-1 - width, -1 - 100, handle)) {
      adapter.sendEvent(Event(Id(id), EventTag(1000), listOf(JsonPrimitive(word))))
    }
  }

  private fun sent(): String {
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
    val line = """{"bytes":$bytes,"runs":${PerFrameProbeStats.totalCalls - runs},"probes":${PerFrameProbeStats.runs - probes}}"""
    bytes = 0
    runs = PerFrameProbeStats.totalCalls
    probes = PerFrameProbeStats.runs
    return line
  }
}
