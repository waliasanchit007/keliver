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
package dev.keliver.compose.gatea.composeui.b1

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.gatea.compose.ExtraRetained
import dev.keliver.compose.gatea.compose.ExtraRetainedEntry
import dev.keliver.compose.gatea.composeui.ComposeUiExtraRetained
import dev.keliver.compose.gatea.composeui.ComposeUiExtraRetainedEntry
import dev.keliver.compose.gatea.composeui.keliverComposeGateAWidgetSystem
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.layout.composeui.ComposeUiRedwoodLayoutWidgetFactory
import dev.keliver.lazylayout.composeui.ComposeUiRedwoodLazyLayoutWidgetFactory
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetFactory
import dev.keliver.material.widget.KeliverMaterialWidgetSystem
import dev.keliver.nf5.b1.EntryComposition
import dev.keliver.nf5.b1.SubcomposedEntry
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The plain gate-A host (no B1 container): what the guest side of the spike settles on its own. */
internal fun plainGateA() = keliverComposeGateAWidgetSystem(
  KeliverMaterialWidgetSystem(
    KeliverMaterial = ComposeUiKeliverMaterialWidgetFactory(coil3.ImageLoader.Builder(coil3.PlatformContext.INSTANCE).build()),
    RedwoodLayout = ComposeUiRedwoodLayoutWidgetFactory(),
    RedwoodLazyLayout = ComposeUiRedwoodLazyLayoutWidgetFactory(),
  ),
)

private val LocalProbe = compositionLocalOf { "default" }

/** Lines composed so far (a top-level counter: a parameter of an unstable type would make [B1Line] unskippable). */
private var b1Lines = 0

/**
 * A skippable composable (stable parameters): a pause point. A member composable is not one (its
 * unstable `this` makes it unskippable, and only skippable calls can be deferred to a later slice).
 */
@Composable
private fun B1Line(i: Int) {
  b1Lines++
  Text("line $i")
}

/**
 * NF5 B1, section 3.7's guest items on the guest's real Compose runtime and protocol: pausable
 * composition (public API, its slices), held effects, composition locals into the sub-composition,
 * and one Redwood applier fed by two recomposers.
 */
class B1SubcompositionTest {
  private val guest = B1Guest(plainGateA())

  @AfterTest
  fun close() {
    sub?.dispose()
    guest.close()
  }

  private var sub: EntryComposition? = null
  private var paused = true
  private var mainValue by mutableStateOf("main-1")
  private var mainEpoch by mutableIntStateOf(0)

  /** A list entry composed by the main composition, and a detail entry whose content [detail] a sub-composition composes. */
  private fun start(detail: @Composable () -> Unit) {
    guest.setContent {
      CompositionLocalProvider(LocalProbe provides mainValue) {
        ExtraRetained(backHandled = 0, onBack = {}, modifier = Modifier.fillMaxSize()) {
          ExtraRetainedEntry(key = "list", hostBack = false, modifier = Modifier.fillMaxSize()) { Text("list") }
          val applier = currentComposer.applier
          val locals = rememberLocals()
          val node = remember { arrayOfNulls<Any>(1) }
          SubcomposedEntry(key = "detail@$mainEpoch", hostBack = false, modifier = Modifier.fillMaxSize(), onNode = { node[0] = it })
          SideEffect {
            if (sub == null) {
              sub = EntryComposition(applier, node[0]!!, guest.loopScope(), guest.tasks).also {
                if (paused) it.startPaused({ locals.value }, detail) else it.setContentNow({ locals.value }, detail)
              }
            }
          }
        }
      }
    }
    guest.settle()
  }

  private class Locals {
    var value: CompositionLocalContext? by mutableStateOf(null)
  }

  /** The main composition's locals at this point, kept current for the sub-composition. */
  @Composable
  private fun rememberLocals(): Locals {
    val holder = remember { Locals() }
    val context = currentCompositionLocalContext
    SideEffect { holder.value = context }
    return holder
  }

  private fun detailEntry(): ComposeUiExtraRetainedEntry {
    val stack = guest.root.widgets.single() as ComposeUiExtraRetained
    return stack.entries.widgets.map { it as ComposeUiExtraRetainedEntry }.single { it.key!!.startsWith("detail") }
  }

  private fun hostTexts(): List<String> = guest.wire.joinToString("\n").let { all ->
    Regex("\"line (\\d+)\"").findAll(all).map { it.groupValues[1] }.toList()
  }

  private val lines get() = b1Lines

  @Composable
  private fun Line(i: Int) = B1Line(i)

  private fun EntryComposition.complete() {
    while (!slice { false }) {
      assertTrue(slices < 1000)
    }
  }

  @Test
  fun pausableCompositionIsPublicApiAndPausesAtEveryRestartableCall() {
    start {
      Column {
        for (i in 0 until 30) Line(i)
      }
    }
    val sub = sub!!
    assertFalse(sub.isComplete, "nothing is composed before the first slice")
    assertEquals(0, detailEntry().content.widgets.size)

    // The runtime asks before each skippable call it would compose; "pause" DEFERS that call to the
    // next slice and goes on with its siblings (cheaply: each is deferred too). So a slice budget is
    // "go on until the budget is spent, then defer everything": here, two calls per slice.
    var asked = 0
    val perSlice = mutableListOf<Int>()
    var before = lines
    var done = false
    while (!done) {
      var inSlice = 0
      done = sub.slice {
        asked++
        ++inSlice > 2
      }
      perSlice += lines - before
      before = lines
      assertTrue(sub.slices < 1000)
    }
    guest.settle()
    println("B1 pausable: 30 lines, ${sub.slices} slices, $asked pause checks, lines per slice $perSlice")
    // What the runtime (1.12.1) does, and what bounds a slice (docs/nf5-b1/README.md, "Slices"):
    // the slice that reaches the column composes one or two lines within its budget and defers the
    // others; the NEXT slice runs all the deferred calls' bodies without asking (a deferred scope is
    // recomposed as an invalidation), deferring only what they call. A slice is therefore bounded by
    // the previous slice's deferred FRONTIER, not by the budget: here, 28 or 29 sibling bodies.
    assertTrue(sub.slices > 4, "the composition was cut: ${sub.slices} slices")
    val first = perSlice.indexOfFirst { it > 0 }
    // How many lines two calls buy depends on the groups per component: one while the generated node function had a restart
    // group of its own, two since it has none (docs/nf5-b1/SPEED.md, "the generated node functions").
    assertTrue(perSlice[first] in 1..2, "the slice that reached the lines stopped within its budget: $perSlice")
    assertEquals(30 - perSlice[first], perSlice[first + 1], "the next slice ran every deferred sibling: $perSlice")
    assertEquals(1, detailEntry().content.widgets.size, "the column, applied once complete")
    assertEquals((0 until 30).map { "$it" }, hostTexts(), "every line reached the host, in order")
  }

  @Test
  fun nothingIsAppliedUntilTheLastSlice() {
    start {
      Column {
        for (i in 0 until 10) Line(i)
      }
    }
    val sub = sub!!
    var calls = 0
    assertFalse(sub.slice { ++calls > 3 })
    guest.settle()
    assertEquals(emptyList(), hostTexts(), "a paused composition sends nothing")
    sub.complete()
    guest.settle()
    assertEquals(10, hostTexts().size)
  }

  @Test
  fun heldEffectsDoNotStartUntilReleasedAndSynchronousEffectsDo() {
    var launched = 0
    var produced = 0
    var sideEffects = 0
    var disposables = 0
    start {
      LaunchedEffect(Unit) { launched++ }
      val value by produceState(0) {
        produced++
        value = 1
      }
      SideEffect { sideEffects++ }
      DisposableEffect(Unit) {
        disposables++
        onDispose {}
      }
      Text("value $value")
    }
    val sub = sub!!
    sub.complete()
    repeat(5) { guest.settle() }
    assertEquals(0, launched, "LaunchedEffect held")
    assertEquals(0, produced, "produceState held")
    assertEquals(1, sideEffects, "SideEffect runs at composition")
    assertEquals(1, disposables, "DisposableEffect runs at composition")
    assertTrue(sub.held.heldTasks >= 2, "both coroutines wait in the held dispatcher")
    assertEquals(2, sub.liveCoroutines(), "two coroutines, created and not started")

    sub.held.release()
    guest.settle()
    assertEquals(1, launched)
    assertEquals(1, produced)
    assertTrue(guest.wire.last().contains("value 1"), "the released producer's value reached the host")
  }

  @Test
  fun aGuestLazyListInAHeldEntryNeedsNoEffect() {
    // The guest's lazy list (gate A's generated LazyColumn) sizes its window from the host's viewport
    // report, an event that writes snapshot state: no effect, so holding effects does not hold it.
    start {
      LazyColumn {
        items((0 until 100).toList()) { Line(it) }
      }
    }
    val sub = sub!!
    sub.complete()
    guest.settle()
    assertEquals(0, sub.held.heldTasks, "the lazy list launched nothing")
    assertTrue(hostTexts().isNotEmpty(), "its first window reached the host")
  }

  @Test
  fun compositionLocalsReachTheSubCompositionAndFollowTheMain() {
    start { Text("probe ${LocalProbe.current}") }
    sub!!.complete()
    guest.settle()
    assertTrue(guest.wire.last().contains("probe main-1"), guest.wire.last())

    mainValue = "main-2"
    guest.settle()
    assertTrue(guest.wire.last().contains("probe main-2"), "a changed provided value recomposes the sub-composition")
  }

  @Test
  fun oneApplierTwoRecomposersEachOrderForced() {
    // The entry's key (main) and its content (sub) both read mainEpoch. On two clocks, either
    // composition's frame can come first: each lands in its own batch, on one guest adapter.
    paused = false
    guest.splitClocks = true
    start { Text("content@$mainEpoch") }
    guest.settle()
    val counter = sub!!.recomposer.changeCount

    // State first: the main frame's batch carries the key only, the sub frame's the content.
    mainEpoch = 1
    guest.runTasks()
    assertTrue(guest.pump(guest.clock))
    assertTrue(guest.wire.last().contains("detail@1") && !guest.wire.last().contains("content@1"), guest.wire.last())
    assertTrue(guest.pump(guest.subClock))
    assertTrue(guest.wire.last().contains("content@1") && !guest.wire.last().contains("detail@1"), guest.wire.last())

    // Content first.
    mainEpoch = 2
    guest.runTasks()
    assertTrue(guest.pump(guest.subClock))
    assertTrue(guest.wire.last().contains("content@2") && !guest.wire.last().contains("detail@2"), guest.wire.last())
    assertTrue(guest.pump(guest.clock))
    assertTrue(guest.wire.last().contains("detail@2") && !guest.wire.last().contains("content@2"), guest.wire.last())
    assertEquals(2L, sub!!.recomposer.changeCount - counter, "the debug counter: two recompositions of the entry's content")
  }

  @Test
  fun onOneClockTheSubCompositionsFrameAndTheMainsShareABatch() {
    paused = false
    start { Text("content@$mainEpoch") }
    guest.settle()
    mainEpoch = 1
    guest.runTasks()
    assertTrue(guest.pump())
    assertTrue(guest.wire.last().contains("detail@1") && guest.wire.last().contains("content@1"), guest.wire.last())
  }
}
