/*
 * What the host does for a screen reader when a reveal goes live (NF5 B4f, docs/nf5-b4/DESIGN.md 4f): it tells it the screen changed
 * (iOS `.screenChanged`, `platformScreenChanged()`), once per live reveal and never for one that was declined. The container's own
 * rule (the call comes in the frame AFTER the report, so that the bound screen has been drawn) is pinned by core composeui's
 * `RevealReportsTest`; this holds the host's wiring of it (`KeliverRevealHost`), and the summary line's one-write rule. The JVM
 * stand-in counts the posts ([screenChangedPosts]); the iOS file posts UIKit's notification from the same call.
 */
package @@PACKAGE@@

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.core.composeui.LocalRevealReports
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class RevealScreenReaderTest {
  @BeforeTest
  fun fresh() {
    KeliverRevealCounts.reset()
    KeliverRevealCounts.mark = null
    screenChangedPosts = 0
  }

  @AfterTest
  fun restore() {
    KeliverRevealCounts.reset()
    KeliverRevealCounts.mark = if (PLATFORM_REVEAL_MARKS) ::platformRevealMark else null
    screenChangedPosts = 0
  }

  @Test
  fun theScreenReaderIsToldOncePerLiveRevealAndNeverForADeclinedOne() = runComposeUiTest {
    var report: ((String, String, String?) -> Unit)? = null
    setContent { KeliverRevealHost(backEnabled = true) { report = LocalRevealReports.current } }
    waitForIdle()
    val send = checkNotNull(report) { "the host provides the container's report channel" }
    fun frames() {
      repeat(3) { mainClock.advanceTimeByFrame() }
      waitForIdle()
    }

    // Declined, skipped and timed-out reveals never post: nothing went live.
    runOnUiThread {
      send("nav.revealDeclined", "item", "noNavigation")
      send("nav.revealDeclined", "item", "otherKind")
      send("nav.revealSkipped", "item", "notPrepared")
      send("nav.revealTimeout", "item", "Revealed")
      send("nav.cancelTimeout", "item", null)
    }
    frames()
    assertEquals(0, screenChangedPosts, "no post without a live reveal")

    runOnUiThread { send("nav.revealLive", "item", "40") }
    frames()
    assertEquals(1, screenChangedPosts, "one post for one live reveal")
    frames()
    assertEquals(1, screenChangedPosts, "and no more in the frames after")

    runOnUiThread {
      send("nav.revealDeclined", "item", "cancelled")
      send("nav.revealLive", "item", "52")
    }
    frames()
    assertEquals(2, screenChangedPosts, "the second live reveal posts once; the decline beside it posts nothing")
  }

  @Test
  fun theSummaryLineIsWrittenOncePerChangeWhicheverSignalSeesTheBackgroundFirst() {
    val written = mutableListOf<String>()
    KeliverRevealCounts.logSummary("ON_STOP") { written += it } // nothing reported: nothing written
    assertEquals(emptyList(), written)

    KeliverRevealCounts.record("nav.revealLive", "item", "38")
    KeliverRevealCounts.logSummary("ON_STOP") { written += it } // the lifecycle's ON_STOP
    KeliverRevealCounts.logSummary("UIKit") { written += it } // UIKit's enter-background, the same background
    assertEquals(listOf("reveal: live=1 (ms 38) timeout=0 cancelTimeout=0 via=ON_STOP"), written)

    KeliverRevealCounts.record("nav.revealDeclined", "item", "noNavigation")
    KeliverRevealCounts.logSummary("UIKit") { written += it } // the next background, with something new, heard by UIKit first
    assertEquals(2, written.size)
    assertEquals("reveal: live=1 (ms 38) timeout=0 cancelTimeout=0 declined[item:noNavigation]=1 via=UIKit", written.last())
  }
}
