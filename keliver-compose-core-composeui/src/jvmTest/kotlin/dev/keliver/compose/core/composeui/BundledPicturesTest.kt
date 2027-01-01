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
@file:OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import dev.keliver.compose.ui.graphics.painter.Painter as K_Painter
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.BundledFiles
import dev.keliver.widget.compose.LocalBundledFiles
import dev.keliver.widget.compose.LocalFrameReplay
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.toByteString
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage

/** A picture of the guest's bundle on the host (§61): from the wire to the pixels, and what a broken or hostile answer comes to. */
class BundledPicturesTest {
  private val reports = mutableListOf<String>()
  private val oldSink = GeneratedMismatches.sink

  @BeforeTest fun before() {
    BundledPictures.reset()
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { synchronized(reports) { reports += it } }
  }

  @AfterTest fun after() {
    BundledPictures.reset()
    GeneratedMismatches.sink = oldSink
    GeneratedMismatches.reset()
  }

  private val red = java.awt.Color.RED

  private fun picture(width: Int, height: Int, color: java.awt.Color = red, format: String = "png"): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    image.createGraphics().run {
      this.color = color
      fillRect(0, 0, width, height)
      dispose()
    }
    return ByteArrayOutputStream().also { check(ImageIO.write(image, format, it)) }.toByteArray()
  }

  private val ByteArray.sha get() = toByteString().sha256().hex()
  private val ByteArray.text: String get() = Base64.getEncoder().encodeToString(this)

  private fun painter(sha: String, w: Int = 20, h: Int = 10) =
    Json.decodeFromString(K_Painter.serializer(), """{"file":"$sha","w":$w,"h":$h}""")

  /** A bundle with [files], that counts what it is asked. */
  private class Bundle(private val files: Map<String, String?>) : BundledFiles {
    val asked = AtomicInteger()

    override suspend fun read(sha256: String): String? {
      asked.incrementAndGet()
      return files[sha256]
    }
  }

  private fun bundle(vararg files: ByteArray) = Bundle(files.associate { it.sha to it.text })

  @Composable
  private fun Drawn(sha: String, files: BundledFiles?, modifier: Modifier = Modifier, w: Int = 20, h: Int = 10, filter: ColorFilter? = null) {
    CompositionLocalProvider(LocalBundledFiles provides files, LocalDensity provides Density(1f)) {
      Image(painter(sha, w, h).toCompose(), contentDescription = null, modifier = modifier, colorFilter = filter)
    }
  }

  private fun ComposeUiTest.pixel(x: Int = 5, y: Int = 5): Color = onRoot().captureToImage().toPixelMap()[x, y]

  private fun ComposeUiTest.untilReported(count: Int = 1) = waitUntil(timeoutMillis = 10_000) { synchronized(reports) { reports.size } >= count }

  @Test fun aPictureIsDrawnFromTheBundleAndHasItsSizeBefore() = runComposeUiTest {
    val file = picture(40, 20)
    val answer = CompletableDeferred<String?>()
    var size = IntSize.Zero
    setContent { Drawn(file.sha, { answer.await() }, Modifier.onSizeChanged { size = it }) }
    waitForIdle()
    assertEquals(IntSize(20, 10), size, "before the bytes")
    assertEquals(false, pixel() == Color.Red)
    answer.complete(file.text)
    waitUntil(timeoutMillis = 10_000) { pixel() == Color.Red }
    assertEquals(Color.Red, pixel(19, 9), "all of it")
    assertEquals(IntSize(20, 10), size)
    assertEquals(emptyList(), reports)
  }

  @Test fun aColorFilterTintsIt() = runComposeUiTest {
    val file = picture(4, 4)
    setContent { Drawn(file.sha, bundle(file), filter = ColorFilter.tint(Color.Blue)) }
    waitUntil(timeoutMillis = 10_000) { pixel() == Color.Blue }
  }

  @Test fun aJpegAndAWebpAreDrawnToo() {
    val webp = SkiaImage.makeFromEncoded(picture(40, 20)).encodeToData(EncodedImageFormat.WEBP, 100)!!.bytes
    for (file in listOf(picture(40, 20, format = "jpg"), webp)) {
      runComposeUiTest {
        setContent { Drawn(file.sha, bundle(file)) }
        waitUntil(timeoutMillis = 10_000) { pixel().let { it.red > 0.95f && it.green < 0.05f && it.blue < 0.05f } }
      }
    }
    assertEquals(emptyList(), reports)
  }

  @Test fun aListOfRowsWithOnePictureAsksOnce() = runComposeUiTest {
    val file = picture(4, 4)
    val files = bundle(file)
    setContent { Column { repeat(30) { Drawn(file.sha, files) } } }
    waitUntil(timeoutMillis = 10_000) { pixel() == Color.Red }
    waitForIdle()
    assertEquals(1, files.asked.get())
    assertEquals(16, BundledPictures.pixelsTogether)
  }

  @Test fun aPictureThatIsNotInTheBundleIsSaidOnceAndAskedForAgainWhenItAppearsAgain() = runComposeUiTest {
    val file = picture(4, 4)
    val files = Bundle(emptyMap())
    var shown by mutableStateOf(true)
    setContent { if (shown) Column { repeat(5) { Drawn(file.sha, files) } } }
    untilReported()
    waitForIdle()
    assertEquals(1, files.asked.get(), "one ask for five rows")
    shown = false
    waitForIdle()
    shown = true
    waitUntil(timeoutMillis = 10_000) { files.asked.get() == 2 }
    assertEquals(listOf("a picture of the bundle is not in it; nothing is drawn"), reports)
  }

  /** The guest answers for the hash it sent, and not with the hash itself: the line must not carry what it sent. */
  @Test fun bytesThatAreNotTheHashsAreNotDrawn() {
    val file = picture(4, 4)
    for (answer in listOf(picture(4, 4, java.awt.Color.BLUE).text, "no base64 !", "", file.text.dropLast(8))) {
      reports.clear()
      GeneratedMismatches.reset()
      BundledPictures.reset()
      runComposeUiTest {
        setContent { Drawn(file.sha, Bundle(mapOf(file.sha to answer))) }
        untilReported()
        assertEquals(listOf("a picture of the bundle is not what its hash says; nothing is drawn"), reports)
        assertEquals(0, BundledPictures.pixelsTogether)
      }
    }
  }

  @Test fun aFileOverTheLimitIsNotEvenRead() {
    val text = "A".repeat(BundledPictures.MAX_FILE_BYTES / 3 * 4 + 8)
    assertIs<BundledPictures.Read.NotTheFile>(BundledPictures.read("0".repeat(64), text))
    // One of exactly the limit is read and hashed.
    val whole = ByteArray(BundledPictures.MAX_FILE_BYTES)
    assertIs<BundledPictures.Read.Refused>(BundledPictures.read(whole.sha, whole.text))
  }

  /** The bundle's own file, hash and all, and still no picture a host draws. */
  @Test fun onlyRasterPicturesOfThreeKindsAreRead() {
    val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"/>""".encodeToByteArray()
    val gif = picture(4, 4, format = "gif")
    for (file in listOf(svg, gif, ByteArray(0), ByteArray(3), "<vector/>".encodeToByteArray(), picture(4, 4).copyOf(20))) {
      assertEquals("is not a PNG, a JPEG or a WebP picture", assertIs<BundledPictures.Read.Refused>(BundledPictures.read(file.sha, file.text)).why)
    }
  }

  @Test fun aPictureThatSaysItIsHugeIsRefusedBeforeItIsDecoded() = runComposeUiTest {
    val file = picture(4, 4).sized(40_000, 40_000)
    val files = bundle(file)
    setContent { Drawn(file.sha, files) }
    untilReported()
    assertEquals(listOf("the bundle's picture ${file.sha.take(8)} has more than 8000000 pixels; nothing is drawn"), reports)
    for ((w, h) in listOf(-1 to 4, 0 to 4, 4 to 0, -1 to -1, Int.MIN_VALUE to 1)) assertNull(PictureHeader.sizeOf(picture(4, 4).sized(w, h)), "$w x $h")
  }

  @Test fun aHeaderThatLiesIsRefusedAndNotAskedForAgain() = runComposeUiTest {
    // Another width than the data has: the checksum of the header is wrong too, as in any file changed by hand.
    val file = picture(4, 4).sized(2, 2)
    val files = bundle(file)
    var shown by mutableStateOf(true)
    setContent { if (shown) Drawn(file.sha, files) }
    untilReported()
    assertEquals(listOf("the bundle's picture ${file.sha.take(8)} cannot be decoded; nothing is drawn"), reports)
    assertEquals(0, BundledPictures.pixelsTogether)
    shown = false
    waitForIdle()
    shown = true
    waitForIdle()
    assertEquals(1, files.asked.get())
  }

  /** Cut files and changed bytes, in every format: never a throw. */
  @Test fun noFileThrows() {
    val webp = SkiaImage.makeFromEncoded(picture(40, 20)).encodeToData(EncodedImageFormat.WEBP, 80)!!.bytes
    val random = java.util.Random(1)
    for (file in listOf(picture(40, 20), picture(40, 20, format = "jpg"), webp)) {
      assertEquals(IntSize(40, 20), PictureHeader.sizeOf(file))
      for (length in 0 until minOf(file.size, 700)) PictureHeader.sizeOf(file.copyOf(length))
      repeat(2_000) {
        val changed = file.copyOf()
        repeat(3) { changed[random.nextInt(minOf(changed.size, 64))] = random.nextInt().toByte() }
        val size = PictureHeader.sizeOf(changed) ?: return@repeat
        if (size.width.toLong() * size.height <= 100_000) decodePicture(changed, size.width * size.height)
      }
    }
  }

  @Test fun thePicturesOnScreenHaveALimitTogether() = runComposeUiTest {
    val files = listOf(java.awt.Color.RED, java.awt.Color.BLUE, java.awt.Color.GREEN, java.awt.Color.BLACK, java.awt.Color.WHITE)
      .map { picture(4_000, 2_000, it) }
    val bundle = bundle(*files.toTypedArray())
    setContent { Column { for (file in files) Drawn(file.sha, bundle) } }
    untilReported()
    waitUntil(timeoutMillis = 20_000) { BundledPictures.pixelsTogether == 32_000_000L }
    assertEquals(listOf("the pictures of the bundle on screen have more than 32000000 pixels together; the later ones are not drawn"), reports)
  }

  @Test fun whatNoWidgetDrawsIsKeptWithinItsOwnLimit() = runComposeUiTest {
    val files = (1..6).map { picture(1_000, 1_000, java.awt.Color(40 * it, 0, 0)) }
    val bundle = bundle(*files.toTypedArray())
    var at by mutableStateOf(0)
    setContent { files.getOrNull(at)?.let { Drawn(it.sha, bundle) } }
    for (i in files.indices) {
      at = i
      // Drawn, not only counted: a picture is counted from before it is decoded, and one that leaves before that is not kept.
      waitUntil(timeoutMillis = 10_000) { pixel() == Color(red = 40 * (i + 1), green = 0, blue = 0) }
      assertEquals(minOf(i + 1, 5) * 1_000_000L, BundledPictures.pixelsTogether)
    }
    at = -1
    waitForIdle()
    assertEquals(files.takeLast(4).map { it.sha }.toSet(), BundledPictures.kept)
    at = 5
    waitForIdle()
    assertEquals(6, bundle.asked.get(), "back on a kept picture: nobody is asked")
  }

  /** A guest that never answers, and a widget that leaves while it waits: the next one asks for itself. */
  @Test fun aWidgetThatLeavesWhileItWaitsHoldsNobodyUp() = runComposeUiTest {
    val file = picture(4, 4)
    val never = BundledFiles { CompletableDeferred<String?>().await() }
    var first by mutableStateOf(true)
    setContent { Column { if (first) Drawn(file.sha, never) else Drawn(file.sha, bundle(file)) } }
    waitForIdle()
    first = false
    waitUntil(timeoutMillis = 10_000) { pixel() == Color.Red }
  }

  /** Two apps in one process with one picture: one whose guest hangs does not hold the other's up. */
  @Test fun aGuestThatHangsHoldsNoOtherAppUp() = runComposeUiTest {
    val file = picture(4, 4)
    val never = BundledFiles { CompletableDeferred<String?>().await() }
    val files = bundle(file)
    setContent {
      Column {
        Drawn(file.sha, never)
        Drawn(file.sha, files)
      }
    }
    waitUntil(timeoutMillis = 10_000) { pixel() == Color.Red }
    assertEquals(1, files.asked.get())
  }

  @Test fun aSavedFirstFrameKeepsTheSpaceAndSaysNothing() = runComposeUiTest {
    val file = picture(4, 4)
    var size = IntSize.Zero
    setContent { CompositionLocalProvider(LocalFrameReplay provides true) { Drawn(file.sha, null, Modifier.onSizeChanged { size = it }) } }
    waitForIdle()
    assertEquals(IntSize(20, 10), size)
    assertEquals(emptyList(), reports)
  }

  @Test fun widgetsOutsideTreehouseContentSayWhyNothingIsDrawn() = runComposeUiTest {
    setContent { Drawn("0".repeat(64), null) }
    waitForIdle()
    assertTrue("TreehouseContent" in reports.single(), "$reports")
  }

  /** The size in the PNG's header, and nothing else of it. */
  private fun ByteArray.sized(width: Int, height: Int): ByteArray = copyOf().also {
    java.nio.ByteBuffer.wrap(it).putInt(16, width).putInt(20, height)
  }
}
