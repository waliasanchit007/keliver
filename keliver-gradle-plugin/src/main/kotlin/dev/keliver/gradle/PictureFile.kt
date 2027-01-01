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
package dev.keliver.gradle

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A PNG, JPEG or WebP file as its header describes it. The hosts read the same headers (`PictureHeader`, keliver-compose-core-composeui):
 * what passes here is drawn there.
 */
internal class PictureFile(
  val width: Int,
  val height: Int,
  /** Why the two platforms would not draw it alike, as the end of a sentence; null when they do. */
  val problem: String?,
) {
  companion object {
    /** Null when [bytes] is none of the three. */
    fun read(bytes: ByteArray): PictureFile? = try {
      when {
        bytes.size > 24 && bytes.be32(0) == 0x89504E47.toInt() && bytes.be32(4) == 0x0D0A1A0A && bytes.ascii(12) == "IHDR" ->
          PictureFile(bytes.be32(16), bytes.be32(20), null)

        bytes.size > 3 && bytes.be16(0) == 0xFFD8 && bytes.u8(2) == 0xFF -> jpeg(bytes)

        bytes.size > 25 && bytes.ascii(0) == "RIFF" && bytes.ascii(8) == "WEBP" -> webp(bytes)

        else -> null
      }?.takeIf { it.width > 0 && it.height > 0 }
    } catch (_: IndexOutOfBoundsException) {
      null // Cut off.
    }

    private fun jpeg(b: ByteArray): PictureFile? {
      var at = 2
      var problem: String? = null
      while (true) {
        if (b.u8(at) != 0xFF) return null
        when (val marker = b.u8(at + 1)) {
          0xFF -> at++

          0x01, in 0xD0..0xD8 -> at += 2

          0xD9, 0xDA -> return null

          0xC4, 0xC8, 0xCC -> at += 2 + b.be16(at + 2)

          in 0xC0..0xCF -> return PictureFile(b.be16(at + 7), b.be16(at + 5), problem)

          else -> {
            if (marker == 0xE1 && orientation(b, at + 4) !in 0..1) {
              problem = "is stored turned or mirrored, with a note that says so (EXIF orientation), which Android and iOS do not read alike. Save it upright"
            }
            at += 2 + b.be16(at + 2).also { if (it < 2) return null }
          }
        }
      }
    }

    /** The EXIF orientation of the APP1 segment whose content is [at]; 0 when it has none. */
    private fun orientation(b: ByteArray, at: Int): Int {
      if (at + 14 > b.size || b.ascii(at) != "Exif") return 0
      val start = at + 6
      val tiff = ByteBuffer.wrap(b).order(if (b.u8(start) == 'I'.code) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
      val directory = start + tiff.getInt(start + 4)
      if (directory < start || directory + 2 > b.size) return 0
      for (i in 0 until tiff.getShort(directory)) {
        val entry = directory + 2 + i * 12
        if (entry + 12 > b.size) return 0
        if (tiff.getShort(entry).toInt() == 0x0112) return tiff.getShort(entry + 8).toInt()
      }
      return 0
    }

    private fun webp(b: ByteArray): PictureFile? = when (b.ascii(12)) {
      "VP8X" -> PictureFile(
        b.le24(24) + 1,
        b.le24(27) + 1,
        when {
          b.u8(20) and 0x02 != 0 -> "is an animation, of which only the first frame could be drawn. Save one frame"
          b.u8(20) and 0x08 != 0 -> exifOfWebp(b)
          else -> null
        },
      )

      "VP8L" -> if (b.u8(20) == 0x2F) {
        val bits = b.le24(21) or (b.u8(24) shl 24)
        PictureFile((bits and 0x3FFF) + 1, ((bits ushr 14) and 0x3FFF) + 1, null)
      } else {
        null
      }

      "VP8 " -> if (b.u8(23) == 0x9D && b.u8(24) == 0x01 && b.u8(25) == 0x2A) {
        PictureFile(b.le24(26) and 0x3FFF, (b.u8(28) or (b.u8(29) shl 8)) and 0x3FFF, null)
      } else {
        null
      }

      else -> null
    }

    private fun exifOfWebp(b: ByteArray): String? {
      var at = 12
      while (at + 8 <= b.size) {
        if (b.ascii(at) == "EXIF") {
          // With or without JPEG's "Exif\0\0" in front.
          val content = if (b.size >= at + 12 && b.ascii(at + 8) == "Exif") at + 8 else at + 2
          val turned = if (content == at + 8) orientation(b, content) else orientation("Exif\u0000\u0000".toByteArray() + b.copyOfRange(at + 8, b.size), 0)
          return if (turned in 0..1) null else "is stored turned or mirrored (EXIF orientation), which Android and iOS do not read alike. Save it upright"
        }
        val length = b.le24(at + 4) or (b.u8(at + 7) shl 24)
        if (length < 0) return null
        at += 8 + length + (length and 1)
      }
      return null
    }

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF
    private fun ByteArray.be16(at: Int) = (u8(at) shl 8) or u8(at + 1)
    private fun ByteArray.be32(at: Int) = (be16(at) shl 16) or be16(at + 2)
    private fun ByteArray.le24(at: Int) = u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16)
    private fun ByteArray.ascii(at: Int) = String(this, at, 4, Charsets.ISO_8859_1)
  }
}
