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
@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.loader.DefaultFreshnessCheckerNotFresh
import app.cash.zipline.loader.LoadResult
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineHttpClient
import app.cash.zipline.loader.ZiplineLoader
import dev.keliver.ui.BackGestureEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.ByteString
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * [BackGestureHostTest]'s gesture through a real Zipline: a compiled guest (keliver-bridge-fixture-guest's BackGestureUi) asks a real
 * [TreehouseAppContent] for the back gesture, and every call and event crosses to QuickJS as it does on a device. The call ids and the
 * event's JSON are what an installed 0.5.0 host is held to by every later bundle.
 */
class BackGestureZiplineTest {
  @Test
  fun aCompiledGuestIsToldOfAGestureTakenBackAndOfOneThatIsABack() = runTest {
    val guestDir = checkNotNull(System.getProperty("keliver.fixtureGuestDir")) { "run through Gradle's jvmTest" }.toPath()
    val loader = ZiplineLoader(StandardTestDispatcher(testScheduler), ManifestVerifier.NO_SIGNATURE_CHECKS, Files(guestDir))
    val result = loader.loadOnce("fixture-guest", DefaultFreshnessCheckerNotFresh, "https://fixture.invalid/manifest.zipline.json")
    val zipline = (result as? LoadResult.Success)?.zipline ?: error("the guest did not load: $result")
    try {
      val ui = zipline.take<ZiplineTreehouseUi>("backGestureUi")
      onAHost(ui) { callback ->
        callback.handleOnBackStarted(BackGestureEvent(0f, BackGestureEvent.EDGE_LEFT, x = 1.5f, y = 200f))
        runCurrent()
        callback.handleOnBackProgressed(BackGestureEvent(0.25f, BackGestureEvent.EDGE_LEFT, x = 40.5f, y = 210f))
        runCurrent()
        callback.handleOnBackCancelled()
        runCurrent()
        // A back with no touch: no place.
        callback.handleOnBackStarted(BackGestureEvent(0f, BackGestureEvent.EDGE_NONE))
        runCurrent()
        callback.handleOnBackProgressed(BackGestureEvent(0.5f, BackGestureEvent.EDGE_NONE))
        runCurrent()
        callback.handleOnBackPressed()
        runCurrent()
        assertEquals(
          listOf(
            "started 0 edge 0 (1.5, 200)",
            "progressed 0.25 edge 0 (40.5, 210)",
            "cancelled",
            "started 0 edge 2 (null, null)",
            "progressed 0.5 edge 2 (null, null)",
            "pressed",
          ),
          ui.snapshotState()!!.content.lines(),
        )
      }
    } finally {
      zipline.close()
    }
  }

  /** Serves the guest's development build from disk, by file name. */
  private class Files(private val dir: Path) : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
      FileSystem.SYSTEM.read(dir / url.substringAfterLast('/')) { readByteString() }
  }
}
