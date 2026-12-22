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

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * NF5 B4f (docs/nf5-b4/DESIGN.md 4f): the container tells the host's [LocalRevealReports] what the reveal did, once each, and
 * [ProvideRevealReports] runs its `afterBindDraw` in the frame AFTER the one that drew the bound content (the iOS
 * `.screenChanged`'s Kotlin half). Time is `host.now`, set by the test; no test reads a real clock.
 */
@OptIn(ExperimentalTestApi::class)
class RevealReportsTest {
  private val box = 200.dp to 100.dp

  private class Heard {
    val reports = mutableListOf<Triple<String, String, String?>>()
    var drawn = 0
  }

  /** A report as the tests expect it (typed, so `listOf` of them equals the recorded list). */
  private fun r(name: String, kind: String, detail: String?) = Triple(name, kind, detail)

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  /** `list` shown, `detail` prepared as a shell, a host that provides reports; started and drawn. */
  private fun ComposeUiTest.begin(heard: Heard, provide: Boolean = true): DrawHost {
    mainClock.autoAdvance = false
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell", box)
    startHost(host, androidx.compose.ui.Modifier.size(200.dp)) { inner ->
      if (provide) {
        ProvideRevealReports(onReport = { n, k, d -> heard.reports += Triple(n, k, d) }, afterBindDraw = { heard.drawn++ }) { inner() }
      } else {
        inner()
      }
    }
    frame(2)
    return host
  }

  private fun DrawHost.tap(): Int {
    val tap = container.revealTap("detail", "detail")
    assertIs<RevealTap.Reveal>(tap)
    return tap.token
  }

  @Test
  fun aFrameWithNoRevealReportsNothing() = runComposeUiTest {
    val heard = Heard()
    begin(heard)
    frame(5)
    assertEquals(0, heard.reports.size)
    assertEquals(0, heard.drawn)
  }

  @Test
  fun aDeclineIsReportedWithItsReasonOnce() = runComposeUiTest {
    val heard = Heard()
    val host = begin(heard)
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame(3)
    assertEquals(listOf(r("nav.revealDeclined", "detail", "noNavigation")), heard.reports)
  }

  @Test
  fun aBindThatAnswersAnotherEntryIsReportedAsDeclinedOtherKind() = runComposeUiTest {
    val heard = Heard()
    val host = begin(heard)
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.bind(token, "elsewhere")) }
    frame(3)
    assertEquals(listOf(r("nav.revealDeclined", "detail", "otherKind")), heard.reports)
  }

  @Test
  fun aTapThatCannotRevealIsReportedSkippedWithItsReason() = runComposeUiTest {
    val heard = Heard()
    val host = begin(heard)
    // The kind's entry is not effectively Prepared (none given), then a second tap while the first is outstanding.
    assertIs<RevealTap.Skipped>(host.container.revealTap("detail", null))
    host.tap()
    assertIs<RevealTap.Skipped>(host.container.revealTap("detail", "detail"))
    assertEquals(
      listOf(r("nav.revealSkipped", "detail", "notPrepared"), r("nav.revealSkipped", "detail", "outstanding")),
      heard.reports,
    )
  }

  @Test
  fun aRevealThatPassesTheLimitIsReportedTimedOutInTheStateItPassedInAndTheCancelNeverAckedAtItsLimit() = runComposeUiTest {
    val heard = Heard()
    val host = begin(heard)
    host.tap()
    frame()
    host.now = REVEAL_LIMIT_MS - 1
    frame()
    assertEquals(0, heard.reports.size, "one millisecond short")
    host.now = REVEAL_LIMIT_MS
    frame()
    assertEquals(listOf(r("nav.revealTimeout", "detail", "Revealed")), heard.reports)
    host.now = REVEAL_LIMIT_MS + CANCEL_LIMIT_MS
    frame()
    assertEquals(r("nav.cancelTimeout", "detail", null), heard.reports.last())
    assertEquals(2, heard.reports.size)
    frame(3)
    assertEquals(2, heard.reports.size, "each once")
  }

  @Test
  fun aLiveRevealReportsItsTapToLiveTimeAndTheBindDrawnCallbackRunsInTheFrameAfter() = runComposeUiTest {
    val heard = Heard()
    val host = begin(heard)
    val token = host.tap()
    frame()
    host.now = 120
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "detail", box)
    }
    frame() // the frame that resolves the reveal and draws the bound content
    assertEquals(listOf(r("nav.revealLive", "detail", "120")), heard.reports)
    assertEquals(0, heard.drawn, "not in the frame that is being drawn: the screen reader may still read the old tree")
    frame()
    assertEquals(1, heard.drawn, "the first frame after the bound content was drawn")
    frame(3)
    assertEquals(1, heard.drawn, "once per live reveal")
    assertEquals(1, heard.reports.size)
  }

  @Test
  fun aHostThatProvidesNoReportsDrawsTheSameReveal() = runComposeUiTest {
    val heard = Heard()
    val host = begin(heard, provide = false)
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame(3)
    assertEquals(0, heard.reports.size)
    assertEquals(null, host.container.revealMachine.state)
  }
}
