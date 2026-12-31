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
@file:OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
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

/**
 * The first opening of a screen with nine tilting cards (docs/COMPOSE_GENERATOR_DESIGN.md §37.6): each card's `graphicsLayer {}`
 * follows an animation of its own. `same`: the nine lambdas do the same arithmetic, so eight of them are answered from the
 * remembered forms. `own`: each card tilts by its own angle, so each is a probe. `plain`: the same screen with no animation in
 * its layers, which is what the rest of the screen costs.
 */
@Composable
private fun TiltCards(kind: String) {
  Column {
    repeat(9) { i -> TiltCard(if (kind == "own") 6f + i else 6f, animated = kind != "plain", Color(0xFF6750A4 + i)) }
  }
}

@Composable
private fun TiltCard(angle: Float, animated: Boolean, color: Color) {
  var pressed by remember { mutableStateOf(false) }
  val modifier = if (animated) {
    val tilt by animateFloatAsState(if (pressed) 1f else 0f, label = "tilt")
    Modifier.graphicsLayer {
      rotationX = tilt * angle
      scaleX = 1f - 0.04f * tilt
      scaleY = 1f - 0.04f * tilt
      alpha = 1f - 0.2f * tilt
    }
  } else {
    Modifier.graphicsLayer {
      rotationX = 0f
      alpha = 1f
    }
  }
  Box(modifier.size(96.dp).background(color).clickable { pressed = !pressed })
}

/** One run of [TiltCards]: [first] is what the host waits for before it shows the screen, then [frame] until nothing is left. */
internal class TiltCardsRun(private val kind: String) {
  private val dispatcher = ManualDispatcher()
  private val clock = BroadcastFrameClock()
  private var frameNanos = 0L
  private val errors = ArrayList<Throwable>()
  private val scope = CoroutineScope(dispatcher + clock + Job() + CoroutineExceptionHandler { _, t -> errors += t })
  private var bytes = 0
  private val adapter = ProfileAdapter(
    json = Json,
    hostVersion = guestRedwoodVersion,
    widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory,
    encoding = Encoding.KOTLINX,
    timeCalls = false,
    sendChanges = { changes -> bytes += JSON.stringify(changes).length },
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

  /** Composes the screen and sends its first batch, as `ZiplineTreehouseUi.start` does. The bytes sent. */
  fun first(): Int {
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { TiltCards(kind) }
    }
    return sent()
  }

  /** One frame of the host, and the batch it gives. The bytes sent, or -1 when nothing waits for a frame. */
  fun frame(): Int {
    dispatcher.drain()
    if (!clock.hasAwaiters) return -1
    frameNanos += 16_666_667L
    clock.sendFrame(frameNanos)
    dispatcher.drain()
    return sent()
  }

  private fun sent(): Int {
    adapter.emitChanges()
    if (errors.isNotEmpty()) throw errors.first()
    return bytes.also { bytes = 0 }
  }
}
