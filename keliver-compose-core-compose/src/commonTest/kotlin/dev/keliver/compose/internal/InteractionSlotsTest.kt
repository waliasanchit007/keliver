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

package dev.keliver.compose.internal

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.tooling.CompositionData
import dev.keliver.compose.core.compose.ExtraInteractionImpl
import dev.keliver.compose.foundation.interaction.InteractionSource
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.interaction.collectIsPressedAsState
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Design §46b: what a guest `interactionSource` costs the widgets of a screen. */
class InteractionSlotsTest {
  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private class Guest(private val scope: TestScope, content: @Composable () -> Unit) {
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoNodes(), recomposer)
    private var frame = 0L

    init {
      scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
      composition.setContent(content)
      settle()
    }

    fun settle() {
      repeat(3) {
        Snapshot.sendApplyNotifications()
        scope.runCurrent()
        frame += 16_000_000L
        clock.sendFrame(frame)
        scope.runCurrent()
      }
    }

    fun close() {
      composition.dispose()
      recomposer.cancel()
    }
  }

  private val composed = mutableListOf<String>()
  private val splits = mutableMapOf<String, SplitModifier>()
  private var pressed = false

  /** A widget stub: what it reads recomposes it alone. */
  @Composable
  private fun Row(name: String, source: MutableInteractionSource) {
    val split = rememberModifierEvents(interactionReport(source))
    SideEffect {
      composed += name
      splits[name] = split
    }
  }

  @Composable
  private fun Reader(source: InteractionSource) {
    val now = source.collectIsPressedAsState().value
    SideEffect { pressed = now }
  }

  private fun hostSends(name: String, bits: Int) {
    val split = splits.getValue(name)
    split.modifier.forEach {
      if (it is ExtraInteractionImpl) {
        split.events!!(-1 - bits)
        split.events!!(it.onState)
      }
    }
  }

  @Test fun aReportRecomposesItsOwnWidgetNotTheOthersThatShareTheSource() = runTest {
    val source = MutableInteractionSource()
    val guest = Guest(this) {
      Reader(source)
      Row("a", source)
      Row("b", source)
      Row("c", source)
    }
    try {
      composed.clear()
      hostSends("b", 1)
      guest.settle()
      assertEquals(true, pressed)
      assertEquals(listOf("b"), composed)
      // A press on one row and a release on another: pressed while any of them is.
      hostSends("c", 1)
      hostSends("b", 0)
      guest.settle()
      assertEquals(true, pressed)
      hostSends("c", 0)
      guest.settle()
      assertEquals(false, pressed)
    } finally {
      guest.close()
    }
  }

  private fun CompositionData.groups(): Int = compositionGroups.sumOf { 1 + it.groups() }

  /** One group per widget was measured at about 0.4 ms per open: a chain with no source has none for it. */
  @Test fun aChainWithNoSourceHasNoSlotTableGroupForOne() = runTest {
    var data: CompositionData? = null
    val guest = Guest(this) {
      data = currentComposer.compositionData
      rememberModifierEvents(Modifier.padding(4.dp))
    }
    try {
      assertEquals(GROUPS_OF_A_PLAIN_CHAIN, data!!.groups())
    } finally {
      guest.close()
    }
  }

  private companion object {
    /**
     * The slot-table groups of a composition that is one `rememberModifierEvents` call with a plain modifier (Compose 1.12). That
     * widget is its composition's first, which also watches the channels; one more adds a single group (ModifierEventsCostTest).
     */
    const val GROUPS_OF_A_PLAIN_CHAIN = 13
  }
}
