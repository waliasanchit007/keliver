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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class, InternalCallApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Change
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Design §37.7: a release host is sent the recording of the run at rest only, so the probe's other runs of a `graphicsLayer` block
 * record nothing. What is sent is what the full recording gave: a debug host, whose every run records, sends the same bytes.
 */
class LayerProbeRecordingTest {
  private class Opened(val runs: Int, val recordings: Int, val sent: String)

  private val hosts = mutableListOf<KindGuestHost>()

  @BeforeTest fun start() = PerFrameProbeStats.memoClear()

  @AfterTest fun stop() = hosts.forEach { it.close() }

  private fun open(feature: String): Opened {
    PerFrameProbeStats.memoClear()
    val stacks = mutableListOf<CommandStack>()
    val host = KindGuestHost().also { hosts += it }
    host.setContent {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1, feature)) {
        val a by animateFloatAsState(0.5f)
        Box(
          Modifier.graphicsLayer {
            stacks += stack
            alpha = a
            translationY = (1f - a) * 24f
            scaleX = 1f + a * 0.5f
            shape = RoundedCornerShape(8.dp)
            clip = true
            shadowElevation = 4f
          },
        )
      }
    }
    host.emit()
    repeat(3) { host.pump() }
    val last = host.batches.last { batch -> batch.isNotEmpty() }
    return Opened(
      runs = stacks.size,
      recordings = stacks.count { it.root.isNotEmpty() },
      sent = Json.encodeToString(ListSerializer(Change.serializer()), last),
    )
  }

  @Test fun aReleaseHostRecordsTheRunAtRestOnly() {
    val release = open(KeliverHostFeatures.RECORDED_DRAW_1)
    assertTrue(release.runs > 200, "${release.runs} runs of the block")
    // At rest for the first frame, and at rest again when the probe's turn comes.
    assertTrue(release.recordings in 1..2, "${release.recordings} recordings in ${release.runs} runs")
    for (part in listOf("Layer", "translationY", "scaleX", "shape", "clip", "shadowElevation")) assertTrue(part in release.sent, "$part is not in ${release.sent}")
  }

  @Test fun aReleaseHostIsSentWhatADebugHostIsSent() {
    // The animation's own number differs: each opening is a new host.
    fun layer(sent: String) = sent.substring(sent.indexOf("shadowElevation"), sent.indexOf("fb")).replace(Regex("""(\\"id\\":)\d+"""), "$1n")
    val release = open(KeliverHostFeatures.RECORDED_DRAW_1)
    val debug = open(KeliverHostFeatures.ANIMATION_AUDIT_1)
    assertEquals(debug.runs, debug.recordings, "a debug host records every run: a failed conversion throws there")
    assertEquals(layer(debug.sent), layer(release.sent))
  }
}
