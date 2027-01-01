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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.Image as GuestImage
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.org.jetbrains.compose.resources.DrawableResource
import dev.keliver.org.jetbrains.compose.resources.painterResource
import dev.keliver.widget.compose.BundledFiles
import dev.keliver.widget.compose.LocalBundledFiles
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import okio.ByteString.Companion.toByteString

/**
 * `Image(painterResource(Res.drawable.gold), …)` in a guest, over the real protocol (JSON), on a host that draws the bundle's pictures and
 * on one built before it did (docs/COMPOSE_GENERATOR_DESIGN.md §61). The bundle's side of it is keliver-gradle-plugin's PicturesFixtureTest.
 */
class GuestPicturesTest {
  private val file = ByteArrayOutputStream().also { out ->
    val image = BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until 40) for (y in 0 until 20) image.setRGB(x, y, 0xFF0000)
    check(ImageIO.write(image, "png", out))
  }.toByteArray()
  private val sha = file.toByteString().sha256().hex()
  private val asked = AtomicInteger()

  private fun ComposeUiTest.start(hostFeatures: Set<String>): GuestOnHost {
    val files = BundledFiles {
      asked.incrementAndGet()
      if (it == sha) Base64.getEncoder().encodeToString(file) else null
    }
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides hostFeatures) {
        GuestColumn {
          // What the build's Res.drawable holds.
          GuestImage(painterResource(DrawableResource.of("gold", sha, 20f, 10f)), "gold")
          GuestImage(painterResource(DrawableResource.of("silver", "0".repeat(64), 30f, 15f)), "silver")
        }
      }
    }
    setContent { CompositionLocalProvider(LocalBundledFiles provides files) { host.root.Render(null) } }
    host.pump()
    waitForIdle()
    return host
  }

  private fun ComposeUiTest.assertSizes() {
    onNodeWithContentDescription("gold").assertWidthIsEqualTo(20.dp).assertHeightIsEqualTo(10.dp)
    onNodeWithContentDescription("silver").assertWidthIsEqualTo(30.dp).assertHeightIsEqualTo(15.dp)
  }

  private fun ComposeUiTest.gold(): Color = onNodeWithContentDescription("gold").captureToImage().toPixelMap()[5, 5]

  @Test fun theHostDrawsThePictureOfTheBundle() = runComposeUiTest {
    val host = start(setOf(KeliverHostFeatures.OWN_PICTURES_1))
    try {
      assertTrue(host.wire.any { sha in it })
      assertSizes()
      waitUntil(timeoutMillis = 10_000) { gold() == Color.Red }
      assertSizes()
    } finally {
      host.close()
      BundledPictures.reset()
    }
  }

  /** The screen stays usable: the spaces are right, the host is sent nothing it does not know, and the log says it once. */
  @Test fun anOlderHostKeepsTheSpaceAndTheGuestSaysItOnce() = runComposeUiTest {
    val printed = ByteArrayOutputStream()
    val out = System.out
    System.setOut(PrintStream(printed, true))
    val host = try {
      start(emptySet())
    } finally {
      System.setOut(out)
    }
    try {
      assertTrue(host.wire.none { sha in it || "\"file\"" in it || "\\\"file\\\"" in it }, "the new form is not sent")
      assertSizes()
      assertEquals(0, asked.get())
      assertEquals(1, printed.toString().lines().count { "needs the host feature keliver.ownPictures@1" in it }, printed.toString())
    } finally {
      host.close()
    }
  }
}
