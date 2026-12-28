/*
 * A start does not wait for a slow server (docs/DEVICE_HOST.md, "Start policy"): with a good stored release, a screen shows it at
 * the latest SHOW_STORED_AFTER_MILLIS (BundleIndex.kt) after the start, while the lookup and the download go on with their own
 * limits. What they bring after that is an update found after a start from the cache: for the next start, or for a return to the
 * app, never swapped under a person who is already using the screen. The SAME file is in the Android and the iOS host; the hosts
 * act through [EarlyStart], and the order of events is decided here, so that a test can run it with a clock of its own.
 */
package @@PACKAGE@@

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

/** Why the stored release shows although nothing confirmed it: the report's detail ([reportReason]: `slow-lookup`, `slow-download`). */
internal const val SHOWN_EARLY_LOOKUP = "shown early: the lookup had not answered"
internal const val SHOWN_EARLY_DOWNLOAD = "shown early: the release the lookup named had not loaded"

/**
 * Whether a start may show the stored release before the server has spoken. Not under network-first when the app or the index's
 * override chose it (that is the way to ask that nothing unconfirmed shows), not when crash rollback has a say, and not under
 * cache-first, which never waits. A start that is network-first only because an earlier lookup found a newer release may.
 * The stored release itself is still held to the key, the floor, the set-aside sequences and the channel by the host's checker.
 */
internal fun mayShowStoredEarly(policy: KeliverStartPolicy, mode: KeliverStartPolicy, cached: Boolean, crashRollback: Boolean): Boolean =
  cached && !crashRollback && policy != KeliverStartPolicy.NETWORK_FIRST && mode != KeliverStartPolicy.CACHE_FIRST

/**
 * Whether the stored release ([stored]: its sequence as recorded; null: from before one was) may show before the one the server named
 * ([named]) has loaded. Only when the named one is newer: a stored release may never have run here (it loaded late, for this start),
 * and a server that names an older one, or the same sequence built again, may have halted it. Then the start waits for the named
 * release, as it does with nothing stored, and falls back to the stored one only when that fails.
 */
internal fun storedMayShowBefore(stored: Long?, named: Long?): Boolean = named != null && named > (stored ?: 0)

/**
 * Whether the stored release is the one the lookup named ([named]: its sequence), when the two have the same URL and sha256. Those
 * are the recorded release's, and Zipline's cache may hand over an older one that has run here (the one at [floor]) in its place: a
 * recorded release that loaded late and never ran is the usual case. So what loaded is compared ([sequence]; [loaded] null: not yet).
 * At the floor or below, nothing older than the named one could have loaded; a load that failed shows nothing older either.
 */
internal fun storedIsTheNamed(named: Long?, floor: Long, loaded: Boolean?, sequence: Long?): Boolean = when {
  named == null || named <= floor || loaded == false -> true
  loaded == null -> false
  else -> sequence == null || sequence >= named
}

/**
 * Whether an update check finds nothing to do because the running release is at the URL the lookup named ([sameUrl]). After a start
 * from the cache ([fromCache]) that URL is the recorded release's, and what runs may be older ([running], [named]: the sequences).
 */
internal fun alreadyRuns(sameUrl: Boolean, fromCache: Boolean, running: Long?, named: Long): Boolean =
  sameUrl && !(fromCache && running != null && running < named)

/** What becomes of a release that loaded beside the stored one, after that one showed. */
internal enum class LateLoad { FAILED, BELOW_FLOOR, SWAP_IN, KEEP }

/**
 * [loaded]: whether it loaded; [sequence]: the one its manifest signs; [floor]: the rollback floor now, which the running release may
 * have raised since that manifest was checked; [waits]: whether it is for the next start, no check having asked for it meanwhile.
 * Below the floor nothing is recorded or swapped in: the next start would refuse it, and have nothing to show.
 */
internal fun afterLateLoad(loaded: Boolean, sequence: Long?, floor: Long, waits: Boolean): LateLoad = when {
  !loaded -> LateLoad.FAILED
  (sequence ?: 0) < floor -> LateLoad.BELOW_FLOOR
  waits -> LateLoad.KEEP
  else -> LateLoad.SWAP_IN
}

/** What the host does when [showStoredInTime] says so. Main thread. [A]: the lookup's answer; [L]: a load held in an app of its own. */
internal interface EarlyStart<A : Any, L : Any> {
  /**
   * Whether [storedIsRight] can only be said once the stored release has loaded: [answer] names the recorded one, and that one has
   * never run here, so that Zipline's cache may hand over an older one ([storedIsTheNamed]).
   */
  fun waitsForStored(answer: A): Boolean

  /** Whether the stored release is what [answer] names, or the lookup failed (null): it is the one to show. Logs what the lookup said. */
  fun storedIsRight(answer: A?): Boolean

  /** Shows the stored release, as confirmed by [answer], or as what is left when the lookup failed (null). */
  fun showStored(answer: A?)

  /** Whether the stored release may show while the one [answer] names still loads (the function of the same name). Logs it when not. */
  fun storedMayShowBefore(answer: A): Boolean

  /** Loads the release [answer] names, held. [outcome] is completed with whether it loaded, and cancelled if the host drops it. */
  fun load(answer: A, outcome: CompletableDeferred<Boolean>): L

  /** In time: closes the stored release's app, and [named] is the host's, loaded or failed (then it falls back as ever). */
  fun showNamed(named: L)

  /** The time is up: shows the stored release. [waiting]: the load of a newer one, which goes on as an update; null: no answer yet. */
  fun showStoredEarly(waiting: L?)

  /** The answer came after [showStoredEarly]: whether to load what it names, as an update. Logs it. */
  fun loadsLate(answer: A?): Boolean

  /** The late load [late] began. */
  fun lateLoadStarted(late: L)

  /** After [showStoredEarly]: the update [named] loaded, or did not. */
  fun updateLoaded(named: L, loaded: Boolean)
}

/**
 * One start with a stored release loading in an app of its own ([storedLoaded]: whether it loaded). The answer and the named
 * release have until [afterMillis] from now, and until a screen is on show ([onShow]: nobody waits before that); then the stored
 * release shows, if it loaded and is older than the named one ([storedMayShowBefore]). An answer that names a recorded release which
 * never ran here waits for the stored one's load first, [afterMillis] at most ([EarlyStart.waitsForStored]). An answer that is there at that very moment wins. Returns when nothing is left to wait for.
 */
internal suspend fun <A : Any, L : Any> showStoredInTime(
  host: EarlyStart<A, L>,
  afterMillis: Long,
  storedLoaded: CompletableDeferred<Boolean>,
  onShow: StateFlow<Boolean>,
  lookup: suspend () -> A?,
) = coroutineScope {
  val timeUp = async {
    delay(afterMillis)
    if (!storedLoaded.await()) awaitCancellation() // nothing to show early: the start waits, as it always did
    onShow.first { it }
  }
  val answer = async { lookup() }
  try {
    val answered = select {
      answer.onAwait { true }
      timeUp.onAwait { yield().let { answer.isCompleted } } // what arrives at this very moment counts
    }
    if (!answered) {
      host.showStoredEarly(null)
      val late = answer.await()
      if (!host.loadsLate(late) || late == null) return@coroutineScope
      val outcome = CompletableDeferred<Boolean>()
      val load = host.load(late, outcome)
      host.lateLoadStarted(load)
      outcome.join()
      if (!outcome.isCancelled) host.updateLoaded(load, outcome.await())
      return@coroutineScope
    }
    val named = answer.await()
    if (named != null && host.waitsForStored(named)) withTimeoutOrNull(afterMillis) { storedLoaded.await() }
    if (host.storedIsRight(named) || named == null) {
      host.showStored(named)
      return@coroutineScope
    }
    val outcome = CompletableDeferred<Boolean>()
    val storedMayShow = host.storedMayShowBefore(named)
    val load = host.load(named, outcome)
    val inTime = select {
      outcome.onJoin { true }
      if (storedMayShow) timeUp.onAwait { yield().let { outcome.isCompleted } }
    }
    if (inTime) {
      host.showNamed(load)
      return@coroutineScope
    }
    host.showStoredEarly(load)
    outcome.join()
    if (!outcome.isCancelled) host.updateLoaded(load, outcome.await())
  } finally {
    timeUp.cancel()
  }
}
