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
@file:OptIn(EngineApi::class)

package dev.keliver.gradle

import app.cash.zipline.EngineApi
import app.cash.zipline.loader.DefaultFreshnessCheckerNotFresh
import app.cash.zipline.loader.LoadResult
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineHttpClient
import app.cash.zipline.loader.ZiplineLoader
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsOnly
import assertk.assertions.isEqualTo
import java.io.File
import java.util.Base64
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome.UP_TO_DATE
import org.junit.Test

/** A whole guest with pictures (the `pictures` fixture), through the published plugin, Zipline's compiler and Zipline's loader. */
class PicturesFixtureTest {
  // Under build/, at the same depth as src/test/fixture/pictures: the fixture finds the repository by its relative place.
  private val fixture = File("build/fixtures/run/pictures")
  private val drawables = File(fixture, "src/jsMain/composeResources")

  @Test fun theBundleCarriesEachPictureAsAModuleAndTheGuestHasTheirNames() {
    File("src/test/fixture/pictures").run {
      fixture.deleteRecursively()
      copyRecursively(fixture)
    }
    val bar = drawables.resolve("drawable-xxhdpi/gold-bar.png").written(picture("png", 300, 150))
    val small = drawables.resolve("drawable/gold-bar.png").written(picture("png", 100, 50))
    val receipt = drawables.resolve("drawable/receipt.jpg").written(picture("jpg", 20, 10))

    compile("Production")
    val first = Loaded("Production")
    assertThat(first.drawn).isEqualTo("gold_bar ${bar.sha()} 100 x 50, receipt ${receipt.sha()} 20 x 10")
    // The densest gold bar only, and each file as it is.
    assertThat(first.files).containsOnly(bar.sha() to bar.toByteString(), receipt.sha() to receipt.toByteString())
    assertThat(first.pictureModules.size).isEqualTo(2)
    check(small.sha() !in first.files)

    // An update that changes one picture and the code: the other picture's module is the one a phone has already.
    val newReceipt = drawables.resolve("drawable/receipt.jpg").written(picture("jpg", 40, 10))
    File(fixture, "src/jsMain/kotlin/example/guest/Main.kt").run { writeText(readText().replace("}, \$", "} and \$")) }
    compile("Production")
    val second = Loaded("Production")
    assertThat(second.drawn).isEqualTo("gold_bar ${bar.sha()} 100 x 50 and receipt ${newReceipt.sha()} 40 x 10")
    assertThat(second.files.keys).containsOnly(bar.sha(), newReceipt.sha())
    assertThat((first.pictureModules intersect second.pictureModules).size).isEqualTo(1)

    // Nothing changed: nothing is done, and the configuration cache holds it.
    val again = compile("Production")
    assertThat(listOf(":keliverPictures", compileTask("Production")).map { again.task(it)!!.outcome }).containsExactly(UP_TO_DATE, UP_TO_DATE)

    // What a screen's author runs all day.
    compile("Development")
    assertThat(Loaded("Development").drawn).isEqualTo(second.drawn)

    // And what no host would draw fails the build.
    drawables.resolve("drawable/logo.svg").written("<svg/>".toByteArray())
    assertThat(runner(compileTask("Production")).buildAndFail().output).contains("drawable/logo.svg is a vector")
  }

  private fun compileTask(mode: String) = ":compile${mode}ExecutableKotlinJsZipline"

  private fun compile(mode: String) = runner(compileTask(mode)).build()

  private fun runner(task: String): GradleRunner {
    File("../gradle/wrapper").copyRecursively(File(fixture, "gradle/wrapper"), true)
    return GradleRunner.create()
      .withProjectDir(fixture)
      .withArguments(task, "--no-build-cache", "--configuration-cache", "--stacktrace", "-PredwoodVersion=$redwoodVersion")
      .withDebug(true) // Do not use a daemon.
  }

  private fun File.written(bytes: ByteArray): ByteArray {
    parentFile.mkdirs()
    writeBytes(bytes)
    return bytes
  }

  private fun ByteArray.sha() = toByteString().sha256().hex()

  /** The bundle of [mode], loaded and run as a host does. */
  private inner class Loaded(mode: String) {
    private val bundle = File(fixture, "build/zipline/$mode")
    val drawn: String
    val files: Map<String, ByteString>

    /** Each picture's module as the manifest names it: url and sha256. */
    val pictureModules: Set<String> =
      Regex("\"\\./keliver-file-[0-9a-f]{32}\\.js\":\\s*\\{[^}]*}").findAll(bundle.resolve("manifest.zipline.json").readText()).map { it.value }.toSet()

    init {
      val thread = Executors.newSingleThreadExecutor { Thread(null, it, "zipline", 8L * 1024 * 1024) }.asCoroutineDispatcher()
      val client = object : ZiplineHttpClient() {
        override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
          bundle.resolve(url.substringAfterLast('/')).readBytes().toByteString()
      }
      val (text, listed) = runBlocking {
        val loader = ZiplineLoader(thread, ManifestVerifier.NO_SIGNATURE_CHECKS, client)
        val result = loader.loadOnce("guest", DefaultFreshnessCheckerNotFresh, "https://guest.invalid/manifest.zipline.json")
        val zipline = (result as? LoadResult.Success)?.zipline ?: error("the guest did not load: $result")
        withContext(thread) {
          try {
            fun get(expression: String) = zipline.quickJs.evaluate(expression) as String
            get("globalThis.drawn") to
              get("Object.keys(globalThis.keliverFiles).join()").split(',').associateWith { get("globalThis.keliverFiles['$it']") }
          } finally {
            zipline.close()
          }
        }
      }
      thread.close()
      drawn = text
      files = listed.mapValues { (_, base64) -> Base64.getDecoder().decode(base64).toByteString() }
    }
  }
}
