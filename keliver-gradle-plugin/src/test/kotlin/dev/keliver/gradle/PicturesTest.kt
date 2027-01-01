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

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.messageContains
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import org.junit.Test

/** Which pictures a guest may have and what is refused, each with the way out (docs/COMPOSE_GENERATOR_DESIGN.md §61). */
class PicturesTest {
  private val dir = Files.createTempDirectory("pictures").toFile()

  private fun file(path: String, bytes: ByteArray) = File(dir, path).apply {
    parentFile.mkdirs()
    writeBytes(bytes)
  }

  private fun read(vararg files: File) = Pictures.read(files.toList()).map { "${it.name} ${it.widthDp} x ${it.heightDp} ${it.file.parentFile.name}" }

  private fun assertRefused(file: File, why: String) =
    assertFailure { Pictures.read(listOf(file)) }.isInstanceOf<Pictures.Refused>().messageContains(why)

  @Test fun theDirectorysDensityGivesTheSizeInDp() {
    val png = picture("png", 48, 24)
    for ((directory, size) in listOf(
      "drawable" to "48.0 x 24.0",
      "drawable-ldpi" to "64.0 x 32.0",
      "drawable-mdpi" to "48.0 x 24.0",
      "drawable-hdpi" to "32.0 x 16.0",
      "drawable-xhdpi" to "24.0 x 12.0",
      "drawable-xxhdpi" to "16.0 x 8.0",
      "drawable-xxxhdpi" to "12.0 x 6.0",
    )) {
      assertThat(read(file("$directory/a.png", png))).containsExactly("a $size $directory")
    }
  }

  @Test fun theDensestOfANameIsTaken() {
    val files = listOf("drawable", "drawable-xxhdpi", "drawable-hdpi").map { file("$it/a.png", picture("png", 30, 30)) }
    assertThat(read(*files.toTypedArray())).containsExactly("a 10.0 x 10.0 drawable-xxhdpi")
  }

  @Test fun namesBecomeIdentifiers() {
    val png = picture("png", 8, 8)
    assertThat(read(file("drawable/gold-bar.PNG", png), file("drawable/3d_coin.png", png)).map { it.substringBefore(' ') })
      .containsExactly("_3d_coin", "gold_bar")
    assertRefused(file("drawable/gold bar.png", png), "letters, digits, - and _ only")
    assertRefused(file("drawable/gold.bar.png", png), "letters, digits, - and _ only")
    assertRefused(file("drawable/_.png", png), "letters, digits, - and _ only")
  }

  @Test fun twoFilesOfOneNameAndDensityAreRefused() {
    val files = listOf(file("drawable/a-b.png", picture("png", 8, 8)), file("drawable/a_b.jpg", picture("jpg", 8, 8)))
    assertFailure { Pictures.read(files) }.messageContains("are both Res.drawable.a_b. Rename one.")
  }

  @Test fun whatIsNoPictureIsRefused() {
    assertRefused(file("drawable/a.xml", "<vector/>".toByteArray()), "is a vector, which a bundle carries as code")
    assertRefused(file("drawable/a.gif", "GIF89a".toByteArray()), "is no PNG, JPEG or WebP file, which is what composeResources/drawable takes")
    assertRefused(file("drawable/a.png", "GIF89a and more bytes than a header has".toByteArray()), "by its content, or is cut off")
    assertRefused(file("drawable/b.png", picture("png", 8, 8).copyOf(20)), "by its content, or is cut off")
    assertRefused(file("drawable/c.jpg", picture("jpg", 8, 8).copyOf(30)), "by its content, or is cut off")
  }

  @Test fun otherQualifiersAreRefused() {
    val png = picture("png", 8, 8)
    for (directory in listOf("drawable-dark", "drawable-fr", "drawable-dark-xxhdpi", "drawable-nodpi")) {
      assertRefused(file("$directory/a.png", png), "only the density is supported")
    }
  }

  @Test fun whatAHostWouldNotTakeIsRefused() {
    assertRefused(file("drawable/a.png", pngHeader(4000, 2001)), "4000 x 2001 pixels; a host takes 8000000")
    assertThat(read(file("drawable-xxxhdpi/b.png", pngHeader(4000, 2000)))).containsExactly("b 1000.0 x 500.0 drawable-xxxhdpi")
    assertRefused(file("drawable/c.png", pngHeader(5000, 10)), "0.1 to 4096 dp")
    assertRefused(file("drawable/d.png", picture("png", 8, 8) + ByteArray(4 * 1024 * 1024)), "more than 4194304 bytes")
  }

  @Test fun webPsOfAllThreeKindsAreRead() {
    // 300 x 200 each: VP8L's 14-bit sizes, VP8's, and VP8X's 24-bit ones.
    val lossless = webP("VP8L", 0x2F, 0x2B, 0xC1, 0x31, 0x00, 0, 0, 0, 0, 0)
    val lossy = webP("VP8 ", 0, 0, 0, 0x9D, 0x01, 0x2A, 0x2C, 0x01, 0xC8, 0x00)
    val extended = webP("VP8X", 0x10, 0, 0, 0, 0x2B, 0x01, 0x00, 0xC7, 0x00, 0x00)
    for (bytes in listOf(lossless, lossy, extended)) {
      assertThat(read(file("drawable/a.webp", bytes))).containsExactly("a 300.0 x 200.0 drawable")
    }
    assertRefused(file("drawable/a.webp", webP("VP8X", 0x02, 0, 0, 0, 0x2B, 0x01, 0x00, 0xC7, 0x00, 0x00)), "is an animation")
  }

  /** Android draws it turned and iOS as stored, or the other way round: nobody would see it in one of them. */
  @Test fun aPictureStoredTurnedIsRefused() {
    val jpeg = picture("jpg", 20, 10)
    fun withOrientation(value: Int): ByteArray {
      val tiff = "MM".toByteArray() + bytes(0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, value, 0, 0, 0, 0, 0, 0)
      val exif = "Exif".toByteArray() + bytes(0, 0) + tiff
      return jpeg.copyOf(2) + bytes(0xFF, 0xE1, 0, exif.size + 2) + exif + jpeg.copyOfRange(2, jpeg.size)
    }
    assertThat(read(file("drawable/a.jpg", withOrientation(1)))).containsExactly("a 20.0 x 10.0 drawable")
    assertRefused(file("drawable/a.jpg", withOrientation(6)), "EXIF orientation")
  }

  /** The hash of what a phone has already: the name and the text of a module depend on the picture alone. */
  @Test fun aPicturesModuleDependsOnThePictureAlone() {
    val png = picture("png", 8, 8)
    val one = Pictures.read(listOf(file("drawable/a.png", png))).single()
    val other = Pictures.read(listOf(file("drawable-hdpi/b.png", png))).single()
    assertThat(Pictures.moduleName(one.sha256)).isEqualTo(Pictures.moduleName(other.sha256))
    assertThat(Pictures.module(one)).isEqualTo(Pictures.module(other))
  }

  @Test fun theResPackageIsComposesOwn() {
    assertThat(Pictures.packageOfResClass("com.Example-Shop", "my-guest")).isEqualTo("com.example_shop.my_guest.generated.resources")
    assertThat(Pictures.packageOfResClass("", "3guest")).isEqualTo("_3guest.generated.resources")
  }

  private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

  private fun pngHeader(width: Int, height: Int) =
    bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13) + "IHDR".toByteArray() +
      bytes(0, 0, width shr 8, width, 0, 0, height shr 8, height, 8, 6, 0, 0, 0)

  private fun webP(kind: String, vararg content: Int) =
    "RIFF".toByteArray() + bytes(content.size + 12, 0, 0, 0) + "WEBP$kind".toByteArray() + bytes(content.size, 0, 0, 0) + bytes(*content)
}

/** A [width] x [height] picture with something in it. */
internal fun picture(format: String, width: Int, height: Int): ByteArray {
  val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
  for (x in 0 until width) for (y in 0 until height) image.setRGB(x, y, x * 7919 + y * 104729)
  return ByteArrayOutputStream().also { check(ImageIO.write(image, format, it)) }.toByteArray()
}
