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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/**
 * Design §37.8: a `graphicsLayer` block is recorded before the host has laid it out, at the size zero. Whether the host's report asks
 * for another probe depends on what the block read, at rest or at any probe value.
 */
class PerFrameLayerSizeTest {
  private val host = KindGuestHost()

  @BeforeTest fun start() = PerFrameProbeStats.memoClear()

  @AfterTest fun stop() = host.close()

  private var target by mutableStateOf(0f)

  private fun wire(batch: List<Change>): String = Json.encodeToString(ListSerializer(Change.serializer()), batch).replace("\\\"", "\"")

  /** Shows a box with [layer], which gets the animated value, and lets it send its form. */
  private fun show(feature: String, layer: @Composable (State<Float>) -> Modifier) {
    host.setContent {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1, feature)) {
        Box(layer(animateFloatAsState(target)))
      }
    }
    host.emit()
    repeat(4) { host.pump() }
  }

  /** The host's report that the box is [width] by 40 pixels; the runs of the block that followed. */
  private fun laidOut(width: Int): Long {
    val before = PerFrameProbeStats.totalCalls
    val sent = host.batches.first { "onSize" in wire(it) }
    val handle = Regex(""""onSize":(-?\d+)""").find(wire(sent))!!.groupValues[1].toInt()
    val id = sent.first { "onSize" in wire(listOf(it)) }.id
    for (word in intArrayOf(-1 - width, -1 - 40, handle)) host.toGuest(Event(id, EventTag(1000), listOf(JsonPrimitive(word))))
    repeat(4) { host.pump() }
    return PerFrameProbeStats.totalCalls - before
  }

  private fun aFadeIsProbedOnce(feature: String) {
    show(feature) { p ->
      Modifier.graphicsLayer {
        alpha = p.value
        scaleX = 0.5f + p.value / 2f
      }
    }
    assertEquals(0, laidOut(300))
    // The movement begins with the size known: the same lambda at another size than it was recorded at.
    target = 1f
    val before = PerFrameProbeStats.runs
    host.pump()
    assertTrue(PerFrameProbeStats.runs - before <= 1, "${PerFrameProbeStats.runs - before} probes for one change of the target")
  }

  @Test fun aBlockThatNeverReadsTheSizeIsProbedOnce() = aFadeIsProbedOnce(KeliverHostFeatures.RECORDED_DRAW_1)

  @Test fun aBlockThatNeverReadsTheSizeIsProbedOnceInADebugBuild() = aFadeIsProbedOnce(KeliverHostFeatures.ANIMATION_AUDIT_1)

  private fun aSizeReadWhileItMoves(feature: String) {
    // At rest the block does not come to the size: the run at rest alone does not show that the form follows it.
    show(feature) { p -> Modifier.graphicsLayer { if (p.value > 0f) translationX = p.value * size.width } }
    assertTrue(laidOut(300) > 0)
    // Flat below zero, where the block does nothing.
    assertTrue(""""lines":[[0],[300,0]]""" in wire(host.batches.last()), wire(host.batches.last()))
    laidOut(250)
    assertTrue(""""lines":[[0],[250,0]]""" in wire(host.batches.last()), wire(host.batches.last()))
  }

  @Test fun aSizeThatIsReadOnlyWhileItMovesIsInTheForm() = aSizeReadWhileItMoves(KeliverHostFeatures.RECORDED_DRAW_1)

  @Test fun aSizeThatIsReadOnlyWhileItMovesIsInTheFormInADebugBuild() = aSizeReadWhileItMoves(KeliverHostFeatures.ANIMATION_AUDIT_1)
}
