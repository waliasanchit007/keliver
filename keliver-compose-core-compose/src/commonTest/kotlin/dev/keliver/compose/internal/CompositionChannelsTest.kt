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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.tooling.CompositionGroup
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType
import dev.keliver.compose.ui.platform.PlatformApi
import dev.keliver.compose.ui.platform.rememberPlatformApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A composition's channels leave no trace once nothing uses them, also when the composition is disposed with commands unsent. */
class CompositionChannelsTest {
  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
    override fun remove(index: Int, count: Int) = Unit
  }

  @AfterTest fun forget() = ChannelHolder.reset()

  @Test fun aDisposedCompositionReleasesItsChannelsAndTheirCommands() = runTest {
    val recomposer = Recomposer(coroutineContext + BroadcastFrameClock())
    val composition = Composition(NoNodes(), recomposer)
    var api: PlatformApi? = null
    composition.setContent { api = rememberPlatformApi() }
    assertEquals(1, ChannelHolder.size)
    api!!.performHapticFeedback(HapticFeedbackType.Confirm)
    val remote = ChannelHolder.published.values.single().platform!!.remote
    assertTrue(remote.hasPending)
    composition.dispose()
    assertEquals(0, ChannelHolder.size, "no scope is kept")
    assertTrue(!remote.hasPending, "its commands go with it")
    recomposer.cancel()
  }

  /** A page of an app, 221 groups deep, ended with "InternalError: stack overflow" on a phone when its loading state was replaced (0.5.0). */
  @Test fun aCompositionOfAnyDepthIsWalkedWithoutUsingTheStack() {
    var tree = Group(0, emptyList())
    for (key in 1..200_000) tree = Group(key, listOf(tree))
    var seen = 0
    forEachGroup(listOf(tree)) { seen++ }
    assertEquals(200_001, seen)
  }

  @Test fun parentsAreVisitedBeforeTheirContentsAndSiblingsInOrder() {
    val seen = mutableListOf<Any>()
    val first = Group(1, listOf(Group(2, listOf(Group(3, emptyList()))), Group(4, emptyList())))
    forEachGroup(listOf(first, Group(5, emptyList()))) { seen += it.key }
    assertEquals(listOf<Any>(1, 2, 3, 4, 5), seen)
  }

  private class Group(override val key: Any, override val compositionGroups: Iterable<CompositionGroup>) : CompositionGroup {
    override val sourceInfo: String? get() = null
    override val node: Any? get() = null
    override val data: Iterable<Any?> get() = emptyList()
    override val isEmpty: Boolean get() = false
  }
}
