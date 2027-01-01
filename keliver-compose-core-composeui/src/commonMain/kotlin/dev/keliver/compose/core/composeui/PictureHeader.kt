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

import androidx.compose.ui.unit.IntSize

/**
 * What a PNG, a JPEG or a WebP file says its size is, read before a platform decoder sees a byte of it: a file of a few kilobytes can
 * ask for gigabytes. Every other format is refused here (an SVG is a document, and a GIF or a HEIF is not read by both platforms alike).
 */
internal object PictureHeader {
  /** Null when [bytes] does not begin as one of the three, or its header gives no size. */
  fun sizeOf(bytes: ByteArray): IntSize? {
    val (width, height) = when {
      bytes.begins(PNG) -> png(bytes)
      bytes.begins(JPEG) -> jpeg(bytes)
      bytes.begins("RIFF".encodeToByteArray()) && bytes.begins("WEBP".encodeToByteArray(), at = 8) -> webp(bytes)
      else -> null
    } ?: return null
    return if (width > 0 && height > 0) IntSize(width, height) else null
  }

  private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
  private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

  private fun ByteArray.begins(with: ByteArray, at: Int = 0): Boolean =
    size >= at + with.size && with.indices.all { this[at + it] == with[it] }

  private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF
  private fun ByteArray.be16(at: Int) = (u8(at) shl 8) or u8(at + 1)
  private fun ByteArray.le16(at: Int) = u8(at) or (u8(at + 1) shl 8)
  private fun ByteArray.le24(at: Int) = le16(at) or (u8(at + 2) shl 16)

  /** The header is the first chunk, always. A size past 31 bits comes out negative and is refused. */
  private fun png(b: ByteArray): Pair<Int, Int>? {
    if (b.size < 24 || !b.begins("IHDR".encodeToByteArray(), at = 12)) return null
    return ((b.be16(16) shl 16) or b.be16(18)) to ((b.be16(20) shl 16) or b.be16(22))
  }

  /** Walks the segments to the frame header (SOF0 to SOF15; C4, C8 and CC are other segments). */
  private fun jpeg(b: ByteArray): Pair<Int, Int>? {
    var at = 2
    while (at + 3 < b.size) {
      if (b.u8(at) != 0xFF) return null
      val marker = b.u8(at + 1)
      when {
        marker == 0xFF -> at++ // Padding.

        marker == 0x01 || marker in 0xD0..0xD8 -> at += 2

        // The picture's data, or its end, before any header.
        marker == 0xD9 || marker == 0xDA -> return null

        marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC ->
          return if (at + 8 < b.size) b.be16(at + 7) to b.be16(at + 5) else null

        else -> {
          val length = b.be16(at + 2)
          if (length < 2) return null
          at += 2 + length
        }
      }
    }
    return null
  }

  private fun webp(b: ByteArray): Pair<Int, Int>? {
    if (b.size < 25) return null
    val form = b.decodeToString(12, 16)
    if (form != "VP8L" && b.size < 30) return null
    return when (form) {
      "VP8X" -> (b.le24(24) + 1) to (b.le24(27) + 1)

      "VP8L" -> {
        if (b.u8(20) != 0x2F) return null
        val bits = b.le16(21) or (b.le16(23) shl 16)
        ((bits and 0x3FFF) + 1) to (((bits ushr 14) and 0x3FFF) + 1)
      }

      "VP8 " -> {
        if (b.u8(23) != 0x9D || b.u8(24) != 0x01 || b.u8(25) != 0x2A) return null
        (b.le16(26) and 0x3FFF) to (b.le16(28) and 0x3FFF)
      }

      else -> null
    }
  }
}
