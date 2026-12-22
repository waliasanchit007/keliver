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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.protocol.Change
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What an app sees of the generated stubs, pinned (the generator's "one group less per component"). A component
 * with unchanged parameters SKIPS when its caller recomposes; a changed parameter or lambda recomposes it; state read
 * in its content lambda restarts that lambda only; a lambda parameter is memoized by its captures. Each test counts how
 * often the app's own lambdas ran (so only what an app can observe) and hashes the batches the guest sent (the wire).
 *
 * The expected values were recorded on main's generator (two groups per component: the public stub, then `Gen*`)
 * and must not change with a generator that emits the node directly.
 */
class StubRecompositionPinTest {
  /** An object, not an instance the lambdas capture: a lambda that captures nothing is the same lambda every time. */
  private object Probe {
    var host = KindGuestHost()
    val counts = sortedMapOf<String, Int>()

    fun reset() {
      host.close()
      host = KindGuestHost()
      counts.clear()
    }

    fun hit(name: String) {
      counts[name] = (counts[name] ?: 0) + 1
    }

    /** What ran, and the wire: every batch as JSON, hashed (String.hashCode is specified, so the value is stable). */
    fun report(): String {
      val text = host.batches.joinToString("\n") { Json.encodeToString(ListSerializer(Change.serializer()), it) }
      return "$counts ${host.batches.size} batches, ${text.length} chars, hash ${text.hashCode()}"
    }
  }

  @Test
  fun aComponentWithUnchangedParametersSkipsWhenItsCallerRecomposes() {
    Probe.reset()
    var tick by mutableIntStateOf(0)
    Probe.host.setContent {
      val t = tick
      Probe.hit("parent t=$t")
      Column {
        Probe.hit("column")
        Row {
          Probe.hit("row")
          Text("static")
          Box(Modifier) { Probe.hit("box") }
          Spacer(Modifier)
        }
      }
    }
    Probe.host.settle()
    tick = 1
    Probe.host.settle()
    tick = 2
    Probe.host.settle()
    assertEquals(EXPECTED_UNCHANGED, Probe.report())
  }

  @Test
  fun aParentThatChangesItsContentLambdaRecomposesTheComponent() {
    Probe.reset()
    var tick by mutableIntStateOf(0)
    Probe.host.setContent {
      val t = tick
      Column {
        Probe.hit("column")
        Row {
          Probe.hit("row t=$t")
          Text("t=$t")
        }
        Text("static")
      }
    }
    Probe.host.settle()
    tick = 1
    Probe.host.settle()
    assertEquals(EXPECTED_CHANGED_PARENT, Probe.report())
  }

  @Test
  fun stateReadInAContentLambdaRestartsThatLambdaOnly() {
    Probe.reset()
    var inner by mutableIntStateOf(0)
    Probe.host.setContent {
      Probe.hit("parent")
      Column {
        Probe.hit("column")
        Row {
          Probe.hit("row inner=$inner")
          Text("v=$inner")
        }
        Box(Modifier) { Probe.hit("sibling box") }
      }
    }
    Probe.host.settle()
    inner = 1
    Probe.host.settle()
    inner = 2
    Probe.host.settle()
    assertEquals(EXPECTED_STATE_IN_CONTENT, Probe.report())
  }

  @Test
  fun aLambdaParameterIsMemoizedByWhatItCaptures() {
    Probe.reset()
    var tick by mutableIntStateOf(0)
    var other by mutableIntStateOf(0)
    Probe.host.setContent {
      val t = tick
      Probe.hit("parent")
      // Captures `t`: a new lambda when `tick` changes, the same lambda when only `other` does.
      Button(onClick = { Probe.hit("click $t") }) {
        Probe.hit("button content")
        Text("go")
      }
      // Captures nothing that changes.
      Button(onClick = { Probe.hit("click 2") }) {
        Probe.hit("button 2 content")
        Text("stay")
      }
      Text("o=$other")
    }
    Probe.host.settle()
    other = 1
    Probe.host.settle()
    tick = 1
    Probe.host.settle()
    assertEquals(EXPECTED_LAMBDA_PARAMETER, Probe.report())
  }

  @Test
  fun aChangedModifierRecomposesTheStubButNotTheUnchangedContent() {
    Probe.reset()
    var tick by mutableIntStateOf(0)
    Probe.host.setContent {
      val t = tick
      Probe.hit("parent t=$t")
      // A new click lambda each pass: the stub runs again; the content lambda captures nothing.
      Row(Modifier.clickable { Probe.hit("click $t") }) {
        Probe.hit("row content")
        Text("x")
      }
      Column(Modifier.clickable { Probe.hit("click $t") }) {
        Probe.hit("column content")
        Box(Modifier) { Probe.hit("box content") }
      }
    }
    Probe.host.settle()
    tick = 1
    Probe.host.settle()
    tick = 2
    Probe.host.settle()
    assertEquals(EXPECTED_CHANGED_MODIFIER, Probe.report())
  }

  private companion object {
    // The stubs ran again (a new click lambda), the content did not, and nothing new went over the wire.
    const val EXPECTED_CHANGED_MODIFIER = "{box content=1, column content=1, parent t=0=1, parent t=1=1, parent t=2=1, row content=1} 1 batches, 2162 chars, hash 1088750733"

    // The unchanged component's lambdas ran once in three passes; the parent ran in each.
    const val EXPECTED_UNCHANGED = "{box=1, column=1, parent t=0=1, parent t=1=1, parent t=2=1, row=1} 1 batches, 2278 chars, hash -612269579"
    const val EXPECTED_CHANGED_PARENT = "{column=2, row t=0=1, row t=1=1} 2 batches, 2935 chars, hash 1055676154"
    const val EXPECTED_STATE_IN_CONTENT = "{column=1, parent=1, row inner=0=1, row inner=1=1, row inner=2=1, sibling box=1} 3 batches, 2224 chars, hash 1423876353"

    // Both buttons' content ran once: a new onClick does not recompose the content, and `other` touches neither.
    const val EXPECTED_LAMBDA_PARAMETER = "{button 2 content=1, button content=1, parent=3} 2 batches, 4574 chars, hash -639290522"
  }
}
