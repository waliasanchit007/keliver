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
@file:OptIn(ExperimentalCoilApi::class)

package dev.keliver.image

import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkClient
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.NetworkResponseBody
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.Source
import okio.Timeout
import okio.buffer

/** A grey PNG whose header names [width] x [height]; its pixels are written only when there are few of them. */
internal fun png(width: Int, height: Int): ByteString {
  val rows = Buffer()
  if (width.toLong() * height <= 10_000) {
    repeat(height) {
      rows.writeByte(0)
      repeat(width) { rows.writeByte(0x80) }
    }
  }
  val raw = rows.readByteArray()
  // zlib with one stored (not compressed) block.
  val pixels = Buffer().writeByte(0x78).writeByte(0x01).writeByte(1).writeShortLe(raw.size).writeShortLe(raw.size.inv()).write(raw)
  var a = 1
  var b = 0
  for (byte in raw) {
    a = (a + (byte.toInt() and 0xff)) % 65521
    b = (b + a) % 65521
  }
  pixels.writeShort(b).writeShort(a)
  val header = Buffer().writeInt(width).writeInt(height).writeByte(8).writeByte(0).writeByte(0).writeByte(0).writeByte(0)
  return Buffer().writeByte(0x89).writeUtf8("PNG\r\n").writeByte(0x1a).writeUtf8("\n")
    .chunk("IHDR", header).chunk("IDAT", pixels).chunk("IEND", Buffer()).readByteString()
}

private fun Buffer.chunk(type: String, data: Buffer): Buffer {
  val body = type.encodeUtf8().toByteArray() + data.readByteArray()
  var crc = -1
  for (byte in body) {
    crc = crc xor (byte.toInt() and 0xff)
    repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1 }
  }
  return writeInt(body.size - 4).write(body).writeInt(crc.inv())
}

/** Answers every request with [content]; [read] counts the bytes that were taken from it. */
internal class FakeClient(private val content: ByteString, private val sayLength: Boolean = true) : NetworkClient {
  var read = 0L

  override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (response: NetworkResponse) -> T): T {
    val bytes = Buffer().write(content)
    val counted = object : Source {
      // At most 1 KiB at a time, as a network gives it.
      override fun read(sink: Buffer, byteCount: Long): Long = bytes.read(sink, minOf(byteCount, 1024L)).also { if (it > 0) read += it }

      override fun timeout() = Timeout.NONE

      override fun close() = Unit
    }
    val headers = NetworkHeaders.Builder().apply { if (sayLength) set("Content-Length", content.size.toString()) }.build()
    return block(NetworkResponse(code = 200, headers = headers, body = NetworkResponseBody(counted.buffer())))
  }
}
