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
@file:OptIn(
  androidx.compose.runtime.InternalComposeApi::class,
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
)

package dev.keliver.compose.internal

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.runtime.tooling.CompositionGroup
import dev.keliver.Modifier
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.ui.platform.rememberPlatformApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/**
 * What ONE MORE widget pays for its modifier chain, counted. Every widget with a modifier runs [rememberModifierEvents], and
 * on the A12 this function was most of what the core group cost more than the prototype (docs/GUEST_PROFILE.md): 6 groups, 5
 * walks and a state read for a chain that holds no event. A number that rises here is paid by every widget of every screen.
 */
class ModifierEventsCostTest {
  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private data class Wire(val value: Int) : Modifier.UnscopedElement

  /** A chain that counts how often it is walked. */
  private class Counted(private val chain: Modifier) : Modifier {
    var walks = 0

    override fun forEach(block: (Modifier.Element) -> Unit) {
      walks++
      chain.forEach(block)
    }

    override fun forEachScoped(block: (Modifier.ScopedElement) -> Unit) = chain.forEachScoped(block)
    override fun forEachUnscoped(block: (Modifier.UnscopedElement) -> Unit) = chain.forEachUnscoped(block)
  }

  private data class Cost(val groups: Int, val walks: Int, val reads: Int) {
    operator fun minus(other: Cost) = Cost(groups - other.groups, walks - other.walks, reads - other.reads)
  }

  private fun groups(of: Iterable<CompositionGroup>): Int = of.sumOf { 1 + groups(it.compositionGroups) }

  /** The first composition of [widgets] widgets with [chain]. */
  private fun TestScope.compose(widgets: Int, chain: Modifier): Cost {
    val counted = Counted(chain)
    val recomposer = Recomposer(coroutineContext + BroadcastFrameClock())
    val composition = Composition(NoNodes(), recomposer)
    var reads = 0
    var data: CompositionData? = null
    Snapshot.observe(readObserver = { reads++ }) {
      composition.setContent {
        data = currentComposer.compositionData
        repeat(widgets) { rememberModifierEvents(counted) }
      }
    }
    val cost = Cost(groups(data!!.compositionGroups), counted.walks, reads)
    composition.dispose()
    recomposer.cancel()
    assertEquals(0, ChannelHolder.watched, "a disposed composition leaves no watcher")
    return cost
  }

  /** What the widget number [nth] of a composition adds. */
  private fun TestScope.widget(nth: Int, chain: Modifier): Cost = compose(nth, chain) - compose(nth - 1, chain)

  @AfterTest fun forget() = ChannelHolder.reset()

  @Test fun aWidgetWithNothingToSplitPaysOneGroupAndOneWalk() = runTest {
    assertEquals(Cost(groups = 1, walks = 1, reads = 0), widget(2, Modifier then Wire(1) then Wire(2)))
    assertEquals(Cost(groups = 1, walks = 1, reads = 0), widget(2, Modifier))
  }

  /** The second walk is the split's own, which builds the wire chain. */
  @Test fun aClickableWidgetPaysOneWalkMore() = runTest {
    val clickable = ModifierEventElement(lambda = {}) { Wire(it) }
    assertEquals(Cost(groups = 1, walks = 2, reads = 0), widget(2, Modifier then Wire(1) then clickable))
  }

  /** The composition's first widget watches its channels for all: the one read is of `ChannelHolder.published`. */
  @Test fun theFirstWidgetMakesTheOneRead() = runTest {
    assertEquals(1, widget(1, Modifier then Wire(1)).reads)
  }

  /** Decided by the element's type: a source nobody reads yet is subscribed to, as its first reader must run the widget again. */
  @Test fun aSourceNobodyReadsIsReadByItsWidget() = runTest {
    val cost = widget(2, Modifier then interactionReport(MutableInteractionSource()))
    assertTrue(cost.reads > 0, "$cost")
  }

  /** The first widget left with no channel in use, so nobody was there to be told of the disposal: the next composition forgets it. */
  @Test fun aDisposedCompositionWithoutAWatcherIsForgottenByTheNext() = runTest {
    val clock = BroadcastFrameClock()
    val recomposer = Recomposer(coroutineContext + clock)
    val job = launch(UnconfinedTestDispatcher(testScheduler) + clock, CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
    var first by mutableStateOf(true)
    val composition = Composition(NoNodes(), recomposer)
    composition.setContent {
      if (first) rememberModifierEvents(Modifier)
      rememberModifierEvents(Modifier)
    }
    first = false
    Snapshot.sendApplyNotifications()
    clock.sendFrame(0L)
    testScheduler.runCurrent()
    composition.dispose()
    val next = Composition(NoNodes(), recomposer)
    next.setContent { rememberModifierEvents(Modifier) }
    assertEquals(1, ChannelHolder.watched, "the living one's")
    next.dispose()
    recomposer.cancel()
    job.join()
  }

  /** The first widget leaves while a screen uses a channel: every other widget runs once more, and the first of them carries it. */
  @Test fun aWatcherThatLeavesHandsAChannelInUseToTheNextFirstWidget() = runTest {
    val clock = BroadcastFrameClock()
    val recomposer = Recomposer(coroutineContext + clock)
    val job = launch(UnconfinedTestDispatcher(testScheduler) + clock, CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
    var first by mutableStateOf(true)
    val composition = Composition(NoNodes(), recomposer)
    val carries = arrayOfNulls<Boolean>(3)
    composition.setContent {
      rememberPlatformApi()
      if (first) Carries { carries[0] = it }
      Carries { carries[1] = it }
      Carries { carries[2] = it }
    }
    fun frame(at: Long) {
      Snapshot.sendApplyNotifications()
      clock.sendFrame(at)
      testScheduler.runCurrent()
    }
    frame(0L)
    assertEquals(listOf<Boolean?>(true, false, false), carries.toList())
    first = false
    frame(1L)
    frame(2L)
    assertEquals(listOf<Boolean?>(true, true, false), carries.toList(), "the first of those that stay, and no other")
    composition.dispose()
    assertEquals(0, ChannelHolder.watched)
    recomposer.cancel()
    job.join()
  }

  /** Whether this widget's chain ends with the platform commands' wire: a chain of nothing else is empty without it. */
  @Composable
  private fun Carries(said: (Boolean) -> Unit) {
    val chain = rememberModifierEvents(Modifier).modifier
    var any = false
    chain.forEach { any = true }
    said(any)
  }
}
