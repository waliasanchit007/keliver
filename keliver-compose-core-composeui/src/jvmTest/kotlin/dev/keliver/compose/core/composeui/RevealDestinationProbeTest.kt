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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.core.revealsPrepared
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 B5, README section 4: WHY the destination probe missed the revealed shell, on the real container and the real guest.
 *
 * The bench host's probe is a decoration on the destination's tagged root (`drawBehind` and `onGloballyPositioned`, armed at the
 * tap's UP). A kind's PREPARED entry is measured while idle and never placed, and the reveal's frame only places it. The first test
 * proves the decoration DOES hit in that frame (a Prepared entry's decoration draws and is positioned when the reveal places it).
 * The second proves why the dry runs never saw it: the host picked the tagged element by its exact class name, and the element the
 * host receives is the generated `ExtraSemanticsImpl`, so no decoration was ever applied. Time is the test's: frames, never a clock.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverNavKindApi::class, KeliverGeneratedApi::class, KeliverWidgetDecoratorApi::class)
class RevealDestinationProbeTest {
  private val reveal = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2, KeliverHostFeatures.NAV_REVEAL_1)

  /** The host's probe as the bench writes it (ThreewayActivity's `destinationDecorator`), hits recorded with the host frame they came in. */
  private class Probe {
    var frame = 0
    var armed = false
    val hitsDraw = mutableListOf<Int>()
    val hitsPlaced = mutableListOf<Int>()
    val modifier: Modifier = Modifier
      .drawBehind { if (armed) hitsDraw += frame }
      .onGloballyPositioned { if (armed) hitsPlaced += frame }

    // The bench host's rule (B5Probes.kt's `isDestinationTag`): the element's class by name, the tag in its text. [exactName] is the rule
    // the first two dry runs had, which never matched: the host's element is `ExtraSemanticsImpl`, the generated class.
    var exactName = false
    val seen = mutableListOf<String>()
    val decorator = WidgetDecorator { m ->
      var tagged = false
      m.forEach {
        val name = it.javaClass.simpleName
        if (name.startsWith("ExtraSemantics")) seen += name
        val nameMatches = if (exactName) name == "ExtraSemantics" else name.startsWith("ExtraSemantics")
        if (nameMatches && it.toString().contains("b5.dest")) tagged = true
      }
      if (tagged) modifier else null
    }
  }

  private val rows: @Composable (RevealRig) -> Unit = { rig ->
    Column {
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }.revealsPrepared(rig.kind)) { GuestText("row 1") }
    }
  }

  private fun rig(probe: Probe) = RevealRig(
    features = reveal,
    list = rows,
    // The core guest's destination root: the tagged Column holding the shell (no route) or the detail.
    detail = { _, route -> Column(GuestModifier.fillMaxSize().guestTestTag("b5.dest")) { GuestText(if (route == null) "shell" else "detail ${route.id}") } },
    hostLocals = listOf(LocalWidgetDecorator provides probe.decorator),
  )

  private fun ComposeUiTest.frame(probe: Probe) {
    probe.frame++
    Snapshot.sendApplyNotifications()
    mainClock.advanceTimeByFrame()
  }

  private fun ComposeUiTest.begin(r: RevealRig): RevealRig {
    r.start(this)
    var now = 0L
    r.container().revealClock = { now++ }
    mainClock.autoAdvance = false
    return r
  }

  @Test
  fun theDecorationOfAPreparedEntryHitsInTheFrameTheRevealFirstPlacesIt() = runComposeUiTest {
    val probe = Probe()
    val r = begin(rig(probe))
    try {
      // The kind's entry has been Prepared (measured, never placed) through these frames; the probe is not armed yet.
      repeat(3) { frame(probe) }
      val beforeTap = probe.frame
      probe.armed = true // the tap's UP
      onNodeWithText("row 1").performClick()
      val placedBefore = r.container().counts.placed
      frame(probe) // the reveal's own frame: the container places the shell, inert
      assertTrue(r.container().counts.placedInert, "the shell is what this frame placed")
      assertTrue(r.container().counts.placed > placedBefore, "the container's own count saw the placement")
      val revealFrame = probe.frame
      assertTrue(revealFrame > beforeTap)
      assertTrue(probe.seen.isNotEmpty() && probe.seen.all { it == "ExtraSemanticsImpl" }, "the host's element is ${probe.seen.toSet()}")
      assertEquals(listOf(revealFrame), probe.hitsDraw, "a draw hit in the reveal's frame")
      assertEquals(listOf(revealFrame), probe.hitsPlaced, "a placed hit in the reveal's frame")
    } finally {
      r.host.close()
    }
  }

  /** WHY the device probe missed: an exact class name never matches the generated element, so no decoration was applied at all. */
  @Test
  fun theFirstDryRunsRuleNeverMatchedTheGeneratedElementSoNoProbeRan() = runComposeUiTest {
    val probe = Probe()
    probe.exactName = true
    val r = begin(rig(probe))
    try {
      repeat(3) { frame(probe) }
      probe.armed = true
      onNodeWithText("row 1").performClick()
      frame(probe)
      assertTrue(r.container().counts.placedInert, "the shell was placed in this frame")
      assertTrue(probe.seen.isNotEmpty() && probe.seen.all { it == "ExtraSemanticsImpl" }, "the element's class is ${probe.seen.toSet()}")
      assertEquals(emptyList(), probe.hitsDraw)
      assertEquals(emptyList(), probe.hitsPlaced)
    } finally {
      r.host.close()
    }
  }
}
