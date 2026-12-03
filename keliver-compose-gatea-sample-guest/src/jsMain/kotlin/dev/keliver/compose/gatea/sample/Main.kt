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
package dev.keliver.compose.gatea.sample

import androidx.compose.runtime.Composable
import app.cash.zipline.Zipline
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.FrameCachePolicy
import dev.keliver.compose.FrameContent
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.cachedFrame
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.gatea.composeui.samples.guest.ItemDetail
import dev.keliver.compose.gatea.composeui.samples.guest.SampleCard
import dev.keliver.compose.gatea.composeui.samples.guest.SampleOrders
import dev.keliver.compose.gatea.protocol.guest.KeliverComposeGateAProtocolWidgetSystemFactory
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.treehouse.asZiplineTreehouseUi
import kotlin.time.Duration.Companion.hours
import kotlinx.serialization.json.Json

/** Zipline's entry point: the host has bound its services; bind the samples for it to take. */
fun main() {
  val zipline = Zipline.get()
  zipline.bind<GateBSamples>("GateBSamples", RealGateBSamples(zipline.json))
}

private class RealGateBSamples(json: Json) : GateBSamples {
  override val appLifecycle = StandardAppLifecycle(
    protocolWidgetSystemFactory = KeliverComposeGateAProtocolWidgetSystemFactory,
    json = json,
    widgetVersion = 1U,
  )

  override fun launch(name: String): ZiplineTreehouseUi = SampleUi(name).asZiplineTreehouseUi(appLifecycle)
}

private class SampleUi(private val name: String) : TreehouseUi {
  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  @Composable
  override fun Show() {
    // NF5 A6's iOS arm (docs/nf5-a6/README.md): a host that declares keliver.cachedFrame@1 (the
    // simulator app's `cachedframe` mode) gets the sample under a cached-frame marker, ready at once
    // (its data is static). Every other host gets the sample as before, so Gate B's comparisons see
    // the same tree.
    if (KeliverHostFeatures.CACHED_FRAME_1 in LocalHostFeatures.current) {
      GuestBox(GuestModifier.fillMaxSize().cachedFrame(FrameCachePolicy(FrameContent.Whole, 12.hours), ready = true, paneTitle = "Orders")) {
        Sample()
      }
    } else {
      Sample()
    }
  }

  @Composable
  private fun Sample() {
    when (name) {
      SAMPLE_ITEM -> ItemDetail(onBack = {}, onAdjust = {}, onReorder = {})
      SAMPLE_CARD -> SampleCard(GateBSampleData.CARD_TITLE, GateBSampleData.CARD_QUANTITY, GateBSampleData.tags) {}
      else -> SampleOrders(GateBSampleData.orders, onBack = {}, onOpen = {})
    }
  }
}
