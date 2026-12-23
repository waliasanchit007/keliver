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

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import okio.Path.Companion.toPath
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.posix.getenv

/**
 * The simulator runs the test binary as a host process, so it can write into the module's build
 * directory. The test task passes the directory (`SIMCTL_CHILD_GATE_IOS_ARTIFACTS`, which simctl
 * hands to the child as `GATE_IOS_ARTIFACTS`); without it, artifacts are skipped.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual fun writeArtifact(path: String, bytes: ByteArray) {
  val root = getenv("GATE_IOS_ARTIFACTS")?.toKString() ?: run {
    println("no GATE_IOS_ARTIFACTS: not writing $path")
    return
  }
  val file = "$root/$path"
  NSFileManager.defaultManager.createDirectoryAtPath(file.substringBeforeLast('/'), true, null, null)
  val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
  if (!data.writeToFile(file, true)) println("could not write $file")
}

/**
 * PerFrameTest's marker intercept on the simulator, where the guest runs as Kotlin/Native: its `Float.roundToInt()` is
 * `floor(x + 0.5f)`, which steps one ULP below 0.5 (0.49999997f + 0.5f rounds to 1f), and the rounded fit reads its intercept
 * from that step: 2.9802337E-8 instead of 0. Pixels are equal; the production guest (Kotlin/JS) steps exactly at 0.5.
 */
internal actual val markerInterceptPin: Float = 2.9802337E-8f

/**
 * MS4-05a (Q6): the generated corpus runs on the simulator only when the nightly asks for it
 * (`KELIVER_IOS_CORPUS=1` in the build's environment, passed on as `GATE_IOS_CORPUS`); a pull request's
 * simulator run keeps to the hand-written samples, and the corpus runs on the JVM per pull request.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun corpusEnabled(): Boolean = getenv("GATE_IOS_CORPUS")?.toKString() == "1"

/** The same checked-in list the JVM reads (`GATE_IOS_INPUTS` is the module directory; the build sets it). */
@OptIn(ExperimentalForeignApi::class)
internal actual fun expectedList(name: String): List<String> {
  val dir = getenv("GATE_IOS_INPUTS")?.toKString() ?: error("GATE_IOS_INPUTS is not set: the build passes the module directory")
  return okio.FileSystem.SYSTEM.read("$dir/$name".toPath()) { readUtf8() }.lines()
}

internal actual fun writePng(path: String, width: Int, height: Int, pixels: IntArray) {
  // BGRA in memory is an ARGB int written little-endian.
  val bytes = ByteArray(width * height * 4)
  for (i in pixels.indices) {
    val p = pixels[i]
    bytes[i * 4] = p.toByte()
    bytes[i * 4 + 1] = (p shr 8).toByte()
    bytes[i * 4 + 2] = (p shr 16).toByte()
    bytes[i * 4 + 3] = (p shr 24).toByte()
  }
  val image = Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), bytes, width * 4)
  val png = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: return println("could not encode $path")
  writeArtifact(path, png)
}

/** "ios", for HindiCorpusTest's artifact name. */
internal actual fun platformName(): String = "ios"
