/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package dev.keliver.sample.host.threeway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** NF5 B5's main-thread window (B5Probes.kt): the arithmetic over recorded messages. No looper, no real clock. */
class B5ProbesTest {
  private fun msg(name: String, startMs: Long, endMs: Long) = MainLog.Msg(name, startMs * 1_000_000).also { it.endNs = endMs * 1_000_000 }

  @Test fun noFrameMeansNoWindow() {
    assertNull(MainLog.windowOf(listOf(msg("a", 0, 2)), -1))
  }

  @Test fun windowCountsTheMessagesUpToTheFramesStartAndMeasuresTheFrame() {
    val messages = listOf(
      msg("input", 0, 3), // the tap's own dispatch
      msg("zipline", 4, 14), // the guest's batch applied
      msg("Choreographer", 20, 38), // the frame that made the first draw
      msg("later", 50, 90), // after the frame started: not the tap's frame
    )
    val w = MainLog.windowOf(messages, 20 * 1_000_000)
    assertNotNull(w)
    assertEquals(3, w!!.messages)
    assertEquals(31.0, w.busyMs, 1e-9) // 3 + 10 + 18
    assertEquals(18.0, w.maxMs, 1e-9)
    assertEquals("Choreographer", w.maxName)
    assertEquals(18.0, w.frameMs, 1e-9)
    assertEquals("Choreographer:18.0;zipline:10.0;input:3.0", w.top)
  }

  @Test fun anUnfinishedMessageIsLeftOut() {
    val open = MainLog.Msg("running", 5 * 1_000_000) // endNs -1
    val w = MainLog.windowOf(listOf(msg("a", 0, 2), open), 5 * 1_000_000)
    assertEquals(1, w!!.messages)
    assertEquals(-1.0, w.frameMs, 1e-9) // the frame's own message had not ended
  }

  @Test fun theClockIsInjected() {
    var now = 0L
    val log = MainLog { now }
    log.arm()
    now = 1_000_000
    log.println(">>>>> Dispatching to Handler (android.view.Choreographer\$FrameHandler) {1} null: 0")
    now = 3_000_000
    log.onFirstDraw()
    now = 9_000_000
    log.println("<<<<< Finished to Handler (android.view.Choreographer\$FrameHandler) {1} null")
    val w = log.window()
    assertEquals(1, w!!.messages)
    assertEquals(8.0, w.busyMs, 1e-9)
  }

  @Test fun theTallyReportsOnlyWhatHappenedSinceTheSnapshot() {
    val tally = RevealTally()
    tally.record("nav.revealLive", "detail", "40")
    val before = tally.snapshot()
    tally.record("nav.revealLive", "detail", "52")
    tally.record("nav.revealSkipped", "detail", "notPrepared")
    tally.record("nav.revealDeclined", "detail", "otherKind")
    tally.record("nav.cancelTimeout", "detail", null)
    val f = tally.since(before)
    assertEquals(1L, f["n_hLive"])
    assertEquals(1L, f["n_hSkipped"])
    assertEquals(1L, f["n_hNotPrepared"])
    assertEquals(1L, f["n_hDeclined"])
    assertEquals(1L, f["n_hTimeout"])
    assertEquals(52L, f["n_hLiveMs"])
  }

  @Test fun anOpenWithNoReportHasZerosAndNoLiveTime() {
    val tally = RevealTally()
    tally.record("nav.revealLive", "detail", "40")
    val f = tally.since(tally.snapshot())
    assertEquals(0L, f["n_hLive"])
    assertEquals(null, f["n_hLiveMs"])
  }

  /** A frame log with the frames given as (start ms, end ms): the clock is the test's own. */
  private fun logOf(vararg frames: Pair<Long, Long>) = FrameLog().also { for ((s, e) in frames) { it.begin(s * 1000); it.end(e * 1000) } }

  @Test fun theWindowIsTheFramesThatStartedBetweenTwoMomentsAndNotAnyCounterThatWasReset() {
    // The preparation frames come AFTER the back's data was drawn (1000 ms) and before the next tap (2700 ms): in the window.
    val log = logOf(980L to 984L, 1010L to 1070L, 1100L to 1103L, 1400L to 1530L, 2800L to 2802L)
    val f = FrameWindow.fields(log.between(1_000_000, 2_700_000))
    assertEquals(3L, f["n_pfFrames"])
    assertEquals(130_000L, f["n_pfMaxUs"])
    assertEquals(1L, f["n_pfOver100"])
    assertEquals(0L, f["n_pfOver200"])
    assertEquals(0L, FrameWindow.fields(log.between(3_000_000, 4_000_000))["n_pfFrames"])
  }

  @Test fun theWorkLeftAfterABackIsEveryFrameButTheBacksOwn() {
    // The UP at 1000 ms: the back's own frame (30 ms), the tell (1 ms), the shell's composition (90 ms), an empty frame.
    val log = logOf(980L to 990L, 1005L to 1035L, 1040L to 1041L, 1056L to 1146L, 1160L to 1161L, 1900L to 1950L)
    val f = BackFrames.fields(log.between(1_000_000, 1_600_000), upUs = 1_000_000)
    assertEquals(30_000L, f["n_afterOwnUs"])
    assertEquals(3L, f["n_afterFrames"])
    assertEquals(90_000L, f["n_afterMaxUs"])
    assertEquals(92_000L, f["n_afterSumUs"])
    assertEquals(146_000L, f["n_afterEndUs"]) // the last LONG frame, not the empty one after it
  }

  @Test fun aBackWithNothingLeftSaysZeroAndABackWithNoFrameSaysNothing() {
    val f = BackFrames.fields(logOf(1005L to 1010L).between(1_000_000, 1_600_000), upUs = 1_000_000)
    assertEquals(0L, f["n_afterFrames"])
    assertEquals(0L, f["n_afterMaxUs"])
    assertEquals(0L, f["n_afterEndUs"])
    assertEquals(emptyMap<String, Long>(), BackFrames.fields(emptyList(), upUs = 1_000_000))
  }

  @Test fun theReTapIsAnOpenAndABackIsNot() {
    assertEquals(listOf("open", "open-prep", "open-re"), listOf("open", "open-prep", "open-re", "back", "reload", "api-small").filter(::isOpenStep))
  }

  @Test fun aCallIsLookedUpAsTheFrameThatHeldItAndTheFrameIsNeverShorterThanTheCall() {
    // Wall clock = monotonic + 5_000_000 ms: the offset is 5e9 us. The call ended at wall 5_001_070 ms = mono 1070 ms.
    val offsetUs = 5_000_000_000L
    val log = logOf(1010L to 1074L, 1400L to 1432L)
    val r = CallFrames.associate(listOf(5_001_070L to 60L, 5_001_430L to 30L, 5_009_000L to 20L), log, offsetUs)
    assertEquals(3, r.calls)
    assertEquals(2, r.found)
    assertEquals(1, r.missing)
    assertEquals(0, r.below)
    assertEquals(64_000L, r.maxFrameUs)
    assertEquals(listOf(64_000L, 32_000L, -1L), r.frameOfCallUs)
    // A window that missed the frame of a call is found by the call being longer than every frame around it.
    val broken = CallFrames.associate(listOf(5_001_070L to 60L), logOf(1060L to 1072L), offsetUs)
    assertEquals(1, broken.below)
  }

  @Test fun theFrameInFlightIsNotInTheLogUntilItEnds() {
    val log = FrameLog()
    log.begin(10_000)
    assertEquals(10_000L, log.inFlightSinceUs())
    assertEquals(0, log.between(0, 100_000).size)
    log.end(40_000)
    assertEquals(0L, log.inFlightSinceUs())
    assertEquals(40_000L, log.endOf(10_000))
  }

  @Test fun theDestinationIsTheFirstHitAfterTheUpAndNotAPressHighlightBeforeIt() {
    var now = 0L
    val later = ArrayList<() -> Unit>()
    val probe = DestinationProbe({ now }, { later += it })
    now = 100
    probe.hit() // before the UP: ignored
    assertEquals(0L, probe.firstUs)
    probe.arm()
    now = 5_000
    probe.hit() // the destination's first frame
    now = 5_400
    probe.hit() // later hits do not move it
    assertEquals(5_000L, probe.firstUs)
    assertEquals(1, later.size)
    now = 9_000
    later[0]() // the end of that frame's message
    assertEquals(9_000L, probe.endUs)
    probe.arm()
    assertEquals(0L, probe.firstUs)
  }

  @Test fun theGeneratedSemanticsElementIsTheDestinationNotOnlyAnExactClassName() {
    // The host receives ExtraSemanticsImpl: the first two dry runs matched "ExtraSemantics" exactly and never decorated anything.
    val text = """ExtraSemantics(block=[{"c":940,"a":{"testTag":"b5.dest"}}], mergeDescendants=false)"""
    assertEquals(true, isDestinationTag("ExtraSemanticsImpl", text, "b5.dest"))
    assertEquals(true, isDestinationTag("ExtraSemantics", text, "b5.dest"))
    assertEquals(false, isDestinationTag("ExtraSemanticsImpl", """ExtraSemantics(block=[{"a":{"testTag":"row"}}])""", "b5.dest"))
    assertEquals(false, isDestinationTag("GenClickable1Impl", text, "b5.dest"))
  }

  @Test fun aBackOrReloadKeepsNothingOfTheLastOpensFirstDraw() {
    var now = 0L
    val probe = DestinationProbe({ now }, { it() })
    probe.arm()
    now = 5_000
    probe.hit()
    assertEquals(5_000L, probe.firstUs)
    probe.disarm() // the next step is a back
    assertEquals(0L, probe.firstUs)
    assertEquals(0L, probe.endUs)
    now = 9_000
    probe.hit() // a draw of the back's frame is not a destination
    assertEquals(0L, probe.firstUs)
  }

  @Test fun theAimedTapGoesDownAtTheStartOfTheFrameAfterTheFirstLongOne() {
    val a = TapAimer(longUs = 8_000, capUs = 3_000_000)
    a.arm(1_000_000, requireLong = true)
    a.frameEnd(990_000, 1_001_000) // started before the arm: ignored
    a.frameEnd(1_010_000, 1_012_000) // short: not a preparation
    assertEquals(false, a.frameStart(1_020_000))
    a.frameEnd(1_030_000, 1_048_000) // 18 ms: a call
    assertEquals(true, a.frameStart(1_060_000))
    assertEquals(false, a.frameStart(1_080_000)) // once
    assertEquals(false, a.missed)
  }

  @Test fun theBaselineAimsAtTheSameMomentOfAnyFrameAndAGivenUpAimSaysSo() {
    val base = TapAimer()
    base.arm(0, requireLong = false)
    base.frameEnd(5_000, 6_000)
    assertEquals(true, base.frameStart(20_000))
    val lost = TapAimer(capUs = 1_000_000)
    lost.arm(0, requireLong = true)
    assertEquals(false, lost.tick(900_000))
    assertEquals(true, lost.tick(1_000_000))
    assertEquals(true, lost.missed)
    assertEquals(false, lost.tick(2_000_000)) // once
  }
}
