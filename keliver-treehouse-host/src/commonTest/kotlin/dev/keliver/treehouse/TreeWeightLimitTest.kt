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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class, KeliverFrameMarksApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dev.keliver.protocol.Change
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.host.TreeWeights
import dev.keliver.widget.KeliverFrameWidgetApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import okio.FileSystem

/**
 * One limit for one screen: the live adapter, the recorder's fold and the replay of a cached frame all take
 * [TreeWeightLimit.current], so a frame recorded under it is replayed under it, and one past it is never recorded.
 */
class TreeWeightLimitTest {
  private val parent = scratchDirectory()

  @AfterTest fun cleanUp() {
    TreeWeightLimit.resetForTest()
    FileSystem.SYSTEM.deleteRecursively(parent, mustExist = false)
  }

  private val rules = testRecordingRules(
    replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
    knownWidgetProperties = TestSchema.knownWidgetProperties,
  )

  private val store = FrameStore(FileSystem.SYSTEM, parent / "frames", "build-1", FakeFrameClock(), SequentialRandom().bytes)
    .also { it.session("user-1") }

  private fun recorder() = FrameRecorder(
    rules = rules,
    store = store,
    cacheName = CACHE,
    key = { baseKey },
    widgets = { emptyMap() },
    entryPolicy = HiddenEntryPolicy.NothingHidden,
    navigation = { _, _ -> false },
    contentVisible = { true },
    writer = FrameWriteExecutor.Inline,
  ).also { it.listeningProvided() }

  /** [boxes] boxes inside each other under the root, the first one marked ready: weight (boxes + 1) * 14 + 3. */
  private fun chain(boxes: Int): List<Change> {
    val changes = mutableListOf<Change>()
    for (id in 1..boxes) changes += create(id, TestSchema.BOX)
    changes += modifier(1, cachedFrameElement("whole", ready = true))
    for (id in 2..boxes) changes += add(id - 1, 1, id, 0)
    changes += addRoot(1)
    return changes
  }

  /** 50 boxes: 717, between the limit of a default iPhone stack (559) and that of an 8 MB one (1,134). */
  private val between = chain(50)

  @Test fun aTreeBetweenTheLimitsIsRecordedAndReplayedUnderTheLargeOne() {
    TreeWeightLimit.setFromSpec(TreeWeights.MAX_TREE_WEIGHT, "test")
    val live = TestHost()
    val recorder = recorder()
    recorder.onBatch(between) { live.apply(between) }
    recorder.laidOut()
    assertThat(recorder.recording is FrameRecording.Written).isTrue()

    val frame = (store.read(CACHE, baseKey) as FrameRead.Hit).frame
    // The replay's adapter takes the same limit: nothing is refused.
    TestHost().apply(frame.snapshot.changes)
    // Under the small limit the same frame (written from the bottom up, the root's Add last) would be refused at its replay: why
    // the limit must be one.
    assertFailsWith<IllegalArgumentException> { TestHost(TreeWeights.forStackBytes(null)).apply(frame.snapshot.changes) }
  }

  @Test fun underTheSmallLimitTheSameTreeIsNotRecorded() {
    TreeWeightLimit.setFromSpec(TreeWeights.forStackBytes(1_032_192), "test")
    val live = TestHost()
    val recorder = recorder()
    // The live adapter refuses it (the guest's session ends), and the fold does not follow it.
    assertFailsWith<IllegalArgumentException> { recorder.onBatch(between) { live.apply(between) } }
    recorder.batchApplied()
    recorder.laidOut()
    assertThat((recorder.recording as FrameRecording.Skipped).reason).isEqualTo("inconsistent")
    assertThat(store.read(CACHE, baseKey)).isInstanceOf<FrameRead.Miss>()
  }

  @Test fun theLimitIsFixedOnceForTheProcess() {
    TreeWeightLimit.setFromSpec(700, "first")
    assertThat(TreeWeightLimit.current()).isEqualTo(700)
    // The same value from a Spec is accepted silently; another keeps the one in use and returns one line for the log.
    assertThat(TreeWeightLimit.setFromSpec(700, "same")).isNull()
    assertThat(TreeWeightLimit.setFromSpec(701, "other")).isEqualTo(
      "TreehouseApp.Spec.maxTreeWeight of other is 701, but this process already draws with 700 (read from the UI thread's " +
        "stack, or named by another app's Spec) and keeps it. Create the app before any screen is drawn, and give every app " +
        "the same value",
    )
    assertThat(TreeWeightLimit.current()).isEqualTo(700)
  }

  @Test fun aStackThatCannotBeReadAnswersTheSmallLimitWithoutFixingIt() {
    val first = TreeWeightLimit.current()
    if (uiThreadStackBytes() == null) {
      // The JVM, or a thread that is not the UI thread: 559, and an app created later still names the process's value.
      assertThat(first).isEqualTo(TreeWeights.forStackBytes(null))
      assertThat(TreeWeightLimit.setFromSpec(TreeWeights.MAX_TREE_WEIGHT, "later")).isNull()
      assertThat(TreeWeightLimit.current()).isEqualTo(TreeWeights.MAX_TREE_WEIGHT)
    } else {
      // A UI thread whose stack is read: fixed by the first call.
      assertThat(TreeWeightLimit.setFromSpec(first + 1, "later")).isNotNull()
      assertThat(TreeWeightLimit.current()).isEqualTo(first)
    }
  }

  @Test fun aLimitThatIsNotPositiveIsRefused() {
    for (value in listOf(0, -1, Int.MIN_VALUE)) {
      assertThat(assertFailsWith<IllegalArgumentException> { TreeWeightLimit.setFromSpec(value, "app") }.message!!)
        .contains("TreehouseApp.Spec.maxTreeWeight of app is $value; it must be positive")
    }
  }

  @Test fun theFormulaIsHalfTheStack() {
    assertThat(TreeWeights.forStackBytes(1_032_192)).isEqualTo(559)
    assertThat(TreeWeights.forStackBytes(null)).isEqualTo(559)
    assertThat(TreeWeights.forStackBytes(2_091_095)).isEqualTo(1_133)
    assertThat(TreeWeights.forStackBytes(2_091_096)).isEqualTo(1_134)
    assertThat(TreeWeights.forStackBytes(8_388_608)).isEqualTo(1_134)
    assertThat(TreeWeights.forStackBytes(0)).isEqualTo(1)
  }
}
