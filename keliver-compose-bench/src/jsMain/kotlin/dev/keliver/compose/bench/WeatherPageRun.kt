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
@file:OptIn(
  RedwoodCodegenApi::class,
  KeliverGeneratedApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  InternalComposeTracingApi::class,
)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.mutableStateOf
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Text
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/** The screen the app already shows: a few places, each a card that is tapped. */
@Composable
private fun PlacesPage(onOpen: () -> Unit) {
  Column(Modifier.fillMaxSize().background(Palette.page).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Places", color = Palette.ink, style = Type.title)
    listOf("Harbour Town", "North Field", "Old Mill", "Lake View").forEach { place ->
      Column(Modifier.fillMaxWidth().background(Palette.card, RoundedCornerShape(16.dp)).clickable(onClick = onOpen).padding(16.dp)) {
        Text(place, color = Palette.ink, style = Type.cardTitle)
        Text("Tap for today", color = Palette.faint, style = Type.caption)
      }
    }
  }
}

/**
 * [WeatherPage] opened from [PlacesPage] in a [KeliverNavHost], one host call per command, as the host makes them: [open] is the
 * tap's frame (the skeleton's batch), [data] the frame after the data came, [frame] every later one, [back] the way back. Between
 * two frames the host answers the size reports the last batch asked for.
 *
 * [kind]: `anim` (the pulse and the blocks that come in), `still` (neither), `pulse` or `comein` (one of them).
 */
internal class WeatherPageRun(kind: String, private val isCounted: Boolean) {
  private val motion = when (kind) {
    "anim" -> PageMotion(pulse = true, comeIn = true)
    "still" -> PageMotion(pulse = false, comeIn = false)
    "pulse" -> PageMotion(pulse = true, comeIn = false)
    "comein" -> PageMotion(pulse = false, comeIn = true)
    else -> error("unknown page '$kind' (anim, still, pulse, comein)")
  }
  private val dispatcher = ManualDispatcher()
  private val clock = BroadcastFrameClock()
  private var frameNanos = 0L
  private val errors = ArrayList<Throwable>()
  private val scope = CoroutineScope(dispatcher + clock + Job() + CoroutineExceptionHandler { _, t -> errors += t })
  private var bytes = 0
  private var lastBatch = ""
  private val forecast = mutableStateOf<Forecast?>(null)
  private lateinit var nav: KeliverNavController<String>
  private val counts = LinkedHashMap<String, Int>()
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
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )

  fun home(): String {
    if (isCounted) Composer.setTracer(Tracer(counts))
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) {
        nav = rememberKeliverNavController("places")
        KeliverNavHost(nav) { route ->
          if (route == "places") PlacesPage { nav.navigate("today") } else WeatherPage(forecast.value, motion) { nav.pop() }
        }
      }
    }
    return sent()
  }

  fun open(): String {
    forecast.value = null
    nav.navigate("today")
    return frame()
  }

  fun data(): String {
    forecast.value = forecast()
    return frame()
  }

  fun back(): String {
    nav.pop()
    return frame()
  }

  /** One frame of the host and the batch it gives; `{}` when nothing waits for a frame. */
  fun frame(): String {
    for ((id, handle) in adapter.sizeHandles.toList()) {
      if (!adapter.isLive(id)) continue
      for (word in intArrayOf(-1 - WIDTH, -1 - HEIGHT, handle)) {
        adapter.sendEvent(Event(Id(id), EventTag(1000), listOf(JsonPrimitive(word))))
      }
    }
    adapter.sizeHandles.clear()
    dispatcher.drain()
    if (!clock.hasAwaiters) return "{}"
    frameNanos += 16_666_667L
    clock.sendFrame(frameNanos)
    dispatcher.drain()
    return sent()
  }

  /** The last batch's text, for a comparison of two bundles' batches. */
  fun wire(): String = lastBatch

  /** How often each composable ran since the last call, the most first: `name=count` lines. */
  fun takeCounts(): String =
    counts.entries.sortedByDescending { it.value }.joinToString("\n") { "${it.value} ${it.key}" }.also { counts.clear() }

  private fun sent(): String {
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
    val s = adapter.stats
    val line = """{"bytes":$bytes,"hash":${if (bytes == 0) 0 else lastBatch.hashCode()},"creates":${s.creates},"properties":${s.properties},""" +
      """"modifiers":${s.modifiers},"elements":${s.modifierElements},"composed":${counts.values.sum()}}"""
    bytes = 0
    s.reset()
    return line
  }

  private class Tracer(private val counts: MutableMap<String, Int>) : CompositionTracer {
    override fun isTraceInProgress(): Boolean = true
    override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
      counts[info] = (counts[info] ?: 0) + 1
    }
    override fun traceEventEnd() = Unit
  }

  private companion object {
    /** What the host reports for every block: about the chart's size on a phone two pixels to the dp. */
    const val WIDTH = 656
    const val HEIGHT = 280
  }
}
