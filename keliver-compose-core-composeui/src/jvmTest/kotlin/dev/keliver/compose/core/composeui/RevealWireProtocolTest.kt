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

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/**
 * NF5 B4a over the REAL protocol (the guest's Compose runtime and keliver-nav, JSON on the wire, the generated host renderers):
 * what the guest answers leaves in the batch that declares the entry's new state (S6's rule, 3.2), the new members travel only
 * where the host declares `keliver.nav.reveal@1` with `retainedContainer@2`, and an older bundle and an older host both keep
 * working (I8): the bundle recorded before the wire existed is applied by the new renderers, and what an app without reveals
 * sends carries none of the new members.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)
class RevealWireProtocolTest {
  private val container1 = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1)
  private val container2 = container1 + KeliverHostFeatures.NAV_RETAINED_CONTAINER_2
  private val reveal = container2 + KeliverHostFeatures.NAV_REVEAL_1

  private val containerTag = 10_000_502
  private val entryTag = 10_000_503

  /** The container's property changes at [tag], as (batch index, value), in order. */
  private fun List<List<Change>>.containerProps(tag: Int): List<Pair<Int, kotlinx.serialization.json.JsonElement>> =
    withIndex().flatMap { (i, batch) ->
      batch.filterIsInstance<PropertyChange>().filter { it.widgetTag.value == containerTag && it.propertyTag.value == tag }.map { i to it.value }
    }

  private fun List<List<Change>>.entryStates(): List<Pair<Int, Int>> =
    withIndex().flatMap { (i, batch) ->
      batch.filterIsInstance<PropertyChange>().filter { it.widgetTag.value == entryTag && it.propertyTag.value == 3 }
        .map { i to (it.value as JsonPrimitive).content.toInt() }
    }

  private fun answersOf(value: kotlinx.serialization.json.JsonElement): String = (value as JsonPrimitive).content

  @Test
  fun theAnswerLeavesInTheSameBatchAsTheEntrysNewState() = runComposeUiTest {
    val r = RevealRig(features = reveal)
    try {
      r.start(this)
      val preparedKey = r.container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }.single { it.state == ENTRY_STATE_PREPARED }.key!!
      val before = r.host.batches.size
      // The host's one task: reveal(1, key), then the row's click.
      r.container().sendReveal!!(1, preparedKey)
      r.nav.navigate(RevealRoute.Detail(7))
      r.sync(this)
      val fresh = r.host.batches.drop(before)
      val answerBatches = fresh.containerProps(3).filter { answersOf(it.second).contains("\"bind\"") }.map { it.first }
      val shownBatches = fresh.entryStates().filter { it.second == ENTRY_STATE_SHOWN }.map { it.first }
      assertEquals(1, answerBatches.size, "the Bind is sent once")
      assertTrue(answerBatches.single() in shownBatches, "answer in batch $answerBatches, the entry's (Shown, e+1) in $shownBatches")
      val answers = RevealWireText.answers(answersOf(fresh.containerProps(3).last().second))
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Bind(preparedKey))), answers)
      // The host reads the same through its widget.
      assertEquals(answers, r.container().revealAnswers)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aClickThatDoesNotNavigateIsAnsweredNoNavigationInTheNextBatch() = runComposeUiTest {
    val r = RevealRig(features = reveal)
    try {
      r.start(this)
      val key = r.container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }.single { it.state == ENTRY_STATE_PREPARED }.key!!
      r.container().sendReveal!!(1, key)
      r.sync(this)
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDecline.NoNavigation))), r.container().revealAnswers)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aCancelUndoesTheClicksNavigationAndAcksInTheBatchThatParksTheEntry() = runComposeUiTest {
    val r = RevealRig(features = reveal)
    try {
      r.start(this)
      val key = r.container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }.single { it.state == ENTRY_STATE_PREPARED }.key!!
      r.container().sendReveal!!(1, key)
      r.nav.navigate(RevealRoute.Detail(7))
      r.sync(this)
      val before = r.host.batches.size
      r.container().sendCancelReveal!!(1)
      r.sync(this)
      val fresh = r.host.batches.drop(before)
      val ackBatches = fresh.containerProps(4).map { it.first }
      val parkedBatches = fresh.entryStates().filter { it.second == ENTRY_STATE_PREPARED }.map { it.first }
      assertEquals(1, ackBatches.size)
      assertTrue(ackBatches.single() in parkedBatches, "ack in $ackBatches, the pop's (Prepared, e+2) in $parkedBatches")
      val ack = assertNotNull(r.container().revealAck)
      assertEquals(1, ack.token)
      assertEquals(setOf(key), ack.entries.keys, "the revealed entry, which the cancel parked, with its e_ack")
      // The e_ack is the epoch the pop declared for the entry (the (Prepared, e) the host applied in that same batch).
      val parked = r.container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }.single { it.key == key }
      assertEquals(ENTRY_STATE_PREPARED, parked.state)
      assertTrue(parked.epoch > 0, "the entry declared an epoch")
      assertEquals(parked.epoch, ack.entries.getValue(key), "e_ack = the epoch the cancel's pop declared for $key")
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "the guest's stack ends [List]")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun theNewMembersTravelOnlyWhereTheHostDeclaresRevealWithContainer2() {
    fun members(features: Set<String>, kinds: Boolean = true): Triple<Boolean, List<Int>, Boolean> {
      var result: Triple<Boolean, List<Int>, Boolean>? = null
      runComposeUiTest {
        val r = RevealRig(features = features, kinds = kinds)
        try {
          r.start(this)
          val tags = (3..7).filter { r.host.batches.containerProps(it).isNotEmpty() }
          result = Triple(r.container().sendReveal != null, tags, r.container().sendCancelReveal != null && r.container().sendRevealLive != null)
        } finally {
          r.host.close()
        }
      }
      return result!!
    }
    assertEquals(Triple(false, emptyList(), false), members(container2), "a container 2 host without the reveal feature")
    assertEquals(Triple(false, emptyList(), false), members(container1 + KeliverHostFeatures.NAV_REVEAL_1), "reveal without container 2 is treated as neither")
    assertEquals(Triple(false, emptyList(), false), members(reveal, kinds = false), "an app with no kinds")
    assertEquals(Triple(true, listOf(3, 4, 5, 6, 7), true), members(reveal), "both features, and kinds")
  }

  @Test
  fun anAppThatRevealsNothingSendsEmptyTextAndTheHostHoldsNone() = runComposeUiTest {
    val r = RevealRig(features = reveal)
    try {
      r.start(this)
      r.nav.navigate(RevealRoute.Detail(7))
      r.sync(this)
      assertTrue(r.host.batches.containerProps(3).isNotEmpty())
      assertTrue(r.host.batches.containerProps(3).all { answersOf(it.second) == "" }, "never anything but the default")
      assertTrue(r.host.batches.containerProps(4).all { answersOf(it.second) == "" })
      assertEquals(emptyList(), r.container().revealAnswers)
      assertNull(r.container().revealAck)
    } finally {
      r.host.close()
    }
  }

  // ---- an older bundle on this host, and an older host (I8) -------------------------------------------------------------

  private fun golden(name: String): List<List<Change>> =
    javaClass.getResource("/reveal-wire/$name")!!.readText().lines().filter { it.isNotBlank() }
      .map { Json.decodeFromString(ListSerializer(Change.serializer()), it) }

  @Test
  fun aBundleBuiltBeforeTheRevealsWireIsAppliedByTheNewRenderersWithNoRevealInIt() {
    for (name in listOf("no-kinds-container2.golden", "kinds-container2.golden")) {
      val root = ScopedChildren()
      val protocol = KeliverComposeHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)
      val adapter = HostProtocolAdapter(
        guestVersion = guestRedwoodVersion,
        container = root,
        protocol = protocol,
        widgetSystem = coreWidgetSystem(null),
        eventSink = { _ -> },
        leakDetector = LeakDetector.none(),
      )
      for (batch in golden(name)) adapter.sendChanges(batch.mapNotNull { UiChange.fromProtocol(protocol, it) })
      val container = root.widgets.single()
      assertIs<ComposeUiExtraRetained>(container, name)
      assertTrue(container.entries.widgets.isNotEmpty(), "$name: the entries applied")
      assertEquals(emptyList(), container.revealAnswers, name)
      assertNull(container.revealAck, name)
      assertNull(container.sendReveal, name)
      assertNull(container.sendCancelReveal, name)
      assertNull(container.sendRevealLive, name)
    }
  }

  // (What an app without reveals sends carries none of the new members: `theNewMembersTravelOnlyWhere...` runs that on the
  // live rig, with a host that does not declare the feature and an app with no kinds. The test that only re-read the recorded
  // goldens for it could not fail, and is gone.)
}
