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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import dev.keliver.compose.ui.graphics.painter.BundledPicturePainter as K_BundledPicturePainter
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.BundledFiles
import dev.keliver.widget.compose.LocalBundledFiles
import dev.keliver.widget.compose.LocalFrameReplay
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString

/**
 * A picture of the guest's own bundle (docs/COMPOSE_GENERATOR_DESIGN.md §61). It has its size at once and draws nothing until the
 * bytes came, matched their hash and were decoded, off the main thread. What cannot be drawn keeps its space and is reported once.
 */
@OptIn(KeliverFrameWidgetApi::class) // LocalFrameReplay: a saved first frame has no guest to ask.
@Composable
internal fun bundledPicture(picture: K_BundledPicturePainter): Painter {
  val files = LocalBundledFiles.current
  val use = remember(picture.sha256) { BundledPictures.Use(picture.sha256) }
  if (files != null) {
    LaunchedEffect(use, files) { use.entry.load(files) }
  } else if (!LocalFrameReplay.current) {
    // A saved first frame (its guest has not started) shows what this process has decoded already, or the space.
    reportMismatchOnce("a picture of the bundle: these widgets are not drawn inside TreehouseContent, which reads the bundle; nothing is drawn")
  }
  val density = LocalDensity.current.density
  return remember(use, picture, density) {
    BundledPainter(use.entry, Size(pixels(picture.widthDp, density), pixels(picture.heightDp, density)))
  }
}

/** Whole pixels, and never none: what a decoded and scaled bitmap of this size has. */
private fun pixels(dp: Float, density: Float): Float = (dp * density).roundToInt().coerceAtLeast(1).toFloat()

/**
 * The pictures of bundles that are on show, decoded once each and shared by every widget that draws the same file. A picture that
 * leaves the screen stays while the pictures no widget draws have at most [MAX_UNUSED_PIXELS].
 *
 * Confined to the thread that composes, except [read] and the decoding.
 *
 * **Limits, which a released host never lowers** (docs/COMPATIBILITY_RULES.md): [MAX_FILE_BYTES], [MAX_PIXELS], [MAX_PIXELS_TOGETHER].
 */
internal object BundledPictures {
  /** One file. */
  const val MAX_FILE_BYTES = 4 * 1024 * 1024

  /** One picture, by what its header says, before anything is decoded: 32 MB decoded. */
  const val MAX_PIXELS = 8_000_000

  /** All pictures that widgets draw at one time: 128 MB decoded. */
  const val MAX_PIXELS_TOGETHER = 32_000_000

  /** What no widget draws any more and is kept for the way back: 16 MB decoded. */
  const val MAX_UNUSED_PIXELS = 4_000_000

  private const val MAX_UNUSED = 128

  /** Two at a time: each holds its file and its bitmap. */
  private val decoding = Semaphore(2)

  /** Oldest first, by when a widget last began or stopped to draw it. */
  private val entries = LinkedHashMap<String, Entry>()

  /** For tests. */
  internal val kept: Set<String> get() = entries.keys.toSet()

  /** For tests. */
  internal val pixelsTogether: Long get() = entries.values.sumOf { it.pixels.toLong() }

  /** For tests. */
  internal fun reset() = entries.clear()

  /** One widget that draws the file [sha256]. */
  class Use(sha256: String) : RememberObserver {
    /** Shared from here on: the rows of a list's first frame are all composed before the first of them is remembered. */
    val entry: Entry = entries.getOrPut(sha256) { Entry(sha256) }

    override fun onRemembered() {
      entry.users++
      touch(entry)
    }

    override fun onForgotten() {
      entry.users--
      if (entry.users == 0) entry.missingIn = null
      touch(entry)
      dropUnused(MAX_UNUSED_PIXELS.toLong())
    }

    override fun onAbandoned() = Unit
  }

  /** Newest now, and back in when it was let go of between its composition and its first use. */
  private fun touch(entry: Entry) {
    entries.remove(entry.sha256)
    entries[entry.sha256] = entry
  }

  /** Lets go of pictures no widget draws, oldest first, until they have at most [pixels] pixels together. */
  private fun dropUnused(pixels: Long) {
    val unused = entries.values.filter { it.users == 0 }
    var left = unused.sumOf { it.pixels.toLong() }
    var count = unused.size
    for (entry in unused) {
      if (left <= pixels && count <= MAX_UNUSED) return
      entries.remove(entry.sha256)
      left -= entry.pixels
      count--
    }
  }

  class Entry(val sha256: String) {
    var bitmap: ImageBitmap? by mutableStateOf(null)

    var users = 0

    /** What [bitmap] has, or will have: counted from before it is decoded. */
    var pixels = 0

    /** The file is the right one and no picture this host draws: it is not asked for again. */
    private var refused = false

    /** Who did not have it, so a list of rows with one missing picture asks once. Another appearance asks again. */
    var missingIn: BundledFiles? = null

    /** One asks at a time, for all widgets that draw it; the next one goes on when that widget leaves. Each app's guest on its own. */
    private val turns = mutableMapOf<BundledFiles, Turn>()

    private class Turn {
      val mutex = Mutex()
      var waiting = 0
    }

    suspend fun load(files: BundledFiles) {
      if (bitmap != null || refused) return
      val turn = turns.getOrPut(files) { Turn() }
      turn.waiting++
      try {
        turn.mutex.withLock {
          if (bitmap == null && !refused && missingIn !== files) loadNow(files)
        }
      } finally {
        if (--turn.waiting == 0) turns.remove(files)
      }
    }

    private suspend fun loadNow(files: BundledFiles) {
      val text = files.read(sha256)
      when (val read = withContext(Dispatchers.Default) { decoding.withPermit { read(sha256, text) } }) {
        is Read.NotTheFile -> {
          missingIn = files
          reportMismatchOnce("a picture of the bundle ${read.why}; nothing is drawn")
        }

        is Read.Refused -> refuse(read.why)

        is Read.Picture -> {
          dropUnused((MAX_PIXELS_TOGETHER - read.pixels - usedPixels()).coerceIn(0, MAX_UNUSED_PIXELS.toLong()))
          if (usedPixels() + read.pixels > MAX_PIXELS_TOGETHER) {
            missingIn = files
            reportMismatchOnce("the pictures of the bundle on screen have more than $MAX_PIXELS_TOGETHER pixels together; the later ones are not drawn")
            return
          }
          pixels = read.pixels
          try {
            val decoded = withContext(Dispatchers.Default) { decoding.withPermit { decodePicture(read.bytes, read.pixels) } }
            if (decoded == null) refuse("cannot be decoded") else bitmap = decoded
          } finally {
            if (bitmap == null) pixels = 0
          }
        }
      }
    }

    /** The hash matched, so its first digits name a file of the bundle, which the build lists, and hold nothing else. */
    private fun refuse(why: String) {
      refused = true
      reportMismatchOnce("the bundle's picture ${sha256.take(8)} $why; nothing is drawn")
    }
  }

  private fun usedPixels(): Long = entries.values.sumOf { if (it.users > 0) it.pixels.toLong() else 0L }

  internal sealed interface Read {
    /** No answer, or bytes that are not the file's: nothing is known about the file itself. */
    class NotTheFile(val why: String) : Read
    class Refused(val why: String) : Read
    class Picture(val bytes: ByteArray, val pixels: Int) : Read
  }

  /** [text], the guest's answer, checked in the order that costs least: nothing here decodes a picture. */
  internal fun read(sha256: String, text: String?): Read {
    if (text == null) return Read.NotTheFile("is not in it")
    if (text.length > (MAX_FILE_BYTES + 2) / 3 * 4) return Read.NotTheFile("has more than $MAX_FILE_BYTES bytes")
    val bytes = try {
      Base64.decode(text)
    } catch (_: IllegalArgumentException) {
      return Read.NotTheFile("is not what its hash says")
    }
    if (bytes.toByteString().sha256().hex() != sha256) return Read.NotTheFile("is not what its hash says")
    val size = PictureHeader.sizeOf(bytes) ?: return Read.Refused("is not a PNG, a JPEG or a WebP picture")
    val pixels = size.width.toLong() * size.height
    if (pixels > MAX_PIXELS) return Read.Refused("has more than $MAX_PIXELS pixels")
    return Read.Picture(bytes, pixels.toInt())
  }
}

private class BundledPainter(private val entry: BundledPictures.Entry, override val intrinsicSize: Size) : Painter() {
  private var alpha = 1f
  private var colorFilter: ColorFilter? = null

  // As `BitmapPainter` draws. Reading the bitmap here draws the picture again when it has come, without a composition.
  override fun DrawScope.onDraw() {
    val bitmap = entry.bitmap ?: return
    drawImage(bitmap, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = alpha, colorFilter = colorFilter)
  }

  override fun applyAlpha(alpha: Float): Boolean {
    this.alpha = alpha
    return true
  }

  override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
    this.colorFilter = colorFilter
    return true
  }
}

/** Decodes [bytes] to a bitmap of its own; null when it cannot, or when it does not have the [pixels] its header said. */
internal expect fun decodePicture(bytes: ByteArray, pixels: Int): ImageBitmap?
