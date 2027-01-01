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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Design §37.8, "Who keeps a probe": a screen's per-frame lambdas are remembered for as long as a place sends them, and no longer. */
class PerFrameClosedScreenTest {
  private var open: KindGuestHost? = KindGuestHost()
  private val host get() = open!!

  @BeforeTest fun start() {
    PerFrameProbeStats.memoClear()
  }

  @AfterTest fun stop() {
    open?.close()
  }

  private val release = setOf(KeliverHostFeatures.RECORDED_DRAW_1)
  private val debug = release + KeliverHostFeatures.ANIMATION_AUDIT_1

  /** What a page's lambdas refer to. */
  private class Data {
    val scale = 100f
  }

  /** One lambda of each kind, each with its [data]. */
  @Composable private fun Page(data: Data) {
    val x by animateFloatAsState(0.5f)
    Column {
      Box(Modifier.offset { IntOffset((x * data.scale).roundToInt(), 0) })
      Box(Modifier.graphicsLayer { translationX = x * data.scale })
      LinearProgressIndicator(progress = { x * data.scale / 200f })
    }
  }

  private fun show(features: Set<String>, content: @Composable () -> Unit) {
    host.setContent { CompositionLocalProvider(LocalHostFeatures provides features) { content() } }
    host.emit()
    host.settle()
  }

  private fun assertCollected(data: WeakReference<Data>) {
    repeat(50) {
      if (data.get() != null) {
        System.gc()
        Thread.sleep(20)
      }
    }
    assertNull(data.get(), "the closed page's data is still held")
  }

  /** A page that closes while the composition around it, which has a per-frame lambda of its own, stays. */
  private fun closesInside(features: Set<String>) {
    var data: Data? by mutableStateOf(Data())
    val held = WeakReference(data!!)
    show(features) {
      val x by animateFloatAsState(0.25f)
      Box(Modifier.offset { IntOffset((x * 40f).roundToInt(), 0) })
      data?.let { Page(it) }
    }
    data = null
    host.settle()
    assertCollected(held)
  }

  /** A screen whose whole composition ends. */
  private fun closes(features: Set<String>) {
    fun open(): WeakReference<Data> {
      val data = Data()
      show(features) { Page(data) }
      return WeakReference(data)
    }
    val held = open()
    host.close()
    // The closed host itself, as an app drops it: what holds the page after that is the app-wide state.
    open = null
    assertCollected(held)
  }

  @Test fun aClosedScreenIsNotKeptInARelease() = closes(release)

  @Test fun aClosedScreenIsNotKeptInADebugBuild() = closes(debug)

  @Test fun aPageClosedInsideAScreenIsNotKeptInARelease() = closesInside(release)

  @Test fun aPageClosedInsideAScreenIsNotKeptInADebugBuild() = closesInside(debug)

  /** The next page is composed before the last one is forgotten: what both send, and what the next one brought, stays. */
  private fun replaced(features: Set<String>) {
    var page by mutableStateOf(0)
    var moved by mutableStateOf(0)
    show(features) {
      val x by animateFloatAsState(0.5f)
      val both: () -> Float = { x * 0.5f }
      val factor = 0.1f + page * 0.1f
      // Another modifier runs a widget's stub again, with the lambda it had.
      val place = Modifier.offset(x = moved.dp)
      key(page) {
        LinearProgressIndicator(progress = both, modifier = place)
        LinearProgressIndicator(progress = { x * factor }, modifier = place)
      }
    }
    page = 1
    host.settle()
    if (KeliverHostFeatures.ANIMATION_AUDIT_1 in features) {
      // A debug build asks a probe again at its first reuse, and then not for a while: a probe made anew would begin with that.
      moved = -1
      host.settle()
    }
    val before = PerFrameProbeStats.totalCalls
    moved = 1
    assertTrue(host.pump(), "the widgets ran again")
    host.settle()
    assertEquals(0, PerFrameProbeStats.totalCalls - before, "calls of lambdas that were probed already")
  }

  @Test fun aPageThatReplacesAnotherKeepsItsProbesInARelease() = replaced(release)

  @Test fun aPageThatReplacesAnotherKeepsItsProbesInADebugBuild() = replaced(debug)
}
