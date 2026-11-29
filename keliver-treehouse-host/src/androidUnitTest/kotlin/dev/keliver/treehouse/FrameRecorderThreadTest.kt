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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameMarksApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dev.keliver.protocol.KeliverFrameMarksApi
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import okio.FileSystem

/**
 * The A3c review asked for one test with a real writer: a single-thread executor, as A4a's wiring
 * passes. The decision runs on the calling thread; the encode and the store write run on the writer's.
 */
class FrameRecorderThreadTest {
  private val parent = scratchDirectory()

  @AfterTest fun cleanUp() {
    FileSystem.SYSTEM.deleteRecursively(parent, mustExist = false)
  }

  @Test fun theWriteRunsOnTheWritersThreadAndTheOutcomeIsReportedFromIt() {
    val executor = Executors.newSingleThreadExecutor()
    try {
      val store = FrameStore(FileSystem.SYSTEM, parent / "frames", "build-1", FakeFrameClock(), SequentialRandom().bytes)
        .also { it.session("user-1") }
      val writerThreads = CopyOnWriteArrayList<Thread>()
      val listenerThreads = CopyOnWriteArrayList<Thread>()
      val writer = FrameWriteExecutor { task ->
        executor.execute {
          writerThreads += Thread.currentThread()
          task()
        }
      }
      val recorder = FrameRecorder(
        rules = testRecordingRules(
          replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
          knownWidgetProperties = TestSchema.knownWidgetProperties,
        ),
        store = store,
        cacheName = CACHE,
        key = { baseKey },
        widgets = { emptyMap() },
        entryPolicy = HiddenEntryPolicy.NothingHidden,
        navigation = { _, _ -> false },
        contentVisible = { true },
        writer = writer,
        listener = object : FrameRecorderListener {
          override fun written(bytes: Int) {
            listenerThreads += Thread.currentThread()
          }
        },
      )
      val host = TestHost()
      val batch = listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole", true)),
        create(2, TestSchema.TEXT),
        prop(2, TestSchema.TEXT, 1, str("hello")),
        add(1, 1, 2, 0),
        addRoot(1),
      )
      recorder.onBatch(batch) { host.apply(batch) }
      recorder.laidOut()

      executor.shutdown()
      assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
      assertThat(recorder.recording is FrameRecording.Written).isTrue()
      assertThat(writerThreads.size).isEqualTo(1)
      assertThat(writerThreads.single() !== Thread.currentThread()).isTrue()
      assertThat(listenerThreads.single()).isEqualTo(writerThreads.single())
      assertThat(store.read(CACHE, baseKey) is FrameRead.Hit).isTrue()
    } finally {
      executor.shutdownNow()
    }
  }
}
