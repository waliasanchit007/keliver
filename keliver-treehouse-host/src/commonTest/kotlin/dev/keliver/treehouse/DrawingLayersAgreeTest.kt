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
package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import dev.keliver.compose.root.protocol.host.KeliverComposeFrameRules
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.ProtocolMismatchHandler
import kotlin.test.Test
import kotlinx.serialization.json.Json

/**
 * The root's two drawing-layer tables, the host protocol's (`widgetLayers` / `modifierLayers`, which the host adapter weighs
 * with) and the frame rules' maps (which the recorder's fold weighs with), are one table: generated from the same
 * `@DrawingLayers` annotations, they answer the same for every tag, so the adapter and the fold weigh a tree the same.
 */
class DrawingLayersAgreeTest {
  private val protocol = KeliverComposeHostProtocol.create(Json.Default, ProtocolMismatchHandler.Throwing)

  @Test fun theProtocolAndTheFrameRulesHaveOneTable() {
    assertThat(KeliverComposeFrameRules.widgetLayers).isNotEmpty()
    assertThat(KeliverComposeFrameRules.modifierLayers).isNotEmpty()
    // Every tag either table could name: the frame rules' own, and every tag the root knows (its replayable and known lists).
    val widgetTags = KeliverComposeFrameRules.widgetLayers.keys + KeliverComposeFrameRules.knownWidgetProperties.keys +
      KeliverComposeFrameRules.replayableWidgets
    val modifierTags = KeliverComposeFrameRules.modifierLayers.keys + KeliverComposeFrameRules.knownModifierProperties.keys +
      KeliverComposeFrameRules.replayableModifiers
    for (tag in widgetTags) {
      assertThat(protocol.widgetLayers(WidgetTag(tag)), "widget $tag").isEqualTo(KeliverComposeFrameRules.widgetLayers[tag] ?: 0)
    }
    for (tag in modifierTags) {
      assertThat(protocol.modifierLayers(ModifierTag(tag)), "modifier $tag").isEqualTo(KeliverComposeFrameRules.modifierLayers[tag] ?: 0)
    }
    // A tag no schema has is plain in both.
    assertThat(protocol.widgetLayers(WidgetTag(Int.MAX_VALUE))).isEqualTo(0)
    assertThat(protocol.modifierLayers(ModifierTag(Int.MAX_VALUE))).isEqualTo(0)
  }
}
