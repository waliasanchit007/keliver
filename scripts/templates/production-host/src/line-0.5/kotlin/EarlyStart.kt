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

/** What the host does when [showStoredInTime] says so. Main thread. [A]: the lookup's answer; [L]: a load held in an app of its own. */
internal interface EarlyStart<A : Any, L : Any> {
  /** Whether the stored release is what [answer] names, or the lookup failed (null): it is the one to show. Logs what the lookup said. */
  fun storedIsRight(answer: A?): Boolean

  /** Shows the stored release, as confirmed by [answer], or as what is left when the lookup failed (null). */
  fun showStored(answer: A?)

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
 * release shows, if it loaded. An answer that is there at that very moment wins. Returns when nothing is left to wait for.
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
    if (host.storedIsRight(named) || named == null) {
      host.showStored(named)
      return@coroutineScope
    }
    val outcome = CompletableDeferred<Boolean>()
    val load = host.load(named, outcome)
    val inTime = select {
      outcome.onJoin { true }
      timeUp.onAwait { yield().let { outcome.isCompleted } }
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
