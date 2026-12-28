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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.draw
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Ignore
import kotlin.test.Test
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.objcPtr
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import platform.Metal.MTLCreateSystemDefaultDevice
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.pthread_get_stacksize_np
import platform.posix.pthread_self

/**
 * How many layers inside each other Compose's drawing thread holds on iOS. Compose records a frame on the main thread and replays it
 * on a dispatch queue (`parallelRendering`, on by default), whose thread has a much smaller stack (536,576 bytes measured); Skia
 * recurses there once per nested layer. Measured 2026-12-29 on the simulator, debug binary: at least 804 nested layers replay there
 * (the run ended at 884 while recording on the main thread, not on the queue), far above the 103 a path may hold (TreeWeights'
 * LAYER_WEIGHT): no limit on iOS comes from here. Android's drawing thread is the one that sets it (StackLevelsAndroidTest).
 *
 * An overflow ends the process, so each try is printed first. A measurement, not a check: remove [Ignore], run one method per
 * process.
 */
@Ignore
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class NestedLayersIosTest {
  private fun picture(layers: Int, layer: (Modifier) -> Modifier): Picture {
    var recorded: Picture? = null
    runComposeUiTest {
      setContent {
        Box(
          Modifier.size(200.dp).drawWithContent {
            val recorder = PictureRecorder()
            val canvas = recorder.beginRecording(Rect.makeWH(size.width, size.height)).asComposeCanvas()
            draw(this, layoutDirection, canvas, size) { this@drawWithContent.drawContent() }
            recorded = recorder.finishRecordingAsPicture()
            drawContent()
          },
        ) { Box((1..layers).fold(Modifier as Modifier) { m, _ -> layer(m) }) { Text("deepest") } }
      }
      onRoot().captureToImage()
    }
    return recorded!!
  }

  private fun measure(name: String, metal: Boolean, layer: (Modifier) -> Modifier) {
    val queue = dispatch_queue_create("nested-layers", null)
    val device = MTLCreateSystemDefaultDevice()
    println("nested-layers: $name; metal ${metal && device != null}")
    var layers = 20
    while (layers < 4_000) {
      println("nested-layers: $name trying $layers")
      val picture = picture(layers, layer)
      println("nested-layers: $name recorded $layers")
      val done = dispatch_semaphore_create(0)
      dispatch_async(queue) {
        if (layers == 20) println("nested-layers: the queue's stack is ${pthread_get_stacksize_np(pthread_self())} bytes")
        if (metal && device != null) {
          val commands = device.newCommandQueue()!!
          val context = DirectContext.makeMetal(device.objcPtr(), commands.objcPtr())
          val surface = Surface.makeRenderTarget(context, false, org.jetbrains.skia.ImageInfo.makeN32Premul(600, 600))!!
          surface.canvas.drawPicture(picture)
          surface.flushAndSubmit()
        } else {
          Surface.makeRasterN32Premul(600, 600).canvas.drawPicture(picture)
        }
        dispatch_semaphore_signal(done)
      }
      dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
      println("nested-layers: $name fits $layers")
      layers = layers * 11 / 10
    }
  }

  @Test fun clips() = measure("clips", metal = true) { it.clip(RoundedCornerShape(8.dp)) }

  @Test fun rotations() = measure("rotations", metal = true) { it.graphicsLayer(rotationZ = 1f) }

  @Test fun alphas() = measure("alphas", metal = true) { it.graphicsLayer(alpha = 0.9f) }

  @Test fun shadows() = measure("shadows", metal = true) { it.graphicsLayer(shadowElevation = 4f, shape = RoundedCornerShape(8.dp), clip = true) }

  @Test fun clipsRaster() = measure("clipsRaster", metal = false) { it.clip(RoundedCornerShape(8.dp)) }
}
