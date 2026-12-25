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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalCoroutinesApi::class)

package dev.keliver.compose.foundation.lazy

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** One [LazyListState] on two lists at a time is the one state the host does not share: the log says it once, and only then. */
class ListStateOnTwoListsTest {
  private val said = mutableListOf<String>()
  private val sink = WireMismatches.sink

  @BeforeTest
  fun listen() {
    WireMismatches.reset()
    WireMismatches.sink = { said += it }
  }

  @AfterTest
  fun restore() {
    WireMismatches.sink = sink
    WireMismatches.reset()
  }

  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private var step by mutableIntStateOf(0)

  /** Composes [content] and shows its [steps] one after the other. */
  private fun TestScope.show(steps: Int, content: @Composable () -> Unit) {
    val clock = BroadcastFrameClock()
    val recomposer = Recomposer(coroutineContext + clock)
    val composition = Composition(NoNodes(), recomposer)
    backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
    composition.setContent(content)
    var frame = 0L
    repeat(steps) { shown ->
      step = shown
      repeat(3) {
        Snapshot.sendApplyNotifications()
        runCurrent()
        frame += 16_000_000L
        clock.sendFrame(frame)
        runCurrent()
      }
    }
    composition.dispose()
    recomposer.cancel()
  }

  @Test
  fun twoListsAtOnceAreSaidOnce() = runTest {
    val state = LazyListState()
    show(steps = 2) {
      rememberLazyWindow(state) { items(10) { } }
      rememberLazyWindow(state) { items(10) { } }
      if (step == 1) rememberLazyWindow(state) { items(10) { } }
    }
    assertEquals(1, said.size, "$said")
    assertContains(said.single(), "one LazyListState is on two lists")
  }

  /** `if (wide) LazyRow(state) else LazyColumn(state)`: one list at a time, which keeps its position. */
  @Test
  fun aListThatReplacesAnotherIsNotASecondOne() = runTest {
    val state = LazyListState()
    show(steps = 4) {
      if (step % 2 == 0) {
        rememberLazyWindow(state) { items(10) { } }
      } else {
        rememberLazyWindow(state) { items(20) { } }
      }
    }
    assertEquals(emptyList(), said)
  }
}
