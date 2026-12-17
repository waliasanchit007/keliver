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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GradleBuildLockTest {
  /** A publish (holds the lock) and a preview rebuild never run Gradle at the same time. */
  @Test fun aPreviewBuildWaitsForAPublishInFlight() {
    val repo = createTempDirectory("portal-lock").toFile()
    val ran = AtomicInteger(0)
    val publishStarted = CountDownLatch(1)
    val releasePublish = CountDownLatch(1)

    val publish = thread {
      GradleBuildLock.withLock {
        publishStarted.countDown()
        releasePublish.await(10, TimeUnit.SECONDS)
      }
    }
    assertTrue(publishStarted.await(10, TimeUnit.SECONDS))

    val runner = PreviewDistributionRunner(repo, PortalConfig(previewDist = "dist", previewServeDir = "live")) { _, _ ->
      ran.incrementAndGet()
      File(repo, "dist").mkdirs()
      PreviewDistributionRunner.CommandResult(1, "stop here")
    }
    val preview = thread { runner.build { false } }

    Thread.sleep(400)
    assertEquals(0, ran.get(), "the preview build started Gradle while a publish held the lock")
    releasePublish.countDown()
    publish.join(10_000)
    preview.join(10_000)
    assertEquals(1, ran.get(), "the preview build ran after the publish finished")
  }

  /** A newer edit cancels a preview build that is still queued behind a publish. */
  @Test fun aCancelledPreviewBuildGivesUpWhileWaiting() {
    val repo = createTempDirectory("portal-lock").toFile()
    val held = CountDownLatch(1)
    val release = CountDownLatch(1)
    val publish = thread {
      GradleBuildLock.withLock {
        held.countDown()
        release.await(10, TimeUnit.SECONDS)
      }
    }
    assertTrue(held.await(10, TimeUnit.SECONDS))
    val executed = AtomicBoolean(false)
    val runner = PreviewDistributionRunner(repo, PortalConfig()) { _, _ ->
      executed.set(true)
      PreviewDistributionRunner.CommandResult(0, "")
    }
    val cancelled = AtomicBoolean(false)
    val result = AtomicReference<String?>("unset")
    val preview = thread { result.set(runner.build { cancelled.get() }) }
    Thread.sleep(300)
    cancelled.set(true)
    preview.join(10_000)
    release.countDown()
    publish.join(10_000)
    assertEquals("cancelled", result.get())
    assertFalse(executed.get())
  }
}
