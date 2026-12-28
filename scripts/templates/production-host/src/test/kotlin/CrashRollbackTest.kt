package @@PACKAGE@@

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * WS6, crash rollback (CrashRollback.kt): the counting, the threshold, setting aside, the one
 * exception to the floor and the report's detail. The SAME file in the Android host (src/test)
 * and the iOS host (src/jvmTest); keep them identical.
 */
class CrashRollbackTest {
  private class MemoryStore : CrashStore {
    val values = mutableMapOf<String, String>()
    var writes = 0
    var full = false

    override fun read(key: String): String? = values[key]

    override fun write(values: Map<String, String?>): Boolean {
      writes++
      if (full) return false
      values.forEach { (k, v) -> if (v == null) this.values.remove(k) else this.values[k] = v }
      return true
    }

    override fun <T> locked(block: () -> T): T = block()
  }

  private val store = MemoryStore()
  /** A guard for the test's store; [shown]: whether a screen shows as code loads (most tests: one does). */
  private fun guard(threshold: Int = DEFAULT_CRASH_THRESHOLD, shown: Boolean = true) =
    CrashGuard(store, "keliver-production-abcd", threshold).apply { screens(shown) }
  private fun manifest(sequence: Long) = """{"metadata":{"keliver.sequence":"$sequence"},"modules":{}}"""

  /** [sequence] loads from the network, a screen shows it, and it proves healthy. */
  private fun CrashGuard.runsHealthy(sequence: Long) {
    loadStarting(sequence)
    loaded(sequence, "https://b.example/bundles/v$sequence/manifest.zipline.json", manifest(sequence))
    windowOpened(sequence)
    assertTrue(healthy(sequence))
  }

  @Test fun defaults() {
    assertEquals(2, DEFAULT_CRASH_THRESHOLD)
    assertEquals(10_000L, DEFAULT_CRASH_WINDOW_MILLIS)
    assertEquals(CrashLedger(), guard().ledger())
  }

  @Test fun theLedgerRoundTripsAndAnUnreadableOneIsEmpty() {
    val l = CrashLedger(trial = 9, failures = 1, running = true, setAside = 7, healthy = 6, pid = 4242, markedAt = 1_700_000_000_000)
    assertEquals(l, CrashLedger.decode(l.encode()))
    assertEquals(CrashLedger(trial = 9, failures = 1, running = true, setAside = 7, healthy = 6), CrashLedger.decode("1;9;1;1;7;6"), "the first format, without the pid and time")
    for (bad in listOf(null, "", "garbage", "2;9;1;1;7;6", "1;9;1;2;7;6", "1;-9;1;1;7;6", "1;9;x;1;7;6", "1;9;1;1;7", "2;9;1;1;7;6;x;0", "2;9;1;1;7;6;-1;0", "1;9;1;1;7;6;1;1")) {
      assertEquals(CrashLedger(), CrashLedger.decode(bad), "decode($bad)")
    }
  }

  /** Every reason of Android's ApplicationExitInfo, by its number, for both that ask: crash rollback, and the count of unfinished starts. */
  @Test fun howAProcessEndedForEachReason() {
    val crashed = setOf(4, 5, 6, 7) // CRASH, CRASH_NATIVE, ANR, INITIALIZATION_FAILURE
    val stopped = setOf(8, 10, 11, 14, 15, 16) // PERMISSION_CHANGE, USER_REQUESTED, USER_STOPPED, FREEZER, PACKAGE_STATE_CHANGE, PACKAGE_UPDATED
    // UNKNOWN, EXIT_SELF, SIGNALED, EXCESSIVE_RESOURCE_USAGE, DEPENDENCY_DIED, OTHER, and numbers no Android has yet
    val unclear = setOf(0, 1, 2, 9, 12, 13, 17, 99, -1)
    for (foreground in listOf(true, false)) {
      for (reason in crashed + stopped + unclear + 3) {
        val exit = processExit(reason, foreground)
        val counts = reason in crashed || (reason == 3 && foreground) // LOW_MEMORY
        assertEquals(counts, exit.crashed, "crash rollback, reason $reason, foreground $foreground")
        // Only what clearly stopped it takes the start off the count; what is unclear stays on it.
        val ended = if (counts) true else if (reason in unclear) null else false
        assertEquals(ended, exit.endedTheStart, "unfinished starts, reason $reason, foreground $foreground")
        val left = UnfinishedStarts(count = 2, pid = 41, markedAt = 7).atStart { _, _ -> exit.endedTheStart }.count
        assertEquals(if (ended == false) 1 else 2, left, "the count, reason $reason, foreground $foreground")
      }
    }
  }

  @Test fun aKeptBundleRoundTrips() {
    val kept = KeptBundle(6, "https://b.example/bundles/v6/manifest.zipline.json", "{\n  \"a\": 1\n}")
    assertEquals(kept, KeptBundle.decode(kept.encode()))
    assertNull(KeptBundle.decode("6\nhttps://x"))
    assertNull(KeptBundle.decode("0\nhttps://x\n{}"))
    assertNull(KeptBundle.decode("6\n\n{}"))
  }

  @Test fun aNewBundleGoesOnTrialWithTheMarkerSetBeforeItsCodeRuns() {
    val g = guard()
    g.loadStarting(5)
    assertEquals(CrashLedger(trial = 5, running = true), g.ledger())
    assertTrue(g.onTrial(5))
    g.loaded(5, "https://b.example/v5", manifest(5))
    assertFalse(g.ledger().running, "loaded: the marker waits for a screen")
    g.windowOpened(5)
    assertTrue(g.ledger().running)
    g.windowClosed(5)
    assertFalse(g.ledger().running, "no screen: an app ended in the background is no failure")
  }

  @Test fun aLoadWithNoScreenShownNeverSetsTheMarker() {
    // A start the user left at once, or an update check in the background: the system ends the
    // process while the code still loads. That is no failure.
    val g = guard(shown = false)
    g.loadStarting(5)
    assertEquals(CrashLedger(trial = 5), g.ledger(), "on trial, but no marker")
    assertEquals(CrashStep.None, g.atStart())
    assertEquals(0, g.ledger().failures)
  }

  @Test fun theMarkerFollowsTheScreensWhileCodeLoads() {
    val g = guard()
    g.loadStarting(5)
    assertTrue(g.ledger().running, "a screen waits for this code")
    g.screens(false)
    assertFalse(g.ledger().running, "the user left while it loaded: cleared, even though it is still loading")
    assertEquals(CrashStep.None, g.atStart(), "ended in the background: not counted")
    g.loadStarting(5)
    g.screens(false)
    g.screens(true)
    assertTrue(g.ledger().running, "back on show while it still loads")
    g.loaded(5, null, null)
    assertFalse(g.ledger().running)
    g.screens(false)
    g.screens(true)
    assertFalse(g.ledger().running, "once loaded, the crash window (windowOpened) sets it, not the screens")
    // A load that failed is no longer loading: the screens leave the ledger alone.
    g.loadStarting(5)
    g.loadFailed(5, theBundles = false)
    g.screens(false)
    g.screens(true)
    assertFalse(g.ledger().running)
  }

  @Test fun aProcessThatEndedDuringTheWindowCountsAtTheNextStart() {
    val g = guard()
    g.loadStarting(5)
    g.loaded(5, null, null)
    g.windowOpened(5)
    // The process dies here. The next start:
    val step = g.atStart()
    assertEquals(CrashStep.Counted(5, 1, CrashKind.PROCESS), step)
    assertEquals(CrashLedger(trial = 5, failures = 1), g.ledger())
    assertEquals(CrashStep.None, g.atStart(), "counted once")
  }

  @Test fun aProcessTheSystemSaysWasStoppedNotCrashedDoesNotCount() {
    val g = guard()
    g.loadStarting(5)
    g.windowOpened(5)
    assertEquals(CrashStep.None, g.atStart { _, _ -> false }, "a force-stop (ApplicationExitInfo: user requested)")
    assertEquals(CrashLedger(trial = 5), g.ledger(), "the marker is cleared, nothing counted")
    g.windowOpened(5)
    assertEquals(CrashStep.Counted(5, 1, CrashKind.PROCESS), g.atStart { _, _ -> true })
  }

  @Test fun theSystemIsAskedAboutTheProcessThatSetTheMarker() {
    var clock = 1_000L
    val g = CrashGuard(store, "keliver-production-abcd", pid = 4242, now = { clock })
    g.screens(true)
    g.loadStarting(5)
    assertEquals(CrashLedger(trial = 5, running = true, pid = 4242, markedAt = 1_000), g.ledger())
    g.loaded(5, null, null)
    assertEquals(CrashLedger(trial = 5), g.ledger(), "cleared: no pid or time left behind")
    clock = 2_000
    g.windowOpened(5)
    var asked: Pair<Int, Long>? = null
    // A later process (another pid) asks: the record it is given is for 4242, from 2000 on.
    val next = CrashGuard(store, "keliver-production-abcd", pid = 5151, now = { 9_000 })
    assertEquals(CrashStep.None, next.atStart { pid, at -> asked = pid to at; false })
    assertEquals(4242 to 2_000L, asked)
    // No record for that process (a reboot, say): the marker alone counts.
    next.screens(true)
    next.windowOpened(5)
    assertEquals(CrashStep.Counted(5, 1, CrashKind.PROCESS), CrashGuard(store, "keliver-production-abcd").atStart { _, _ -> null })
  }

  @Test fun aStartWithoutTheMarkerCountsNothing() {
    val g = guard()
    g.loadStarting(5)
    g.loaded(5, null, null)
    assertEquals(CrashStep.None, g.atStart())
    assertEquals(0, g.ledger().failures)
  }

  @Test fun failuresAreCountedPerBundleAndSetItAsideAtTheThreshold() {
    val g = guard()
    g.runsHealthy(4)
    g.loadStarting(5)
    assertEquals(CrashStep.Counted(5, 1, CrashKind.LOAD), g.failed(5, CrashKind.LOAD))
    g.loadStarting(5) // the next start tries it again: the count stays
    assertEquals(1, g.ledger().failures)
    assertEquals(CrashStep.SetAside(5, 2, CrashKind.EXCEPTION), g.failed(5, CrashKind.EXCEPTION))
    assertEquals(CrashLedger(setAside = 5, healthy = 4), g.ledger())
    assertEquals(5, g.setAside())
  }

  @Test fun theThresholdIsConfigurable() {
    val g = guard(threshold = 3)
    g.loadStarting(5)
    assertTrue(g.failed(5, CrashKind.LOAD) is CrashStep.Counted)
    assertTrue(g.failed(5, CrashKind.LOAD) is CrashStep.Counted)
    assertEquals(CrashStep.SetAside(5, 3, CrashKind.LOAD), g.failed(5, CrashKind.LOAD))
  }

  @Test fun thresholdZeroTurnsItOff() {
    val g = guard(threshold = 0)
    g.loadStarting(5)
    assertEquals(CrashLedger(), g.ledger())
    repeat(5) { assertEquals(CrashStep.None, g.failed(5, CrashKind.EXCEPTION)) }
    assertEquals(0, g.setAside())
    assertNull(g.rollbackTo(5))
    assertNull(g.setAsideProblem(5))
    assertEquals(0, store.writes)
  }

  @Test fun onlyTheBundleOnTrialCounts() {
    val g = guard()
    g.runsHealthy(4)
    assertEquals(CrashStep.None, g.failed(4, CrashKind.EXCEPTION), "proved healthy: its later failures are not counted")
    assertEquals(CrashStep.None, g.failed(null, CrashKind.LOAD), "no verified sequence (the network, the signature): not the bundle's")
    g.loadStarting(5)
    assertEquals(CrashStep.None, g.failed(6, CrashKind.LOAD))
    assertEquals(0, g.ledger().failures)
  }

  @Test fun aNewerBundleTakesTheTrialOverWithAFreshCount() {
    val g = guard()
    g.loadStarting(5)
    g.failed(5, CrashKind.LOAD)
    g.loadStarting(6)
    assertEquals(CrashLedger(trial = 6, running = true), g.ledger())
  }

  /** 5 runs here, on trial, with one failure from the start before; its manifest is the one kept for it. */
  private fun fiveRunsAfterOneFailure(): CrashGuard {
    guard().loadStarting(5)
    assertEquals(CrashStep.Counted(5, 1, CrashKind.PROCESS), guard().atStart())
    return guard().apply {
      loadStarting(5)
      loaded(5, "https://b.example/v5", manifest(5))
      windowOpened(5)
    }
  }

  @Test fun anUpdateThatFailsLeavesTheRunningBundlesTrialAsItWas() {
    val g = fiveRunsAfterOneFailure()
    val before = g.ledger()
    g.loadStarting(6) // in place, or in an app of its own when its failure is acted on
    assertEquals(CrashStep.None, g.loadFailed(6, theBundles = false)) // its download broke off
    assertEquals(before, g.ledger(), "a download")
    g.loadStarting(6)
    assertEquals(CrashStep.None, g.loadFailed(6, theBundles = true))
    assertEquals(before, g.ledger(), "its code")
    assertEquals(CrashStep.SetAside(5, 2, CrashKind.PROCESS), guard().atStart(), "5's second failure, at the next start")
  }

  @Test fun anUpdateSetAsideLeavesTheRunningBundlesTrialToo() {
    val g = guard(threshold = 1)
    g.loadStarting(5)
    g.loaded(5, "https://b.example/v5", manifest(5))
    g.windowOpened(5)
    g.loadStarting(6)
    assertEquals(CrashStep.SetAside(6, 1, CrashKind.LOAD), g.loadFailed(6, theBundles = true))
    assertEquals(CrashLedger(trial = 5, running = true, setAside = 6), g.ledger())
    assertTrue(g.healthy(5))
    assertEquals(KeptBundle(5, "https://b.example/v5", manifest(5)), g.kept())
  }

  @Test fun anUpdateThatLoadsTakesTheTrialOver() {
    val g = fiveRunsAfterOneFailure()
    g.loadStarting(6)
    g.loaded(6, "https://b.example/v6", manifest(6))
    assertEquals(CrashLedger(trial = 6), g.ledger())
    assertEquals(CrashStep.Counted(6, 1, CrashKind.EXCEPTION), g.failed(6, CrashKind.EXCEPTION))
  }

  @Test fun aRecordThatCouldNotBeWrittenIsWrittenAtTheNextChance() {
    val said = mutableListOf<String>()
    val g = CrashGuard(store, "keliver-production-abcd", threshold = 1, log = { said += it }).apply { screens(true) }
    g.loadStarting(5)
    store.full = true
    assertEquals(CrashStep.SetAside(5, 1, CrashKind.EXCEPTION), g.failed(5, CrashKind.EXCEPTION))
    assertEquals(5, g.setAside(), "this process knows it")
    assertEquals(0, guard().setAside(), "it is not on the device")
    g.screens(false)
    assertEquals(1, said.size, "said once: $said")
    store.full = false
    g.screens(true)
    assertEquals(5, guard().setAside())
    val writes = store.writes
    g.screens(false)
    assertEquals(writes, store.writes, "nothing is left to write")
  }

  @Test fun provingHealthyKeepsTheBundleToGoBackTo() {
    val g = guard()
    g.runsHealthy(4)
    assertEquals(CrashLedger(healthy = 4), g.ledger())
    assertFalse(g.onTrial(4))
    assertFalse(g.healthy(4), "once")
    // A cache start of a bundle on trial keeps the manifest kept at its network load.
    g.loadStarting(5)
    g.loaded(5, "https://b.example/v5", manifest(5))
    g.loadStarting(5)
    g.loaded(5, null, null)
    assertTrue(g.healthy(5))
    store.values["crashLedger-keliver-production-abcd"] = CrashLedger(setAside = 6, healthy = 5).encode()
    assertEquals(KeptBundle(5, "https://b.example/v5", manifest(5)), g.rollbackTo(6))
  }

  @Test fun aSetAsideBundleIsRefusedUntilANewerArrives() {
    val g = guard()
    g.runsHealthy(4)
    g.loadStarting(5)
    g.failed(5, CrashKind.EXCEPTION)
    g.failed(5, CrashKind.EXCEPTION)
    assertNotNull(g.setAsideProblem(5)).let { assertTrue(it.startsWith(SET_ASIDE_REFUSED), it) }
    assertNull(g.setAsideProblem(4), "the healthy one")
    assertNull(g.setAsideProblem(6), "a newer one")
    assertNull(g.setAsideProblem(null), "the floor refuses an unsequenced manifest; this does not")
    // The set-aside one never goes on trial again; a newer one does.
    g.loadStarting(5)
    assertEquals(0, g.ledger().trial)
    g.loadStarting(6)
    assertEquals(6, g.ledger().trial)
    assertEquals(5, g.setAside())
  }

  @Test fun rollbackGoesOnlyToTheHealthyBundleAndOnlyWhenTheFloorsOwnIsSetAside() {
    val g = guard()
    g.runsHealthy(4)
    // 5 loads (the floor rises to 5) and fails twice.
    g.loadStarting(5)
    assertNull(g.rollbackTo(5), "nothing set aside: the floor holds")
    g.failed(5, CrashKind.EXCEPTION)
    assertNull(g.rollbackTo(5), "one failure is not the threshold")
    g.failed(5, CrashKind.EXCEPTION)
    assertTrue(g.floorSetAside(5))
    val back = assertNotNull(g.rollbackTo(5))
    assertEquals(4, back.sequence)
    assertEquals(manifest(4), back.manifest)
    // A newer bundle raised the floor past the set-aside one: no going back below it.
    assertNull(g.rollbackTo(6))
    assertFalse(g.floorSetAside(6))
  }

  @Test fun theHealthyBundleIsKeptWithNothingSetAsideToo() {
    val g = guard()
    assertNull(g.kept())
    g.runsHealthy(4)
    assertEquals(4, assertNotNull(g.kept()).sequence)
    assertNull(g.rollbackTo(4), "kept, and nothing to go back from")
    g.loadStarting(5)
    assertEquals(4, assertNotNull(g.kept()).sequence, "5 is on trial")
    // 5 proves healthy from the cache, which hands no manifest over: 4's is not 5's.
    g.loaded(5, null, null)
    assertTrue(g.healthy(5))
    assertNull(g.kept())
    g.runsHealthy(6)
    assertNull(guard(threshold = 0).kept(), "crash rollback is off")
  }

  /** 4 proved healthy, 5 (the floor) was set aside: the host goes back to 4. */
  private fun CrashGuard.wentBackTo4() {
    runsHealthy(4)
    loadStarting(5)
    failed(5, CrashKind.EXCEPTION)
    failed(5, CrashKind.EXCEPTION)
    assertEquals(4, assertNotNull(rollbackTo(5)).sequence)
  }

  @Test fun theBundleGoneBackToGetsATrialOfItsOwn() {
    val g = guard()
    g.wentBackTo4()
    g.loadStarting(4)
    assertEquals(CrashLedger(trial = 4, running = true, setAside = 5, healthy = 4), g.ledger(), "4 is on trial again")
    assertTrue(g.onTrial(4))
    // From the kept manifest, which loads through a pinned URL: the same manifest is kept again.
    g.loaded(4, "https://b.example/bundles/v4/manifest.zipline.json", manifest(4))
    g.windowOpened(4)
    assertTrue(g.healthy(4))
    assertEquals(CrashLedger(setAside = 5, healthy = 4), g.ledger())
    assertEquals(4, assertNotNull(g.rollbackTo(5)).sequence, "still the bundle to go back to")
    // A cache start of it keeps no manifest of its own, and loses nothing.
    g.loadStarting(4)
    g.loaded(4, null, null)
    assertTrue(g.healthy(4))
    assertEquals(4, assertNotNull(g.rollbackTo(5)).sequence)
  }

  @Test fun aBundleGoneBackToThatFailsLeavesTheAppsViewAndIsNotRetried() {
    val g = guard()
    g.wentBackTo4()
    // 4 crashes too (the data 5 migrated, say): the process dies while it shows, twice.
    g.loadStarting(4)
    g.loaded(4, null, null)
    g.windowOpened(4)
    assertEquals(CrashStep.Counted(4, 1, CrashKind.PROCESS), g.atStart())
    assertNotNull(g.rollbackTo(5), "one failure: it runs again")
    g.loadStarting(4)
    assertEquals(CrashStep.SetAside(4, 2, CrashKind.EXCEPTION), g.failed(4, CrashKind.EXCEPTION))
    assertEquals(CrashLedger(setAside = 5), g.ledger(), "forgotten; 5 stays set aside")
    assertNull(store.values["crashHealthy-keliver-production-abcd"], "its kept manifest is dropped")
    assertNull(g.rollbackTo(5), "nothing to go back to")
    assertTrue(g.floorSetAside(5), "the app's own view, start after start")
    assertNotNull(g.setAsideProblem(5))
    // Not retried: below the floor, it is no longer the exception to it.
    assertEquals(CrashStep.None, g.atStart())
    assertNull(g.rollbackTo(5))
    // A newer sequence ends it.
    assertFalse(g.floorSetAside(6))
    g.loadStarting(6)
    assertEquals(6, g.ledger().trial)
  }

  @Test fun theHealthyBundleIsOnTrialOnlyWhileTheHostHasGoneBackToIt() {
    val g = guard()
    g.runsHealthy(4)
    g.loadStarting(4)
    assertEquals(CrashLedger(healthy = 4), g.ledger(), "nothing set aside: 4 is simply healthy")
    assertEquals(CrashStep.None, g.failed(4, CrashKind.EXCEPTION))
  }

  @Test fun withNothingHealthyThereIsNothingToGoBackTo() {
    val g = guard()
    g.loadStarting(5)
    g.failed(5, CrashKind.LOAD)
    g.failed(5, CrashKind.LOAD)
    assertTrue(g.floorSetAside(5))
    assertNull(g.rollbackTo(5), "the app's own view")
  }

  @Test fun theKeptManifestMustBeTheHealthyOnes() {
    val g = guard()
    g.loadStarting(4)
    g.loaded(4, null, null) // from the cache: nothing kept
    assertTrue(g.healthy(4))
    g.loadStarting(5)
    g.failed(5, CrashKind.LOAD)
    g.failed(5, CrashKind.LOAD)
    assertNull(g.rollbackTo(5), "4 proved healthy, but this install keeps no manifest for it")
    // An unreadable record is no record.
    store.values["crashHealthy-keliver-production-abcd"] = "garbage"
    assertNull(g.rollbackTo(5))
    store.values["crashHealthy-keliver-production-abcd"] = KeptBundle(3, "https://b.example/v3", manifest(3)).encode()
    assertNull(g.rollbackTo(5), "a record for another sequence than the healthy one")
  }

  @Test fun anOversizedManifestIsNotKept() {
    val g = guard()
    g.loadStarting(4)
    g.loaded(4, "https://b.example/v4", "x".repeat(MAX_KEPT_MANIFEST_CHARS + 1))
    g.healthy(4)
    g.loadStarting(5)
    g.failed(5, CrashKind.LOAD)
    g.failed(5, CrashKind.LOAD)
    assertNull(g.rollbackTo(5))
  }

  /** Stands in for a host's IOException (java.io's on Android, okio's on iOS). */
  private class FakeIoException(message: String) : Exception(message)

  /** Named as Zipline's is: a guest's JavaScript error. */
  private class QuickJsException(message: String) : Exception(message)

  private val io: (Throwable) -> Boolean = { it is FakeIoException }

  private fun progress(modules: Int, block: CodeLoadProgress.() -> Unit = {}) = CodeLoadProgress().apply { manifestReady(modules); block() }

  @Test fun aLoadThatFailsBeforeItsCodeEvaluatesIsNotTheBundles() {
    // Offline, a 404 or a timeout on the first module: nothing evaluated.
    assertFalse(progress(3) { downloadFailed() }.failureIsTheBundles(FakeIoException("HTTP 404"), io))
    assertFalse(progress(3).failureIsTheBundles(IllegalStateException("signature"), io), "nothing evaluated: the signature, the floor, a bridge binding")
    assertFalse(progress(3).evaluationBegan)
  }

  @Test fun aModuleFetchThatFailsAfterAnotherEvaluatedIsNotTheBundles() {
    // Modules download concurrently: the first evaluated, then the third's download failed.
    val p = progress(3) { assertTrue(moduleLoadStart()); moduleLoadEnd(); downloadFailed() }
    assertTrue(p.evaluationBegan)
    assertFalse(p.failureIsTheBundles(FakeIoException("timeout"), io))
    // A module whose bytes do not match the sha256 its manifest signs: between modules, no download event.
    val mismatch = progress(3) { moduleLoadStart(); moduleLoadEnd() }
    assertFalse(mismatch.failureIsTheBundles(IllegalStateException("checksum mismatch for app"), io))
    // An I/O failure anywhere in the cause chain is not the bundle's, even while a module evaluates.
    val wrapped = progress(3) { moduleLoadStart() }
    assertFalse(wrapped.failureIsTheBundles(RuntimeException("load", FakeIoException("reset")), io))
  }

  @Test fun aFailureFromTheBundlesCodeIsTheBundles() {
    assertTrue(progress(3) { moduleLoadStart() }.failureIsTheBundles(IllegalStateException("threw"), io), "a module threw while it evaluated")
    assertTrue(progress(2) { repeat(2) { moduleLoadStart(); moduleLoadEnd() } }.failureIsTheBundles(IllegalStateException("take"), io), "after every module: the presenter")
    assertTrue(progress(3) { moduleLoadStart(); moduleLoadEnd(); mainFunctionStart() }.failureIsTheBundles(IllegalStateException("main"), io))
    assertTrue(progress(3) { moduleLoadStart(); moduleLoadEnd() }.failureIsTheBundles(RuntimeException("x", QuickJsException("TypeError")), io), "a QuickJS error")
    val second = progress(3)
    assertTrue(second.moduleLoadStart())
    assertFalse(second.moduleLoadStart(), "only the first module starts the trial")
  }

  @Test fun aModuleFetchThatFailsNeverSetsAGoodBundleAside() {
    val g = guard()
    g.runsHealthy(4)
    // Two starts whose module downloads fail before any code evaluated: never on trial.
    repeat(2) {
      val p = progress(3) { downloadFailed() }
      assertEquals(CrashStep.None, g.loadFailed(5, p.failureIsTheBundles(FakeIoException("offline"), io)))
    }
    assertEquals(CrashLedger(healthy = 4), g.ledger())
    // A start whose code began to evaluate (marker set) and whose later module fetch failed: the marker clears, nothing counts.
    g.loadStarting(5)
    val p = progress(3) { moduleLoadStart(); moduleLoadEnd(); downloadFailed() }
    assertEquals(CrashStep.None, g.loadFailed(5, p.failureIsTheBundles(FakeIoException("offline"), io)))
    assertEquals(CrashLedger(trial = 5, healthy = 4), g.ledger())
    assertEquals(CrashStep.None, g.atStart(), "no marker left: the next start counts nothing")
    assertNull(g.rollbackTo(5))
    // Its code failing does count.
    assertEquals(CrashStep.Counted(5, 1, CrashKind.LOAD), g.loadFailed(5, theBundles = true))
  }

  /** What the end of the crash window decided; null: it still waits for the guest. */
  private class Decision {
    var healthy: Boolean? = null
    var failure: Throwable? = null
  }

  /** The crash window of [sequence] has passed: asks whether the guest answers ([guestAnswers]). */
  private fun CrashGuard.windowPassed(sequence: Long, stillRuns: () -> Boolean = { true }, guestAnswers: suspend () -> Unit): Decision {
    val decision = Decision()
    val ask: suspend () -> Boolean = { healthyOnceItAnswers(sequence, guestAnswers, stillRuns) }
    ask.startCoroutine(Continuation(EmptyCoroutineContext) { r -> r.fold({ decision.healthy = it }, { decision.failure = it }) })
    return decision
  }

  @Test fun aBundleThatIsStillBusyAtTheEndOfItsWindowIsNotHealthyUntilItAnswers() {
    val g = guard()
    g.loadStarting(5)
    g.loaded(5, "https://b.example/v5", manifest(5))
    g.windowOpened(5)
    var answer: Continuation<Unit>? = null
    val decision = g.windowPassed(5) { suspendCoroutine { answer = it } }
    assertNull(decision.healthy, "the guest has not answered")
    assertEquals(CrashLedger(trial = 5, running = true), g.ledger(), "still on trial, with the marker: ending the app now counts")
    assertNotNull(answer).resume(Unit)
    assertEquals(true, decision.healthy)
    assertEquals(5, g.ledger().healthy)
  }

  @Test fun aBundleThatStopsAnsweringTwiceGoesBackToTheLastHealthyOne() {
    val g = guard()
    g.runsHealthy(4)
    for (failures in 1..2) {
      g.loadStarting(5)
      g.loaded(5, "https://b.example/v5", manifest(5))
      g.windowOpened(5)
      var failed = false
      // The guest is ended in the turn it was asked in: its failure is told, then its thread answers.
      val decision = g.windowPassed(5, stillRuns = { !failed }) {
        val step = g.failed(5, CrashKind.EXCEPTION)
        assertEquals(if (failures == 1) CrashStep.Counted(5, 1, CrashKind.EXCEPTION) else CrashStep.SetAside(5, 2, CrashKind.EXCEPTION), step)
        failed = true
      }
      assertNull(decision.failure)
      assertEquals(false, decision.healthy)
      assertEquals(4, g.ledger().healthy)
    }
    assertEquals(4, assertNotNull(g.rollbackTo(5)).sequence)
    assertNotNull(g.setAsideProblem(5))
  }

  @Test fun theReportDetailSaysWhatRunsInstead() {
    val step = CrashStep.SetAside(5, 2, CrashKind.EXCEPTION)
    val back = crashRollbackDetail(step, 2, crashGoingBackTo(4))
    assertEquals(
      "crash rollback: sequence 5 set aside after 2 of 2 failures on this install (the last: its code threw); " +
        "going back to sequence 4, which ran on this install before it",
      back,
    )
    assertTrue(CRASH_TO_APP_VIEW in crashRollbackDetail(step, 2, CRASH_TO_APP_VIEW))
    assertTrue(CRASH_TO_NEWER in crashRollbackDetail(step, 2, CRASH_TO_NEWER))
    assertFalse(CRASH_TO_APP_VIEW in back || CRASH_TO_NEWER in back)
  }
}
