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

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.Spacer
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.LocalHapticFeedback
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

    /**
     * How often each generated STUB (the public `Text`, `Row`, … of `dev.keliver.compose.*`, not an app's lambda) ran
     * its body, from Compose's own trace markers. An unchanged stub that ran again is the thing the app's lambdas
     * cannot show (their content skips either way); this counts it.
     */
    val stubRuns = sortedMapOf<String, Int>()

    private val stubName = Regex("[a-z0-9]+(\\.[a-z0-9]+)*\\.[A-Z][A-Za-z0-9]*")

    @OptIn(InternalComposeTracingApi::class)
    private val tracer = object : CompositionTracer {
      override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
        // info is "<fully qualified function> (<file>:<line>)". Generated API functions only.
        val function = info.substringBefore(" (")
        if (function.startsWith("dev.keliver.compose.")) {
          val name = function.removePrefix("dev.keliver.compose.")
          // A widget function: `foundation.layout.Row`, `core.compose.GenRow1`; not a lambda (`….<anonymous>`), a
          // property getter, a helper (lowercase) or this test's own code.
          if (stubName.matches(name) && !name.startsWith("core.composeui.")) stubRuns[name] = (stubRuns[name] ?: 0) + 1
        }
      }

      override fun traceEventEnd() {}

      override fun isTraceInProgress() = true
    }

    @OptIn(InternalComposeTracingApi::class)
    fun reset() {
      host.close()
      host = KindGuestHost()
      counts.clear()
      stubRuns.clear()
      Composer.setTracer(tracer)
    }

    fun hit(name: String) {
      counts[name] = (counts[name] ?: 0) + 1
    }

    /** What ran, and the wire: every batch as JSON, hashed (String.hashCode is specified, so the value is stable). */
    fun report(): String {
      val text = host.batches.joinToString("\n") { Json.encodeToString(ListSerializer(Change.serializer()), it) }
      return "$counts ${host.batches.size} batches, ${text.length} chars, hash ${text.hashCode()}"
    }

    /** The stubs that ran, after the pass that built the tree: what an unchanged stub does when its caller reruns. */
    fun stubReport(): String = stubRuns.toString()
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
    assertEquals(STUBS_UNCHANGED, Probe.stubReport())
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
    assertEquals(STUBS_CHANGED_PARENT, Probe.stubReport())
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
    assertEquals(STUBS_STATE_IN_CONTENT, Probe.stubReport())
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
    assertEquals(STUBS_LAMBDA_PARAMETER, Probe.stubReport())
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
    assertEquals(STUBS_CHANGED_MODIFIER, Probe.stubReport())
  }

  @Test
  fun aLambdaWithAReceiverReadingStateRestartsThatLambdaOnly() {
    Probe.reset()
    var inner by mutableIntStateOf(0)
    var tick by mutableIntStateOf(0)
    Probe.host.setContent {
      Probe.hit("parent t=$tick")
      // RowScope.() -> Unit, and AnimatedVisibilityScope.() -> Unit
      Row {
        Probe.hit("row receiver inner=$inner")
        Text("v=$inner")
      }
      AnimatedVisibility(visible = true) {
        Probe.hit("visibility receiver")
        Text("shown")
      }
    }
    Probe.host.settle()
    inner = 1
    Probe.host.settle()
    tick = 1
    Probe.host.settle()
    assertEquals(EXPECTED_RECEIVER, Probe.report())
    assertEquals(STUBS_RECEIVER, Probe.stubReport())
  }

  @Test
  fun aSlotWithAParameterAndLazyItemsRunOnlyWhenTheirInputsChange() {
    Probe.reset()
    var count by mutableIntStateOf(3)
    var tick by mutableIntStateOf(0)
    Probe.host.setContent {
      Probe.hit("parent t=$tick")
      LazyColumn {
        items(count) { index ->
          Probe.hit("item $index")
          Text("Item $index")
        }
      }
      Text("static")
    }
    Probe.host.settle()
    tick = 1
    Probe.host.settle()
    count = 4
    Probe.host.settle()
    assertEquals(EXPECTED_LAZY, Probe.report())
    assertEquals(STUBS_LAZY, Probe.stubReport())
  }

  /**
   * A second user of a composition's channel (a list row that reads `LocalHapticFeedback.current` as it scrolls in) changes
   * nothing about what is carried, so no widget reruns and nothing goes over the wire.
   */
  @Test
  fun aSecondUserOfAChannelRerunsNoWidget() {
    Probe.reset()
    var second by mutableIntStateOf(0)
    Probe.host.setContent {
      LocalHapticFeedback.current
      Column {
        Text("static")
        Row(Modifier) { Text("row") }
        Box(Modifier) {
          if (second > 0) LocalHapticFeedback.current
          Probe.hit("box content second=$second")
        }
      }
    }
    // Frames by hand: settle() stops at the first frame that sends nothing, which is before the one a rerun would take.
    repeat(4) { Probe.host.pump() }
    Probe.stubRuns.clear()
    val batches = Probe.host.batches.size
    second = 1
    repeat(4) { Probe.host.pump() }
    assertEquals(1, Probe.counts["box content second=1"], "the second user was composed")
    assertEquals("{}", Probe.stubReport())
    assertEquals(batches, Probe.host.batches.size)
  }

  /**
   * The LAST user of a composition's channel leaving reruns the ONE widget that carries it (here the outermost), which has to
   * drop the channel's modifier. The others do not read the channels, so nothing of them runs.
   */
  @Test
  fun theLastUserOfAChannelLeavingRerunsItsCarrierOnly() {
    Probe.reset()
    var used by mutableIntStateOf(1)
    Probe.host.setContent {
      Column {
        Text("static")
        Row(Modifier) { Text("row") }
        Box(Modifier) {
          if (used > 0) LocalHapticFeedback.current
          Probe.hit("box content used=$used")
        }
      }
    }
    repeat(4) { Probe.host.pump() }
    Probe.stubRuns.clear()
    used = 0
    repeat(4) { Probe.host.pump() }
    assertEquals(1, Probe.counts["box content used=0"], "the user left")
    assertEquals(STUBS_LAST_USER_LEFT, Probe.stubReport())
  }

  /** The one case in which every widget reruns: the only one subscribed has left, so each runs once and the first takes the channel. */
  @Test
  fun aCarrierThatLeavesRerunsTheOthersOnce() {
    Probe.reset()
    var first by mutableIntStateOf(1)
    Probe.host.setContent {
      LocalHapticFeedback.current
      if (first > 0) Text("carrier")
      Text("static")
      Row(Modifier) {
        Probe.hit("row content")
        Text("row")
      }
    }
    repeat(4) { Probe.host.pump() }
    Probe.stubRuns.clear()
    first = 0
    repeat(4) { Probe.host.pump() }
    assertEquals(STUBS_CARRIER_LEFT, Probe.stubReport())
    assertEquals(1, Probe.counts["row content"], "the app's own code does not run again")
  }

  private companion object {
    // The last channel user left: the carrier, once.
    const val STUBS_LAST_USER_LEFT = "{core.compose.GenColumn1=1, foundation.layout.Column=1}"

    // The carrier left while the channel is in use: every stub that stays, once (two Texts), and one of them carries it (the one
    // that looks for features this host lacks, as every widget with a remote element does).
    const val STUBS_CARRIER_LEFT = "{core.compose.GenRow1=1, core.compose.GenText1=2, foundation.layout.Row=1, internal.ReportMissingFeature=1, material3.Text=2}"

    // How often each generated stub (public, then its `core.compose.Gen*` node function) ran its body. Equal counts
    // are the point: a stub that ran again with unchanged parameters would show here, and not in the app's lambdas.
    // Unchanged: every stub once in three passes. Changed modifier: Row and Column (new click lambda) three times,
    // Text and Box once. State in a content lambda: only the Text inside it reruns.
    const val STUBS_UNCHANGED = "{core.compose.GenBox1=1, core.compose.GenColumn1=1, core.compose.GenRow1=1, core.compose.GenSpacer1=1, core.compose.GenText1=1, foundation.layout.Box=1, foundation.layout.Column=1, foundation.layout.Row=1, foundation.layout.Spacer=1, material3.Text=1}"
    const val STUBS_CHANGED_PARENT = "{core.compose.GenColumn1=1, core.compose.GenRow1=1, core.compose.GenText1=3, foundation.layout.Column=1, foundation.layout.Row=1, material3.Text=3}"
    const val STUBS_STATE_IN_CONTENT = "{core.compose.GenBox1=1, core.compose.GenColumn1=1, core.compose.GenRow1=1, core.compose.GenText1=3, foundation.layout.Box=1, foundation.layout.Column=1, foundation.layout.Row=1, material3.Text=3}"
    const val STUBS_LAMBDA_PARAMETER = "{core.compose.GenButton1=3, core.compose.GenText1=4, material3.Button=3, material3.Text=4}"
    const val STUBS_CHANGED_MODIFIER = "{core.compose.GenBox1=1, core.compose.GenColumn1=3, core.compose.GenRow1=3, core.compose.GenText1=1, foundation.layout.Box=1, foundation.layout.Column=3, foundation.layout.Row=3, material3.Text=1}"
    const val STUBS_RECEIVER = "{animation.AnimatedVisibility=1, animation.ProvideScope=1, animation.WithAnimatedVisibilityScope=1, core.compose.GenAnimatedVisibility1=1, core.compose.GenRow1=1, core.compose.GenText1=3, foundation.layout.Row=1, material3.Text=3}"

    // The list runs twice: the first pass and the new count (no pass for the host's first viewport report, which changes no
    // row). `Item` is the list's own function around a row: three rows, then all four, since a new count is a new interval;
    // the rows' content (`Text`) runs once each.
    const val STUBS_LAZY = "{core.compose.ExtraLazyItem=4, core.compose.GenLazyColumn1=2, core.compose.GenText1=5, foundation.lazy.Item=7, foundation.lazy.Items=2, foundation.lazy.LazyColumn=2, material3.Text=5}"

    // A receiver lambda reading state restarts alone (the row's twice: once per value); the visibility's runs once.
    const val EXPECTED_RECEIVER = "{parent t=0=1, parent t=1=1, row receiver inner=0=1, row receiver inner=1=2, visibility receiver=1} 2 batches, 3030 chars, hash -930340530"

    // Lazy items: each index composed once; the parent's rerun and a list of four after three do not rerun the old ones.
    // (7192 chars: a list's report event, `contentScroll`, and the fields its state wire lists for the host to report, §45.9:
    // about 170 characters once per list. Then 7322: `contentSticky` and `contentPinned`, both empty, §56: 65 each, once per list.)
    const val EXPECTED_LAZY = "{item 0=1, item 1=1, item 2=1, item 3=1, parent t=0=1, parent t=1=1} 2 batches, 7322 chars, hash 119508280"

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
