package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

/** A start with a stored release and a slow server (EarlyStart.kt), on a clock of the test's own. */
@OptIn(ExperimentalCoroutinesApi::class)
class EarlyStartTest {
  /** The host's side: what it was told, and when. [loads]: how long the named release's load takes, and how it ends (null: it never does). */
  private class Host(private val scope: TestScope, private val loads: Pair<Long, Boolean>?) : EarlyStart<String, String> {
    val said = mutableListOf<String>()
    var dropAt: Long? = null

    /** The stored release's sequence, and the others': the server names a newer one unless a test says otherwise. */
    var storedSequence = 1L
    var sequences = mapOf("new" to 2L)
    var floor = 1L

    private fun say(what: String) {
      said += "${scope.currentTime} $what"
    }

    override fun storedIsRight(answer: String?) = answer == null || answer == "stored"
    override fun showStored(answer: String?) = say("stored: ${answer ?: "lookup failed"}")
    override fun storedMayShowBefore(answer: String) = storedMayShowBefore(storedSequence, sequences[answer])
    override fun load(answer: String, outcome: CompletableDeferred<Boolean>): String {
      say("load $answer")
      loads?.let { (after, loaded) ->
        scope.backgroundScope.launch {
          delay(after)
          outcome.complete(loaded)
        }
      }
      dropAt?.let {
        scope.backgroundScope.launch {
          delay(it - scope.currentTime)
          outcome.cancel()
        }
      }
      return answer
    }
    override fun showNamed(named: String) = say("named: $named")
    override fun showStoredEarly(waiting: String?) {
      floor = maxOf(floor, storedSequence) // it runs now
      say("early, waiting for ${waiting ?: "the lookup"}")
    }
    override fun loadsLate(answer: String?): Boolean = (answer != null && answer != "stored").also { say("late: $answer") }
    override fun lateLoadStarted(late: String) = say("late load: $late")
    override fun updateLoaded(named: String, loaded: Boolean) {
      val what = afterLateLoad(loaded, sequences[named], floor, waits = true)
      say("update $named " + if (what == LateLoad.KEEP) "loaded" else if (what == LateLoad.FAILED) "failed" else "$what")
    }
  }

  /**
   * A start whose stored release, of sequence [stored], loaded late once and never ran here (the floor is still 1), and whose server
   * names "other", of sequence [named], after 200 ms; that one takes 20 s to load, or to fail.
   */
  private fun afterALateLoad(stored: Long, named: Long?, loaded: Boolean = true): Host {
    lateinit var host: Host
    runTest {
      host = Host(this, 20_000L to loaded)
      host.storedSequence = stored
      host.sequences = if (named == null) emptyMap() else mapOf("other" to named)
      showStoredInTime(host, SHOW_STORED_AFTER_MILLIS, CompletableDeferred(true), MutableStateFlow(true)) {
        delay(200)
        "other"
      }
    }
    return host
  }

  @Test fun aReleaseTheServerHaltedBeforeItRanHereIsNotShownEarly() {
    val waited = listOf("200 load other", "20200 named: other")
    // Sequence 2 loaded late and was never shown; the server halted it, and names 1 again.
    val host = afterALateLoad(stored = 2, named = 1)
    assertEquals(waited, host.said)
    assertEquals(1L, host.floor)
    // The same sequence built again, and a server that gives no sequence: nothing says that the stored one may run.
    assertEquals(waited, afterALateLoad(stored = 2, named = 2).said)
    assertEquals(waited, afterALateLoad(stored = 2, named = null).said)
    // One that does not load is the host's to fall back from, as with a fast answer.
    assertEquals(waited, afterALateLoad(stored = 2, named = 1, loaded = false).said)
    // A newer one than the stored one: the stored one shows, as ever.
    assertEquals(
      listOf("200 load other", "3000 early, waiting for other", "20200 update other loaded"),
      afterALateLoad(stored = 2, named = 3).said,
    )
  }

  @Test fun nothingBelowTheFloorIsRecordedOrSwappedIn() {
    // The running release raised the floor to 2 after the manifest of 1 was checked.
    assertEquals(LateLoad.BELOW_FLOOR, afterLateLoad(loaded = true, sequence = 1, floor = 2, waits = true))
    assertEquals(LateLoad.BELOW_FLOOR, afterLateLoad(loaded = true, sequence = 1, floor = 2, waits = false))
    assertEquals(LateLoad.BELOW_FLOOR, afterLateLoad(loaded = true, sequence = null, floor = 2, waits = true))
    assertEquals(LateLoad.KEEP, afterLateLoad(loaded = true, sequence = 2, floor = 2, waits = true))
    assertEquals(LateLoad.SWAP_IN, afterLateLoad(loaded = true, sequence = 3, floor = 2, waits = false))
    assertEquals(LateLoad.FAILED, afterLateLoad(loaded = false, sequence = 3, floor = 2, waits = false))
    // An app whose releases have no sequence has no floor.
    assertEquals(LateLoad.KEEP, afterLateLoad(loaded = true, sequence = null, floor = 0, waits = true))
  }

  /** A start whose lookup answers [answer] after [answerAfter]; the stored release loads after [storedAfter], or fails. */
  private fun start(
    answer: String?,
    answerAfter: Long,
    loads: Pair<Long, Boolean>? = null,
    storedAfter: Long = 400,
    storedLoads: Boolean = true,
    onShow: MutableStateFlow<Boolean> = MutableStateFlow(true),
    shownAgainAt: Long? = null,
    dropAt: Long? = null,
  ): List<String> {
    var said = emptyList<String>()
    runTest {
      val host = Host(this, loads)
      host.dropAt = dropAt
      val stored = CompletableDeferred<Boolean>()
      backgroundScope.launch {
        delay(storedAfter)
        stored.complete(storedLoads)
      }
      shownAgainAt?.let {
        backgroundScope.launch {
          delay(it)
          onShow.value = true
        }
      }
      showStoredInTime(host, SHOW_STORED_AFTER_MILLIS, stored, onShow) {
        delay(answerAfter)
        answer
      }
      said = host.said
    }
    return said
  }

  @Test fun aFastAnswerDecidesAsEver() {
    assertEquals(listOf("200 stored: stored"), start("stored", 200))
    assertEquals(listOf("200 load new", "1100 named: new"), start("new", 200, loads = 900L to true))
    assertEquals(listOf("200 stored: lookup failed"), start(null, 200))
    // A named release that fails in time falls back as it always did: the host's own work.
    assertEquals(listOf("200 load new", "700 named: new"), start("new", 200, loads = 500L to false))
  }

  @Test fun aSilentServerDoesNotHoldTheScreen() {
    assertEquals(listOf("3000 early, waiting for the lookup", "10000 late: null"), start(null, LOOKUP_BUDGET_MILLIS))
  }

  @Test fun aTrickledManifestOrModuleDoesNotHoldTheScreen() {
    // The manifest arrives after 19 s, or a module after 58 s: to this code both are a load that takes long.
    assertEquals(
      listOf("300 load new", "3000 early, waiting for new", "19300 update new loaded"),
      start("new", 300, loads = 19_000L to true),
    )
    assertEquals(
      listOf("300 load new", "3000 early, waiting for new", "58300 update new failed"),
      start("new", 300, loads = 58_000L to false),
    )
  }

  @Test fun anAnswerAt3100MillisIsAnUpdate() {
    assertEquals(
      listOf("3000 early, waiting for the lookup", "3100 late: new", "3100 load new", "3100 late load: new", "4100 update new loaded"),
      start("new", 3_100, loads = 1_000L to true),
    )
    assertEquals(listOf("3000 early, waiting for the lookup", "3100 late: stored"), start("stored", 3_100))
  }

  @Test fun anAnswerAtTheVeryMomentWins() {
    assertEquals(listOf("3000 stored: stored"), start("stored", SHOW_STORED_AFTER_MILLIS))
    assertEquals(listOf("1000 load new", "3000 named: new"), start("new", 1_000, loads = 2_000L to true))
  }

  @Test fun anAppLeftBeforeThatWaitsForItsReturn() {
    // Back at 6 s, still nothing: shown then.
    assertEquals(
      listOf("300 load new", "6000 early, waiting for new", "9300 update new loaded"),
      start("new", 300, loads = 9_000L to true, onShow = MutableStateFlow(false), shownAgainAt = 6_000),
    )
    // Back after the named release loaded: that one shows, and the older one never did.
    assertEquals(
      listOf("300 load new", "5300 named: new"),
      start("new", 300, loads = 5_000L to true, onShow = MutableStateFlow(false), shownAgainAt = 6_000),
    )
  }

  @Test fun aStoredReleaseThatDoesNotLoadIsNotShownEarly() {
    // Set aside, below the floor, or gone from the cache: the host's checker refuses it, and the start waits.
    assertEquals(listOf("300 load new", "8300 named: new"), start("new", 300, loads = 8_000L to true, storedLoads = false))
    assertEquals(listOf("10000 stored: lookup failed"), start(null, LOOKUP_BUDGET_MILLIS, storedLoads = false))
    // One that loads late shows when it has.
    assertEquals(listOf("4000 early, waiting for the lookup", "10000 late: null"), start(null, LOOKUP_BUDGET_MILLIS, storedAfter = 4_000))
  }

  @Test fun anUpdateTheHostDroppedIsForgotten() {
    assertEquals(listOf("300 load new", "3000 early, waiting for new"), start("new", 300, loads = null, dropAt = 120_000))
  }

  @Test fun whichStartsMayShowEarly() {
    val nf = KeliverStartPolicy.NETWORK_FIRST
    val parallel = KeliverStartPolicy.PARALLEL
    val cacheFirst = KeliverStartPolicy.CACHE_FIRST
    assertTrue(mayShowStoredEarly(parallel, parallel, cached = true, crashRollback = false))
    // Network-first only because an earlier lookup found a newer release.
    assertTrue(mayShowStoredEarly(parallel, nf, cached = true, crashRollback = false))
    assertTrue(mayShowStoredEarly(cacheFirst, nf, cached = true, crashRollback = false))
    // Asked for by the app or by the index's override.
    assertFalse(mayShowStoredEarly(nf, nf, cached = true, crashRollback = false))
    assertFalse(mayShowStoredEarly(cacheFirst, cacheFirst, cached = true, crashRollback = false))
    assertFalse(mayShowStoredEarly(parallel, nf, cached = false, crashRollback = false))
    assertFalse(mayShowStoredEarly(parallel, nf, cached = true, crashRollback = true))
  }

  @Test fun theReportSaysWhichCaseItWas() {
    assertEquals("slow-lookup", reportReason("loaded", SHOWN_EARLY_LOOKUP))
    assertEquals("slow-download", reportReason("loaded", SHOWN_EARLY_DOWNLOAD))
    assertEquals("", reportReason("loaded", ""))
  }
}
