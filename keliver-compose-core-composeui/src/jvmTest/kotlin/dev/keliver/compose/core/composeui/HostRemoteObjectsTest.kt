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
@file:OptIn(ExperimentalTestApi::class, RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * MS4-51b slice 2a, review of #451 (M1): the registry of remote objects is the ROOT's, not the outermost `ScopedChildren`'s.
 * Production roots are `ComposeWidgetChildren`, whose top-level containers each render their slots through a `ScopedChildren`:
 * a state bound in one slot (a `Scaffold`'s content) must reach a form in a sibling slot (its `topBar`), and two roots must not
 * meet (every guest's first object is `r1`).
 */
class HostRemoteObjectsTest {
  private class Swipe(val progress: MutableState<Float>)

  private val dispatcher = object : RemoteDispatcher<Swipe> {
    override val hasPerFrameMembers: Boolean get() = true
    override fun read(state: Swipe, member: Int): JsonElement? = null
    override suspend fun invoke(state: Swipe, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = null
    override fun readFloat(state: Swipe, member: Int): Float = if (member == 1) state.progress.value else Float.NaN
  }

  /** A dispatcher of a class without per-frame members (a focus requester's): it never registers. */
  private val plain = object : RemoteDispatcher<Swipe> {
    override fun read(state: Swipe, member: Int): JsonElement? = null
    override suspend fun invoke(state: Swipe, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = null
  }

  private fun wire(id: String, type: Int = 9) = RemoteObjectWire(id, type, JsonObject(emptyMap()), emptyList(), emptyList())

  @Composable
  private fun Bound(id: String, state: Swipe, d: RemoteDispatcher<Swipe> = dispatcher) = RemoteHost(wire(id), state, d) {}

  @Test fun aFormInASiblingSlotReadsTheStateBoundInAnother() = runComposeUiTest {
    val swipe = Swipe(mutableFloatStateOf(0.25f))
    var seen = Float.NaN
    setContent {
      // One root (what `ComposeWidgetChildren.Render` provides); two sibling slots below it, neither a registry owner.
      CompositionLocalProvider(LocalRootObjects provides RootObjects()) {
        Column {
          val read = hostRemoteReader()
          seen = read("r1", 9, 1)
          Column { Bound("r1", swipe) }
        }
      }
    }
    waitForIdle()
    assertEquals(0.25f, seen, "the form in the first slot reads the state bound in the second")
  }

  @Test fun twoRootsNeverShareAnId() = runComposeUiTest {
    val first = Swipe(mutableFloatStateOf(0.1f))
    var seenInSecond = Float.NaN
    var seenInFirst = Float.NaN
    setContent {
      Column {
        CompositionLocalProvider(LocalRootObjects provides RootObjects()) {
          Bound("r1", first)
          seenInFirst = hostRemoteReader()("r1", 9, 1)
        }
        CompositionLocalProvider(LocalRootObjects provides RootObjects()) {
          // The second guest has no `r1` of this class: a miss is NaN (the form's fallback), never the first guest's object.
          seenInSecond = hostRemoteReader()("r1", 9, 1)
        }
      }
    }
    waitForIdle()
    assertEquals(0.1f, seenInFirst)
    assertTrue(seenInSecond.isNaN(), "a miss in another root is not answered from elsewhere: $seenInSecond")
  }

  @Test fun onlyAClassWithPerFrameMembersRegisters() = runComposeUiTest {
    val swipe = Swipe(mutableFloatStateOf(0.5f))
    var seen = 1f
    setContent {
      CompositionLocalProvider(LocalRootObjects provides RootObjects()) {
        Bound("r1", swipe, plain)
        seen = hostRemoteReader()("r1", 9, 1)
      }
    }
    waitForIdle()
    assertTrue(seen.isNaN(), "a class with no per-frame members is not in the registry: $seen")
  }

  @Test fun anEntryLeavesWithItsWidgetAndOnlyItself() = runComposeUiTest {
    val swipe = Swipe(mutableFloatStateOf(0.5f))
    val shown = mutableStateOf(true)
    var seen = Float.NaN
    setContent {
      CompositionLocalProvider(LocalRootObjects provides RootObjects()) {
        if (shown.value) Bound("r1", swipe)
        seen = hostRemoteReader()("r1", 9, 1)
      }
    }
    waitForIdle()
    assertEquals(0.5f, seen)
    shown.value = false
    waitForIdle()
    assertTrue(seen.isNaN(), "the widget left, so did its entry: $seen")
  }
}
