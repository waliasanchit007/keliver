/*
 * How a production host starts (docs/DEVICE_HOST.md, "Start policy"). The SAME file is in the
 * Android and the iOS host; keep them identical. Pure Kotlin: the decision is here, the hosts only
 * act on it.
 *
 * - NETWORK_FIRST: the lookup, then the manifest, from the network, before anything shows; the
 *   cache only when the lookup fails.
 * - PARALLEL (the default, DEFAULT_START_POLICY): the cached release starts loading at once, in a TreehouseApp of its own, while the
 *   lookup runs, and shows only once the lookup names that same manifest, or fails (when
 *   NETWORK_FIRST would show the cache too). When it names another, that app is closed and the named
 *   release loads from the network in a new one. So at start-up it never shows older code than
 *   NETWORK_FIRST would. Its guest code does start during the lookup, but its calls out (HostHttp,
 *   the app's bridges) wait until it shows, and fail without being sent when it is dropped
 *   ([CallGate]); nothing of it shows, and of crash rollback's records only its "not yet healthy"
 *   marker is written while it is held (no other app runs yet), cleared when it is dropped
 *   ([LoadFence]). HostSqlDriver is not held: a dropped release can have written to the app's
 *   local database.
 * - CACHE_FIRST: the cached release shows at once; the lookup runs in the background, and a newer
 *   release it finds makes the NEXT start NETWORK_FIRST.
 *
 * After a start from the cache under either, an update (on resume, live, checkForUpdate) loads in a
 * new TreehouseApp and is swapped in once it has loaded (Zipline takes no further manifest into an
 * app whose first load came from its cache); the running one stays when it fails. One such update
 * at a time. It writes no crash record until it is swapped in: the running app keeps its trial
 * (and its failure count) when the update is dropped or fails. Screens keep drawing the old app until the new app's content has its first changes,
 * and the old app is closed once no screen draws it.
 *
 * None of them changes what may run: every cached start goes through the host's cached-bundle
 * checker (the key, the rollback floor, set-aside sequences) and every network load through its
 * pinning client. A start that crash rollback has a say in is always NETWORK_FIRST.
 */
@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package @@PACKAGE@@

import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference

/** How a production host starts; [wireName] is how gradle.properties, HostConfig.kt and the index spell it. */
enum class KeliverStartPolicy(val wireName: String) {
  NETWORK_FIRST("network-first"),
  PARALLEL("parallel"),
  CACHE_FIRST("cache-first"),
  ;

  companion object {
    /** The policy [value] names, or null (empty, unknown, or not a string the hosts know). */
    fun parse(value: String?): KeliverStartPolicy? = entries.firstOrNull { it.wireName == value?.trim() }
  }
}

/** The policy when the app sets none: switch the default here, in one line. */
val DEFAULT_START_POLICY: KeliverStartPolicy = KeliverStartPolicy.PARALLEL

/** The index's key for the per-channel override: `"startPolicy": {"<channel>": "<policy>"}`. */
internal const val START_POLICY_INDEX_KEY = "startPolicy"

/**
 * Whether the app lets the index's override change its start policy: keliver.startPolicyOverride
 * (Android: gradle.properties; iOS: HostConfig.kt's START_POLICY_OVERRIDE), `any` (the default) or
 * `none`. True for `any`, false for `none`, null for anything else (the builds refuse it).
 */
internal fun parseStartPolicyOverride(value: String?): Boolean? = when (value?.trim()) {
  null, "", "any" -> true
  "none" -> false
  else -> null
}

/** The policy in force at a start, and where it came from. */
internal data class EffectiveStartPolicy(val policy: KeliverStartPolicy, val source: String)

/**
 * The app's [setting] (null: [DEFAULT_START_POLICY]), unless the index's override for this
 * channel, kept from the last index read ([storedOverride]), names a policy and the app allows
 * overrides ([overrideAllowed]: keliver.startPolicyOverride). An unknown override means the app's
 * own setting.
 */
internal fun effectiveStartPolicy(setting: KeliverStartPolicy?, storedOverride: String?, overrideAllowed: Boolean = true): EffectiveStartPolicy {
  val override = KeliverStartPolicy.parse(storedOverride)
  if (override != null && overrideAllowed) return EffectiveStartPolicy(override, "the release owner's override in the index")
  val ignored = if (override != null) "; the index's override ${override.wireName} is not allowed (startPolicyOverride none)" else ""
  if (setting != null) return EffectiveStartPolicy(setting, "the app's setting$ignored")
  return EffectiveStartPolicy(DEFAULT_START_POLICY, "the default$ignored")
}

/**
 * What a host knows before its lookup.
 * - [cached]: a release loaded from the network before, for this key and bundle server (its last
 *   good manifest URL).
 * - [crashRollback]: crash rollback has a say in this start (a bundle set aside at this start, or
 *   the floor's own bundle set aside: CrashGuard); [crashRollbackWhy] says which, for the log.
 * - [channel], [checkedChannel]: this host's channel, and the one its last recorded lookup was for
 *   (null: none recorded).
 * - [newestSeen]: the sequence that lookup named (null: none recorded); [floor]: the rollback
 *   floor, the newest sequence this install has run.
 * - [storedSequence]: the cached release's own sequence (null: not recorded). Above the floor it was
 *   downloaded for this start and has never run here, and the server may have withdrawn it since.
 * - [unfinished]: enough starts in a row ran a stored release and ended before their lookup did ([UnfinishedStarts.askFirst]).
 */
internal data class StartFacts(
  val policy: EffectiveStartPolicy,
  val cached: Boolean,
  val crashRollback: Boolean,
  val channel: String,
  val checkedChannel: String?,
  val newestSeen: Long?,
  val floor: Long,
  val crashRollbackWhy: String? = null,
  val storedSequence: Long? = null,
  val unfinished: Boolean = false,
)

/**
 * The starts in a row that ran a stored release and ended before their lookup did, this one included while it runs ([count]). Such a
 * release may have ended the app itself, and starts that ran it first every time would never hear of the release that mends it. One
 * such start is no sign of that (a user closes the app in its first second, too); [DEFAULT_CRASH_THRESHOLD] of them are, the count
 * at which crash rollback gives a new release up. Always that count, also where the app sets another, or turns crash rollback off:
 * asking the server first costs one wait, and gives nothing up. [pid] and [markedAt] (epoch ms; both 0 where the host gives none):
 * the process that ran the last of them, and when, to ask the system how it ended, as [CrashLedger] does.
 */
internal data class UnfinishedStarts(val count: Int = 0, val pid: Int = 0, val markedAt: Long = 0) {
  /** The server is asked before a stored release runs, and nothing shows before it has answered or failed. */
  val askFirst: Boolean get() = count >= DEFAULT_CRASH_THRESHOLD

  /** At a start: without the last one, when the system clearly says that the user or the system stopped it ([ended]: [ProcessExit.endedTheStart]; null: it does not say). */
  fun atStart(ended: (pid: Int, markedAtMillis: Long) -> Boolean? = { _, _ -> null }): UnfinishedStarts =
    if (count > 0 && ended(pid, markedAt) == false) UnfinishedStarts(count - 1) else this

  /** This start runs a stored release: it counts until its lookup has ended (then the record is removed). */
  fun oneMore(pid: Int = 0, now: Long = 0): UnfinishedStarts = UnfinishedStarts(count + 1, pid, now)

  fun encode(): String = "1;$count;$pid;$markedAt"

  companion object {
    /** A stored record, or none when it is unreadable. */
    fun decode(text: String?): UnfinishedStarts {
      val p = text?.split(';')?.takeIf { it.size == 4 && it[0] == "1" } ?: return UnfinishedStarts()
      val count = p[1].toIntOrNull()?.takeIf { it in 0..DEFAULT_CRASH_THRESHOLD } ?: return UnfinishedStarts()
      val pid = p[2].toIntOrNull()?.takeIf { it >= 0 } ?: return UnfinishedStarts()
      val markedAt = p[3].toLongOrNull()?.takeIf { it >= 0 } ?: return UnfinishedStarts()
      return UnfinishedStarts(count, pid, markedAt)
    }
  }
}

/** Where a host keeps [UnfinishedStarts]: its preferences. From any thread. */
internal interface StartStore {
  fun read(): String?

  /** In memory, at once (null removes it): the disk is [flush]'s. */
  fun set(record: String?)

  /** What [set] left is on the disk when this returns. */
  fun flush()
}

/**
 * What both hosts do with that record in one start. [beside] runs a block now, off the main thread, and returns what waits for its
 * end. No start waits for the disk but its first guest code ([awaitWritten]), and none needs the main thread to record how its lookup
 * ended ([lookupAnswered]): code that froze that thread would keep the answer from every start.
 */
internal class StartRecord(private val store: StartStore, private val beside: (block: () -> Unit) -> (() -> Unit)) {
  @Volatile private var written: () -> Unit = {}

  /** The starts before this one ([UnfinishedStarts.atStart]). */
  fun earlier(ended: (pid: Int, markedAtMillis: Long) -> Boolean? = { _, _ -> null }): UnfinishedStarts =
    UnfinishedStarts.decode(store.read()).atStart(ended)

  /** This start is about to load a stored release: one more than [earlier], until its lookup has ended. */
  fun begins(earlier: UnfinishedStarts, pid: Int = 0, now: Long = 0) {
    store.set(earlier.oneMore(pid, now).encode())
    written = beside(store::flush)
  }

  /** On Zipline's thread, before a load's first guest code, which may end the process: practically always the write is long done. */
  fun awaitWritten() = written()

  /**
   * On the lookup's own thread: it [named] a release at [sequence], or failed. With nothing newer than the [floor] to load, this
   * start is over. Something newer has yet to load, which a stored release that ends the process would keep out: the host says when
   * ([over]), and until then the next start asks the server first, for the sequence it named is recorded too.
   */
  fun lookupAnswered(named: Boolean, sequence: Long?, floor: Long) {
    if (!named || (sequence != null && sequence <= floor)) over()
  }

  /** No start in a row is unfinished. Nothing waits for the write; if the process ends first, this start counts. */
  fun over() {
    if (store.read() == null) return
    store.set(null)
    beside(store::flush)
  }
}

/**
 * Whether crash rollback (CrashRollback.kt) has a say in this start, so that it must decide as
 * NETWORK_FIRST does: a bundle was set aside at this start ([startStep]), or the floor's own
 * bundle is set aside (the host goes back to the kept healthy one, or to the app's own view).
 */
internal fun crashRollbackDecides(guard: CrashGuard, startStep: CrashStep, floor: Long): Boolean =
  crashRollbackReason(guard, startStep, floor) != null

/** Why crash rollback has a say in this start ([crashRollbackDecides]), for the start's log line; null: it has none. */
internal fun crashRollbackReason(guard: CrashGuard, startStep: CrashStep, floor: Long): String? = when {
  startStep is CrashStep.SetAside -> "crash rollback set sequence ${startStep.sequence} aside at this start"
  guard.floorSetAside(floor) -> "the floor's own release (sequence $floor) is set aside by crash rollback"
  guard.rollbackTo(floor) != null -> "crash rollback has a healthy release to go back to (sequence ${guard.setAside()} is set aside)"
  else -> null
}

/** What this start does ([mode]), and why, for the start's log line. */
internal data class StartChoice(val mode: KeliverStartPolicy, val reason: String) {
  /** The `start policy:` log line. */
  fun logLine(policy: EffectiveStartPolicy): String =
    "start policy: ${policy.policy.wireName} (${policy.source}); this start: ${mode.wireName}, $reason"
}

/** What this start does, from [facts]. */
internal fun chooseStart(facts: StartFacts): StartChoice {
  val policy = facts.policy.policy
  val nf = KeliverStartPolicy.NETWORK_FIRST
  if (policy == nf) return StartChoice(nf, "the lookup first")
  if (!facts.cached) return StartChoice(nf, "nothing is cached for this key and bundle server")
  if (facts.crashRollback) return StartChoice(nf, facts.crashRollbackWhy ?: "crash rollback has a say in this start")
  if (facts.unfinished) return StartChoice(nf, "$DEFAULT_CRASH_THRESHOLD starts in a row ended before their lookup did: the server is asked before a stored release runs")
  val sameChannel = facts.checkedChannel == facts.channel
  if (sameChannel && facts.newestSeen != null && facts.newestSeen > facts.floor) {
    return StartChoice(nf, "the last lookup found sequence ${facts.newestSeen}, newer than ${facts.floor}, the newest run here")
  }
  if (facts.storedSequence != null && facts.storedSequence > facts.floor) {
    return StartChoice(nf, "the stored release, sequence ${facts.storedSequence}, has not run here (the newest that has is ${facts.floor}): the server is asked before it shows")
  }
  return when (policy) {
    KeliverStartPolicy.PARALLEL -> StartChoice(policy, "the cached release loads while the lookup runs; it shows once the lookup confirms it or fails")
    else -> if (!sameChannel) {
      StartChoice(nf, "no lookup recorded for channel ${facts.channel} yet")
    } else {
      StartChoice(policy, "the cached release shows now; the lookup runs in the background")
    }
  }
}

/** A PARALLEL start's next step, once its lookup is done. */
internal enum class ParallelStep {
  /** Show the release already loading from the cache. */
  SHOW_CACHED,

  /** Close that load's app (nothing of it shows) and load the release the lookup named from the network, in a new one. */
  LOAD_NAMED,
}

/**
 * A PARALLEL start, after the lookup: [namedUrl] and [namedSha256] are the manifest it named
 * (null: it failed, timed out or found nothing compatible), [cachedUrl] the cached release's and
 * [cachedSha256] the sha256 of the manifest bytes that release last loaded from (null: not
 * recorded, as by a host from before it was). The same URL with the same sha256 is the same
 * release: only then is it confirmed. The same URL held by the index to another sha256 is not
 * (the server's manifest is not the one cached, or the index is wrong): it loads from the network
 * as network-first loads it, held to the index's sha256, and a mismatch falls back to the cache
 * (W5), as it does under network-first. The relay's legacy lookup gives no sha256, so it confirms
 * nothing.
 *
 * What the cached load shows is held to [cachedSha256] too: the host builds its client with the
 * cached release's URL pinned to it, so when Zipline's cache misses or refuses the bundle and
 * Zipline fetches that manifest from the network, bytes other than the recorded ones are refused
 * (`manifest sha256 mismatch`) and nothing unchecked shows ([retryAfterShownCache] says what loads then).
 */
internal fun afterParallelLookup(namedUrl: String?, namedSha256: String?, cachedUrl: String, cachedSha256: String?): Pair<ParallelStep, String> = when {
  namedUrl == null -> ParallelStep.SHOW_CACHED to "the lookup failed: the cached release, as network-first would show"
  namedSha256 == null -> ParallelStep.LOAD_NAMED to "the relay's legacy lookup cannot confirm the cached release: loading $namedUrl"
  namedUrl == cachedUrl && cachedSha256 == null ->
    ParallelStep.LOAD_NAMED to "no sha256 is recorded for the cached manifest, so the lookup cannot confirm it: loading $namedUrl from the network; the cached load is dropped (not shown)"
  namedUrl == cachedUrl && !namedSha256.equals(cachedSha256, ignoreCase = true) ->
    ParallelStep.LOAD_NAMED to "the index holds $namedUrl to sha256 ${namedSha256.take(12)}…, not the cached manifest's ${cachedSha256.orEmpty().take(12)}…: loading it from the network; the cached load is dropped (not shown)"
  namedUrl == cachedUrl -> ParallelStep.SHOW_CACHED to "the lookup confirms the cached release"
  else -> ParallelStep.LOAD_NAMED to "the lookup names $namedUrl: loading it from the network; the cached load is dropped (not shown)"
}

/**
 * A PARALLEL start whose lookup confirmed the cached release ([step] SHOW_CACHED with a named
 * manifest): when that shown load then fails before any code ran (its manifest refused, its
 * download failed), the manifest it loads from the network instead, once, held to the index's
 * sha256, as network-first loads the release the index names. Null: nothing more loads (the lookup
 * failed, so the failure stands, as under network-first's start from the cache; or the start
 * loaded the named release in a new app). A failure that sets the bundle aside is crash rollback's,
 * not this.
 */
internal fun retryAfterShownCache(step: ParallelStep, namedUrl: String?, namedSha256: String?): Pair<String, String>? =
  if (step == ParallelStep.SHOW_CACHED && namedUrl != null && namedSha256 != null) namedUrl to namedSha256 else null

/** How long a first start pauses before it asks the bundle server again ([lookupAgainAfter]). */
internal const val LOOKUP_AGAIN_PAUSE_MILLIS = 1_000L

/** The least of the lookup's budget worth one more request ([lookupAgainAfter]). */
internal const val LOOKUP_AGAIN_LEAST_MILLIS = 1_000L

/** How many more times than the first a lookup request is asked ([lookupAgainAfter]). */
internal const val LOOKUP_ASKS_AGAIN_AT_MOST = 2

/**
 * A start's lookup request failed in a way another try can change (see [askAgain]): the pause
 * before asking again, or null to give up now. Only a start with [nothingCached] asks again
 * (with something cached, the cached release is what a failed lookup shows, and waiting longer
 * only delays it; with nothing cached, giving up shows "No bundle"), at most
 * [LOOKUP_ASKS_AGAIN_AT_MOST] times ([askedAgain] so far), and only while [leftMillis] of the
 * lookup's one budget (LOOKUP_BUDGET_MILLIS) leaves room for a pause and a request.
 */
internal fun lookupAgainAfter(nothingCached: Boolean, leftMillis: Long, askedAgain: Int = 0): Long? =
  if (nothingCached && askedAgain < LOOKUP_ASKS_AGAIN_AT_MOST && leftMillis >= LOOKUP_AGAIN_PAUSE_MILLIS + LOOKUP_AGAIN_LEAST_MILLIS) LOOKUP_AGAIN_PAUSE_MILLIS else null

/** What [askAgain] returns: the call's [value], and how many times the call was made ([asked], at least 1). */
internal class AskedAnswer<T>(val value: T, val asked: Int)

/**
 * The one first-start rule for a lookup request, with its time, sleep and call injected. Calls
 * [call]; when it throws something [stalled] calls a stall or a broken connection (a connect or
 * read timeout, a connection closed before a response, a connection refused), asks again per
 * [lookupAgainAfter]: at most twice, inside the budget that ends at [deadline] on [now]'s clock.
 * It throws what the last call threw, at once, for anything else (a TLS, cleartext or key refusal:
 * the app's setup has spoken; an HTTP answer is no throw at all and is never asked again), and
 * when [noNetwork] says the device has no active network (nothing changes that before the user
 * comes back or taps). [onAskAgain] hears the attempt about to be made, the pause and what failed.
 * Inline, so that [call] and [sleep] may suspend where the caller does (iOS: a suspending request and `delay`).
 */
internal inline fun <T> askAgain(
  nothingCached: Boolean,
  deadline: Long,
  now: () -> Long,
  sleep: (Long) -> Unit,
  noNetwork: () -> Boolean,
  stalled: (Throwable) -> Boolean,
  onAskAgain: (Int, Long, Throwable) -> Unit = { _, _, _ -> },
  call: () -> T,
): AskedAnswer<T> {
  var asked = 1
  while (true) {
    try {
      return AskedAnswer(call(), asked)
    } catch (e: Exception) {
      if (!stalled(e) || noNetwork()) throw e
      val pause = lookupAgainAfter(nothingCached, deadline - now(), askedAgain = asked - 1) ?: throw e
      asked++
      onAskAgain(asked, pause, e)
      sleep(pause)
    }
  }
}

/**
 * A later start() after "not loaded" (the lookup named a bundle and it could not load): looks up and loads again ([loadAgain]),
 * [loading] meanwhile. When that loads nothing (no answer, or the index still names a bundle that cannot load) the state goes back
 * to the failure, as a new attempt ([nextAttempt]) and not reported a second time. It does nothing unless the host's code is
 * [notLoaded] and the state is a [failure] the user can try again; so a second call while the first one loads does nothing. What
 * [loadAgain] throws goes to [onThrown], which logs it as the host's other failures (loadFailureForLog). Main thread.
 */
internal suspend fun <S, F : S> loadNotLoadedAgain(
  notLoaded: () -> Boolean,
  state: () -> S,
  setState: (S) -> Unit,
  loading: S,
  failure: (S) -> F?,
  nextAttempt: (F) -> F,
  onThrown: (Throwable) -> Unit,
  loadAgain: suspend () -> Unit,
) {
  if (!notLoaded()) return
  val failed = failure(state()) ?: return
  setState(loading)
  runCatching { loadAgain() }.onFailure(onThrown)
  if (state() == loading && notLoaded()) setState(nextAttempt(failed))
}

/**
 * One TreehouseApp's code loads, as the host sees them (a PARALLEL start's cached load, and an
 * update after a start from the cache, each load in an app of their own):
 * - LIVE: the host's app; its events act at once.
 * - HELD: not shown yet. Its events that touch the host's records (crash rollback's ledger, the
 *   load's outcome) are kept, in order, and act when it [goLive]s, or never, when it is [drop]ped.
 * - DROPPED: closed by the host; its events, late ones from Zipline's thread too, change nothing.
 *
 * [post] runs a block on the main thread, after what is already queued there. [run] and [onDrop]
 * are called on Zipline's thread or the main thread; [goLive] and [drop] on the main thread only.
 * [calls] holds the app's calls out while it is HELD ([CallGate]).
 *
 * [besideALiveApp]: HELD while another app is the host's (an update loading in a new app). Its code
 * starting ([codeStarts]) then marks nothing until it shows: the ledger's trial is the running
 * app's, and writing the update's would take that app's trial and failure count away.
 */
internal class LoadFence(
  held: Boolean,
  private val post: (() -> Unit) -> Unit,
  private val besideALiveApp: Boolean = false,
) {
  enum class Mode { LIVE, HELD, DROPPED }

  @Volatile var mode: Mode = if (held) Mode.HELD else Mode.LIVE
    private set
  private val kept = ArrayList<() -> Unit>() // main thread only

  /** The app's calls out (HostHttp, the app's bridges): open once it is LIVE, shut when it is dropped while HELD. */
  val calls: CallGate = CallGate(held)

  /** What [drop] undoes ([onDrop]); null once dropped. */
  private val dropHooks = AtomicReference<List<() -> Unit>?>(emptyList())

  /** Not dropped: the host's app, or one that may become it. */
  val live: Boolean get() = mode != Mode.DROPPED

  /**
   * [undo] runs (on the main thread) when this app is dropped: what a HELD app did at once, because
   * it is what the host would show (crash rollback's "not yet healthy" marker), undone. False when
   * it is already dropped: the caller undoes it itself.
   */
  fun onDrop(undo: () -> Unit): Boolean {
    while (true) {
      val hooks = dropHooks.load() ?: return false
      if (dropHooks.compareAndSet(hooks, hooks + undo)) return true
    }
  }

  /**
   * The app's first module evaluates: [mark] puts its bundle on trial (crash rollback's
   * loadStarting), [unmark] clears that marker. LIVE: marked now. HELD with no other app running (a
   * PARALLEL start's cached load): marked now too, as it is the release the host would show, so a
   * process that dies while it evaluates counts against it; unmarked when it is dropped. HELD
   * [besideALiveApp] (an update): marked only when it shows ([run]). DROPPED: nothing.
   */
  fun codeStarts(mark: () -> Unit, unmark: () -> Unit) {
    when (mode) {
      Mode.LIVE -> mark()
      Mode.HELD -> if (besideALiveApp) {
        run(mark)
      } else {
        mark()
        if (!onDrop(unmark)) unmark()
      }
      Mode.DROPPED -> Unit
    }
  }

  /** [block] now (LIVE), kept until [goLive] (HELD), or never (DROPPED). */
  fun run(block: () -> Unit) {
    when (mode) {
      Mode.LIVE -> block()
      Mode.DROPPED -> Unit
      // Kept on the main thread, in order; the mode may have changed by the time it gets there.
      Mode.HELD -> post {
        when (mode) {
          Mode.LIVE -> block()
          Mode.HELD -> kept += block
          Mode.DROPPED -> Unit
        }
      }
    }
  }

  /** The app is the host's now: what it kept acts, in the order it happened. */
  fun goLive() {
    if (mode != Mode.HELD) return
    mode = Mode.LIVE
    dropHooks.store(emptyList()) // nothing to undo: it is the host's app
    val blocks = kept.toList()
    kept.clear()
    blocks.forEach { it() }
    calls.open()
  }

  /**
   * The app is closed, or replaced: nothing it kept, and nothing it does from now on, acts. A HELD
   * app's calls out fail, unsent, and what it did at once is undone ([onDrop]); a LIVE one's calls
   * go on until it is closed (an app an update replaced: screens still draw it for a moment).
   */
  fun drop() {
    val wasHeld = mode == Mode.HELD
    mode = Mode.DROPPED
    kept.clear()
    val undo = dropHooks.exchange(null).orEmpty()
    if (wasHeld) {
      calls.shut()
      undo.forEach { it() }
    }
  }

  /**
   * [exception], reported as uncaught by this app's code, is only its close arriving late: the app
   * is DROPPED (an update replaced it, or a held load was dropped), and Treehouse's close of its
   * AppLifecycle went out after its Zipline had closed. That one is noise, logged as such; it is
   * not a crash of anything the user sees. Anything else, from any app, is still reported.
   */
  fun isLateClose(exception: Throwable): Boolean =
    mode == Mode.DROPPED && exception is IllegalStateException && exception.message == ZIPLINE_CLOSED
}

/** What Zipline throws for a call out after the Zipline closed ([LoadFence.isLateClose]). */
internal const val ZIPLINE_CLOSED = "Zipline closed"

/**
 * Whether one app's calls out (HostHttp, the app's bridges) may go: OPEN for the host's app; a
 * HELD app's ([LoadFence]) wait until it goes live ([open]) and fail, unsent, when it is dropped
 * ([shut]). For a live app [isOpen] is one read, so the gate costs it nothing. Any thread.
 */
internal class CallGate(held: Boolean) {
  private sealed interface State
  private object Open : State
  private object Shut : State
  private class Waiting(val waiters: List<(Boolean) -> Unit>) : State

  private val state = AtomicReference<State>(if (held) Waiting(emptyList()) else Open)

  val isOpen: Boolean get() = state.load() === Open

  /** [then] with true once the gate is open, false once it is shut: now, when that is decided already. */
  fun whenDecided(then: (open: Boolean) -> Unit) {
    while (true) {
      when (val s = state.load()) {
        Open -> return then(true)
        Shut -> return then(false)
        is Waiting -> if (state.compareAndSet(s, Waiting(s.waiters + then))) return
      }
    }
  }

  fun open() = decide(Open)

  fun shut() = decide(Shut)

  /** Decided once: a gate opened stays open. */
  private fun decide(to: State) {
    while (true) {
      val s = state.load() as? Waiting ?: return
      if (state.compareAndSet(s, to)) return s.waiters.forEach { it(to === Open) }
    }
  }
}

/**
 * A held first code load: a PARALLEL start's, until its lookup is done, or an update's loading in a
 * new app, until it has loaded. While [active], the load's outcome (its success or its failure, the
 * last one) is kept instead of acted on; [release] then acts on it, [drop] forgets it. A hold made
 * with [onKept] is told of each outcome it keeps ([onOutcome]'s `loaded`). Main thread only.
 */
internal class StartHold(active: Boolean, private val onKept: ((loaded: Boolean) -> Unit)? = null) {
  var active: Boolean = active
    private set
  private var outcome: (() -> Unit)? = null

  /** [action] now, or, while held, when [release]d (in place of an earlier outcome); [loaded]: a success. */
  fun onOutcome(loaded: Boolean, action: () -> Unit) {
    if (!active) return action()
    outcome = action
    onKept?.invoke(loaded)
  }

  /** Stops holding and acts on the kept outcome, if any. Returns whether there was one. */
  fun release(): Boolean {
    active = false
    val o = outcome ?: return false
    outcome = null
    o()
    return true
  }

  /** Stops holding and forgets the kept outcome. */
  fun drop() {
    active = false
    outcome = null
  }
}
