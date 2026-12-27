/*
 * The host feature this line declares for the reveal (NF5 B4f), in this line's own test file: the behaviour (the container draws a
 * prepared screen at once, takes the input and the back, resolves on the guest's answers) is checked against Keliver's libraries by
 * keliver-compose-core-composeui's reveal tests (`RevealDrawTest`, `RevealReportsTest`, the real-protocol tests); the host declares it
 * and counts what the container reports.
 */
package @@PACKAGE@@

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `keliver.nav.reveal@1`: this host declares it (HostFeatures.kt) because it renders the reveal from Keliver's core composeui library,
 * gives it the platform's back (Android) and the screen reader's change (iOS), and counts what happens ([KeliverRevealCounts]). It
 * requires `keliver.nav.retainedContainer@2`, which it declares too. The counts are checked here without the platform's timing mark
 * (a unit test has no timing log): [KeliverRevealCounts.mark] is replaced.
 */
class RevealFeatureTest {
  private val marks = mutableListOf<String>()

  /** What the line says in a build that measures the layout shift (a debug build), and only there. */
  private val probe = if (PLATFORM_MEASURES_SHIFT) " shiftProbe=on" else ""

  @BeforeTest
  fun fresh() {
    KeliverRevealCounts.reset()
    KeliverRevealCounts.mark = { name, kind, detail -> marks += revealMarkName(name, kind, detail) }
  }

  @AfterTest
  fun restore() {
    KeliverRevealCounts.reset()
    KeliverRevealCounts.mark = if (PLATFORM_REVEAL_MARKS) ::platformRevealMark else null
  }

  @Test
  fun aBuildWithoutMarksBuildsNoMarkText() {
    // A release build: no mark hook at all, so a report is its key, one lookup and one increment (nothing is built or called).
    KeliverRevealCounts.mark = null
    KeliverRevealCounts.record("nav.revealSkipped", "item", "notPrepared")
    KeliverRevealCounts.record("nav.revealSkipped", "item", "notPrepared")
    assertEquals(2, KeliverRevealCounts.count("nav.revealSkipped"))
    assertEquals(emptyList(), marks)
  }

  @Test
  fun thisLineDeclaresTheRevealAndWhatItRequires() {
    assertTrue("keliver.nav.reveal@1" in HostFeatures.implemented, "${HostFeatures.implemented}")
    assertTrue("keliver.nav.retainedContainer@2" in HostFeatures.implemented, "${HostFeatures.implemented}")
  }

  @Test
  fun nothingReportedIsNothingLogged() {
    assertFalse(KeliverRevealCounts.anyReported())
    assertEquals("reveal: live=0 (ms) timeout=0 cancelTimeout=0$probe", KeliverRevealCounts.line())
  }

  @Test
  fun theContainersReportsAreCountedByNameKindAndReasonAndTheLiveTimesKept() {
    KeliverRevealCounts.record("nav.revealLive", "item", "38")
    KeliverRevealCounts.record("nav.revealLive", "item", "52")
    KeliverRevealCounts.record("nav.revealDeclined", "item", "noNavigation")
    KeliverRevealCounts.record("nav.revealSkipped", "item", "notPrepared")
    KeliverRevealCounts.record("nav.revealSkipped", "item", "notPrepared")
    KeliverRevealCounts.record("nav.revealSkipped", "item", "outstanding")
    KeliverRevealCounts.record("nav.revealTimeout", "item", "Revealed")
    KeliverRevealCounts.record("nav.cancelTimeout", "item", null)
    assertTrue(KeliverRevealCounts.anyReported())
    assertEquals(2, KeliverRevealCounts.count("nav.revealLive"))
    assertEquals(3, KeliverRevealCounts.count("nav.revealSkipped"))
    assertEquals(listOf(38L, 52L), KeliverRevealCounts.liveTimes())
    assertEquals(
      "reveal: live=2 (ms 38 52) timeout=1 cancelTimeout=1$probe declined[item:noNavigation]=1 skipped[item:notPrepared]=2 skipped[item:outstanding]=1",
      KeliverRevealCounts.line(),
    )
  }

  @Test
  fun parksAndDisposalsAreCountedForEveryKeptEntryAScreenOfNoKindIncluded() {
    KeliverRevealCounts.record("nav.parked", "item", null)
    KeliverRevealCounts.record("nav.parked", "item", null)
    KeliverRevealCounts.record("nav.disposed", "item", "removedShown")
    KeliverRevealCounts.record("nav.disposed", "item", "dropped")
    KeliverRevealCounts.record("nav.disposed", "", "popped")
    KeliverRevealCounts.record("nav.disposed", "", "popped")
    assertTrue(KeliverRevealCounts.anyReported())
    assertEquals(2, KeliverRevealCounts.count("nav.parked"))
    assertEquals(4, KeliverRevealCounts.count("nav.disposed"))
    assertEquals(1, KeliverRevealCounts.countDetail("nav.disposed", "removedShown"))
    assertEquals(
      "reveal: live=0 (ms) timeout=0 cancelTimeout=0$probe parked=2 disposed=4 removedShown=1 " +
        "parked[item]=2 disposed[item:removedShown]=1 disposed[item:dropped]=1 disposed[-:popped]=2",
      KeliverRevealCounts.line(),
    )
  }

  @Test
  fun theLayoutShiftOfEachLiveRevealIsInTheLineWithItsLargest() {
    KeliverRevealCounts.record("nav.revealLive", "item", "38")
    KeliverRevealCounts.record("nav.layoutShift", "item", "0.0")
    KeliverRevealCounts.record("nav.layoutShift", "item", "0.5")
    assertEquals(
      "reveal: live=1 (ms 38) timeout=0 cancelTimeout=0$probe shift=2 (dp 0.0 0.5) maxdp=0.5",
      KeliverRevealCounts.line(),
    )
    KeliverRevealCounts.reset()
    assertEquals("reveal: live=0 (ms) timeout=0 cancelTimeout=0$probe", KeliverRevealCounts.line(), "reset forgets the shifts")
  }

  @Test
  fun aLineWithRevealsAndNoParksIsUnchanged() {
    KeliverRevealCounts.record("nav.revealLive", "item", "38")
    assertEquals("reveal: live=1 (ms 38) timeout=0 cancelTimeout=0$probe",KeliverRevealCounts.line())
  }

  @Test
  fun eachReportIsAlsoOneTimingMarkWithATidyName() {
    KeliverRevealCounts.record("nav.revealDeclined", "my kind", "noNavigation")
    KeliverRevealCounts.record("nav.revealLive", "item", "40")
    assertEquals(listOf("reveal.nav.revealDeclined_my_kind_noNavigation_", "reveal.nav.revealLive_item_.ms40"), marks)
  }
}
