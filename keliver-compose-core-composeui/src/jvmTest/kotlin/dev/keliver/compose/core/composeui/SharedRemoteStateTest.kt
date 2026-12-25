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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.remote.RemoteCommand
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import androidx.compose.foundation.ScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.foundation.gestures.animateScrollBy
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.Row as GuestRow
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.remote.ScrollByMembers
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertTrue
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Design §32.1: [hostedRemoteState] makes one real state for one guest state, and one widget speaks for it at a time. */
@OptIn(ExperimentalTestApi::class, RedwoodCodegenApi::class)
class SharedRemoteStateTest {
  private class Counter(val value: MutableIntState)

  /** Commands add one, and are counted: a command run twice would show. */
  private var ran = 0
  private var made = 0
  private val dispatcher = object : RemoteDispatcher<Counter> {
    override fun read(state: Counter, member: Int): JsonElement = JsonPrimitive(state.value.intValue)
    override suspend fun invoke(state: Counter, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement {
      ran++
      state.value.intValue++
      return JsonNull
    }
  }

  private fun wire(id: String = "r1", start: Int = 0, vararg commands: Int) =
    RemoteObjectWire(id, 9, JsonObject(mapOf("start" to JsonPrimitive(start))), listOf(1), commands.map { RemoteCommand(it, 1, JsonObject(emptyMap())) })

  private val states = HashMap<String, Counter>()
  private val reports = mutableListOf<Pair<String, RemoteReport>>()

  @Composable
  private fun Widget(name: String, wire: RemoteObjectWire) {
    states[name] = hostedRemoteState(wire, dispatcher, { reports += name to it }) { init ->
      remember {
        made++
        Counter(mutableIntStateOf((init().getValue("start") as JsonPrimitive).content.toInt()))
      }
    }
  }

  private fun answers(seq: Int) = reports.filter { seq in it.second.done }.map { it.first }

  private fun ComposeUiTest.root(content: @Composable () -> Unit) {
    setContent { CompositionLocalProvider(LocalRootObjects provides remember { RootObjects() }, content = content) }
    waitForIdle()
  }

  @Test fun twoWidgetsHaveOneStateAndOneOfThemRunsAndReports() = runComposeUiTest {
    var wire by mutableStateOf(wire())
    root {
      Widget("a", wire)
      Widget("b", wire)
    }
    assertSame(states["a"], states["b"])
    assertEquals(1, made)
    wire = wire(commands = intArrayOf(1))
    waitForIdle()
    assertEquals(1, ran)
    assertEquals(listOf("a"), answers(1))
    assertEquals(setOf("a"), reports.map { it.first }.toSet(), "one widget speaks for the state")
  }

  @Test fun theNextWidgetTakesOverAndRunsNothingAgain() = runComposeUiTest {
    var first by mutableStateOf(true)
    var wire by mutableStateOf(wire(commands = intArrayOf(1)))
    root {
      if (first) Widget("a", wire)
      Widget("b", wire)
    }
    val state = states["a"]
    assertEquals(1, ran)
    first = false // before the guest has taken the command off the wire
    waitForIdle()
    assertSame(state, states["b"])
    assertEquals(1, ran, "the command had run")
    assertEquals(listOf("a", "b"), answers(1), "its answer is said again: the first widget's may never have arrived")
    wire = wire(commands = intArrayOf(2))
    waitForIdle()
    assertEquals(2, ran)
    assertEquals(listOf("b"), answers(2))
    assertEquals(2, state!!.value.intValue)
  }

  @Test fun aWidgetThatTakesThePlaceOfAnotherKeepsTheStateAndOneThatComesLaterStartsFromTheGuests() = runComposeUiTest {
    var shown by mutableStateOf("a")
    var wire by mutableStateOf(wire(commands = intArrayOf(1)))
    root {
      when (shown) {
        "a" -> Widget("a", wire)
        "b" -> Widget("b", wire)
        "c" -> Widget("c", wire)
      }
    }
    shown = "b"
    waitForIdle()
    assertSame(states["a"], states["b"], "swapped in one frame")
    assertEquals(1, made)
    shown = ""
    waitForIdle()
    wire = wire(start = 5)
    shown = "c"
    waitForIdle()
    assertNotSame(states["a"], states["c"], "nothing showed it for a while: the guest's `init` says where it was")
    assertEquals(5, states["c"]!!.value.intValue)
  }

  @Test fun anotherGuestStateInTheSamePlaceIsAnotherState() = runComposeUiTest {
    var id by mutableStateOf("r1")
    root {
      Widget("a", wire(id))
      Widget("b", wire("r2", start = 7))
    }
    assertNotSame(states["a"], states["b"])
    id = "r2"
    waitForIdle()
    assertSame(states["b"], states["a"])
    assertEquals(7, states["a"]!!.value.intValue)
  }

  /** Run again by the next widget it would go the whole way from where it was cut. */
  @Test fun aRelativeScrollCutByATakeoverIsCancelled() = runComposeUiTest {
    var first by mutableStateOf(true)
    val by = RemoteCommand(1, ScrollByMembers.ANIMATE_SCROLL_BY, JsonObject(mapOf("value" to JsonPrimitive(100f))))
    val wire = RemoteObjectWire("r1", 1, JsonObject(emptyMap()), emptyList(), listOf(by))
    val scroll = ScrollState(0)
    val scrolls: @Composable (String) -> Unit = { name -> hostedRemoteState(wire, ScrollStateRemote, { reports += name to it }) { scroll } }
    mainClock.autoAdvance = false
    root {
      if (first) scrolls("a")
      scrolls("b")
    }
    mainClock.advanceTimeBy(100)
    val cut = scroll.value
    assertTrue(cut in 1..99, "on its way: $cut")
    first = false
    mainClock.advanceTimeBy(3000)
    assertTrue(scroll.value in cut..99, "from $cut to ${scroll.value}")
    assertEquals(listOf("b" to listOf(1)), reports.filter { it.second.cancelled.isNotEmpty() }.map { it.first to it.second.cancelled })
  }

  /** The same through the report of a `verticalScroll`, which is a modifier's. */
  @Test fun aColumnsRelativeScrollCutByATakeoverIsCancelled() = runComposeUiTest {
    var first by mutableStateOf(true)
    var result = "none"
    var at = 0
    val host = guestOnHost {
      val scroll = rememberScrollState()
      at = scroll.value
      LaunchedEffect(Unit) {
        result = try {
          "by ${scroll.animateScrollBy(100f)}"
        } catch (_: CancellationException) {
          "cancelled"
        }
      }
      GuestRow {
        for (name in if (first) listOf("a", "b") else listOf("b")) {
          key(name) {
            GuestColumn(GuestModifier.guestSize(100.guestDp, 200.guestDp).verticalScroll(scroll)) {
              repeat(10) { GuestText("$name $it", GuestModifier.guestHeight(60.guestDp)) }
            }
          }
        }
      }
    }
    try {
      mainClock.autoAdvance = false
      setContent { MaterialTheme { host.root.Render(null) } }
      fun frames(count: Int) = repeat(count) {
        Snapshot.sendApplyNotifications()
        host.pump(mainClock.currentTime * 1_000_000)
        mainClock.advanceTimeByFrame()
        waitForIdle()
      }
      frames(10)
      assertEquals("none", result, "on its way")
      first = false
      frames(150)
      assertEquals("cancelled", result)
      assertTrue(at in 1..99, "at $at")
    } finally {
      host.close()
    }
  }

  /** Every guest's first state is `r1`. */
  @Test fun twoGuestsNeverShareAState() = runComposeUiTest {
    setContent {
      CompositionLocalProvider(LocalRootObjects provides remember { RootObjects() }) { Widget("a", wire()) }
      CompositionLocalProvider(LocalRootObjects provides remember { RootObjects() }) { Widget("b", wire()) }
    }
    waitForIdle()
    assertNotSame(states["a"], states["b"])
  }
}
