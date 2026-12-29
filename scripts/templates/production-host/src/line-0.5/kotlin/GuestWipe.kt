/*
 * wipeGuestData() (docs/DEVICE_HOST.md, "Sign-out: wiping the guest's data"): the guest that runs is ended, what guests stored on
 * this phone goes, and a guest starts again on its first screen. Here is what both hosts share of it: the calls of a guest from
 * before the wipe, which neither reach the host nor get an answer any more ([GuestEra]), and the database that can be deleted while
 * the host runs ([WipeableSqlHost]). The SAME file is in the Android and the iOS host.
 */
package @@PACKAGE@@

import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The report's detail when a guest loaded because the one before it was wiped ([reportReason]: `wiped`). */
internal const val GUEST_WIPED = "started again after wipeGuestData()"

/**
 * The host's own record of the wipes (its preferences): how many there were, whether the last one has yet to finish, and whether what it
 * has left is only images or saved frames ([GUEST_WIPE_DATABASE_GONE]: the database is a new guest's by now, and no start deletes that).
 */
internal const val GUEST_WIPES = "guestWipes"
internal const val GUEST_WIPE_UNFINISHED = "guestWipeUnfinished"
internal const val GUEST_WIPE_DATABASE_GONE = "guestWipeDatabaseGone"

/** What the guest starts again from after a wipe ([startAfterWipe]). */
internal enum class AfterWipe {
  /** The stored release, from Zipline's cache. */
  STORED,

  /** The release that ran, from the manifest crash rollback keeps of it: no server is asked for it. */
  KEPT,

  /** The release that ran, from the server; the stored one when that fails. */
  SERVER,
}

/**
 * The stored release ([stored]: its sequence; null: not recorded) when it has run here ([floor]: the newest sequence that has), or the
 * last check on this channel named it or a newer one ([named]; null: none did). Else it was downloaded, never ran, and may have been
 * withdrawn since: the release that ran ([ran]) is loaded again, from its kept manifest when it is the one crash rollback keeps
 * ([kept]: CrashGuard.kept's sequence; null: none).
 */
internal fun startAfterWipe(stored: Long?, floor: Long, named: Long?, ran: Long?, kept: Long?): AfterWipe = when {
  (stored ?: 0) <= maxOf(floor, named ?: 0) -> AfterWipe.STORED
  ran != null && ran == kept -> AfterWipe.KEPT
  else -> AfterWipe.SERVER
}

/**
 * The time between two wipes, for the calls of the guests that start in it. Once it has [ended], a call of theirs never returns: it
 * does not fail, because a guest that is being closed, or was not shown yet, would take that for an error of its own. What was under
 * way is cancelled: a request, and a statement (a write that runs has a few seconds to finish, unheard: EndableStatements; one that
 * waits for its turn does not begin). [begun] false: the wipe before it is still deleting, and calls wait.
 */
internal class GuestEra(begun: Boolean) {
  private val begun = CompletableDeferred<Unit>().also { if (begun) it.complete(Unit) }
  private val over = CompletableDeferred<Unit>()

  val ended: Boolean get() = over.isCompleted

  fun begin() {
    begun.complete(Unit)
  }

  fun end() {
    over.complete(Unit)
  }

  /** What [block] returns or throws, unless the era ends first. [notRun]: called when [block] never began. */
  suspend fun <T> call(notRun: () -> Unit = {}, block: suspend () -> T): T {
    var ran = false
    try {
      begun.await()
      if (!ended) ran = true
    } finally {
      if (!ran) notRun()
    }
    if (!ran) awaitCancellation()
    return coroutineScope {
      val work = async(start = CoroutineStart.UNDISPATCHED) { runCatching { block() } }
      val result = select<Result<T>?> {
        over.onAwait { null }
        work.onAwait { it }
      }
      if (result == null || ended) {
        work.cancel()
        awaitCancellation()
      }
      result.getOrThrow()
    }
  }
}

/** The era one app's services were bound in, taken on the guest's thread and read on the main one. */
internal class GuestSeat {
  @Volatile private var era: GuestEra? = null

  /** Whether the app's guest began before the last wipe: it may hold what was wiped. */
  val stale: Boolean get() = era?.ended == true

  /** The current era ([now]), as this app's. A wipe that begins at this moment sees it here, or its own era is taken. */
  fun take(now: () -> GuestEra): GuestEra {
    while (true) {
      val current = now()
      era = current
      if (now() === current) return current
    }
  }
}

/** HostSqlDriver for the guests of one [era]. */
internal class EraSqlDriver(private val delegate: HostSqlDriver, private val era: GuestEra) : HostSqlDriver {
  override suspend fun execute(sql: String, args: List<String?>): SqlRows = era.call { delegate.execute(sql, args) }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows = era.call { delegate.executeBatch(statements) }
}

/** HostHttp for the guests of one [era]. */
internal class EraHostHttp(private val delegate: HostHttpProvider, private val era: GuestEra) : HostHttpProvider {
  override suspend fun execute(request: HttpRequest): HttpResponse = era.call { delegate.execute(request) }

  /** As [execute]. [delegate] closes the guest's [listener] when it has it. */
  override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse =
    era.call(notRun = { runCatching { listener.close() } }) { delegate.executeWithProgress(request, listener) }
}

/**
 * The threads the app's bridges run on, for the guests of one [era]: once it has ended, a call's coroutine is cancelled before it
 * runs, so the app's code does not begin; one that is under way goes no further than its next suspension, and its `finally` runs.
 */
internal class EraDispatcher(private val target: CoroutineDispatcher, private val era: GuestEra) : CoroutineDispatcher() {
  override fun isDispatchNeeded(context: CoroutineContext): Boolean = true

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    if (era.ended) context[Job]?.cancel()
    target.dispatch(context, block)
  }

  override fun toString(): String = "EraDispatcher($target)"
}

/**
 * The guests' database, which [wipe] closes and deletes, and the next statement makes again. One statement at a time, so a wipe waits
 * for the one that runs, which the end of its [GuestEra] has cancelled. While files of a wiped database are left ([unfinished]: the process
 * ended during the wipe), nothing opens it: they are deleted first, or the call fails. [delete]: false when a file is still there. What
 * [open], [close], [delete], [deleteRest] or [record] throws fails that step, never the app or a load.
 */
internal class WipeableSqlHost<H : HostSqlDriver>(
  unfinished: Boolean,
  private val open: () -> H,
  private val close: (H) -> Unit,
  private val delete: () -> Boolean,
  /** [GUEST_WIPE_DATABASE_GONE]: of an [unfinished] wipe only the rest is left. */
  databaseGone: Boolean = false,
  /** Deletes what guests stored beside the database, their images and saved frames; false when something is still there. */
  private val deleteRest: () -> Boolean = { true },
  /** Records that the database is gone, and with it the rest or not (then the wipe is over); false when that could not be written. */
  private val record: (restGone: Boolean) -> Boolean = { true },
  private val log: (String) -> Unit = {},
) : HostSqlDriver {
  private val turn = Mutex()
  private var host: H? = null
  private var leftover = unfinished && !databaseGone
  private var restLeft = unfinished

  /** Finishes a wipe and opens the database before a guest loads. When that fails the guest loads all the same: each statement tries again, or fails. */
  suspend fun ready() {
    turn.withLock { runCatching { opened() }.onFailure { log("the guest's database is not open, and its statements fail (${it::class.simpleName})") } }
  }

  override suspend fun execute(sql: String, args: List<String?>): SqlRows = turn.withLock { opened().execute(sql, args) }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows = turn.withLock { opened().executeBatch(statements) }

  /** False when something could not be deleted, or that not recorded. No guest gets a database until the old one is deleted. */
  suspend fun wipe(): Boolean = turn.withLock {
    restLeft = true
    leftover = true
    val old = host
    host = null
    val restGone = done(deleteRest)
    if (old != null) runCatching { close(old) }
    finish(restGone)
    !restLeft
  }

  private fun done(step: () -> Boolean): Boolean = runCatching(step).getOrDefault(false)

  private fun finish(restGone: Boolean) {
    if ((leftover && !done(delete)) || !done { record(restGone) }) return
    leftover = false
    restLeft = !restGone
  }

  private fun opened(): H = host ?: run {
    if (restLeft) finish(done(deleteRest))
    check(!leftover) { "HostSqlDriver refused: the guest's old data could not be deleted, so its database is not opened" }
    open().also { host = it }
  }
}
