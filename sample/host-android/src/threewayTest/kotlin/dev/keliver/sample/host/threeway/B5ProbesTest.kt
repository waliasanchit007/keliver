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

  @Test fun frameStatsKeepsTheLongestInMicrosecondsAndCountsTheOnesOverTheLimit() {
    val stats = FrameStats()
    stats.add(5_000_000)
    stats.add(262_345_000)
    stats.add(101_000_000)
    val f = FrameStats.fields(stats.take())
    assertEquals(3L, f["n_pfFrames"])
    assertEquals(262_345L, f["n_pfMaxUs"])
    assertEquals(2L, f["n_pfOver100"])
    assertEquals(1L, f["n_pfOver200"])
    // take() starts over.
    assertEquals(0L, FrameStats.fields(stats.take())["n_pfFrames"])
  }
}
