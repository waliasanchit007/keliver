package @@PACKAGE@@

import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpProgress
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What both hosts share of wipeGuestData() (GuestWipe.kt). */
class GuestWipeTest {
  private class Database(private val ran: MutableList<String>, private val name: String) : HostSqlDriver {
    var closed = false

    override suspend fun execute(sql: String, args: List<String?>): SqlRows {
      check(!closed) { "used after it was closed" }
      ran += "$name:$sql"
      return SqlRows()
    }

    override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows {
      statements.forEach { execute(it.sql, it.args) }
      return SqlRows()
    }
  }

  private class Server : HostHttpProvider {
    val asked = mutableListOf<String>()
    val answer = CompletableDeferred<HttpResponse>()
    var cancelled = 0

    override suspend fun execute(request: HttpRequest): HttpResponse {
      asked += request.path
      try {
        return answer.await()
      } catch (e: kotlinx.coroutines.CancellationException) {
        cancelled++
        throw e
      }
    }

    override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse = execute(request)
  }

  private fun CoroutineScope.now(block: suspend CoroutineScope.() -> Unit) = launch(start = CoroutineStart.UNDISPATCHED, block = block)

  /** Long enough for anything that was going to happen on this thread. */
  private suspend fun settle() = repeat(20) { yield() }

  @Test
  fun aCallOfTheCurrentGuestReturnsOrFailsAsItsHostSays() = runBlocking {
    val era = GuestEra(begun = true)
    assertEquals(7, era.call { 7 })
    // Not the same object: with assertions on, coroutines copy an exception to add the caller's stack to it.
    val thrown = runCatching { era.call { throw IOException("offline") } }.exceptionOrNull()
    assertTrue("$thrown", thrown is IOException && thrown.message == "offline")
  }

  @Test
  fun aRequestUnderWayIsCancelledAndItsAnswerNeverReachesTheOldGuest() = runBlocking {
    val era = GuestEra(begun = true)
    val server = Server()
    val http = EraHostHttp(server, era)
    var returned = false
    val call = now {
      http.execute(HttpRequest(method = "GET", path = "/me"))
      returned = true
    }
    era.end()
    settle()
    assertEquals(1, server.cancelled)
    server.answer.complete(HttpResponse(200, "{}"))
    settle()
    assertFalse("the old guest was answered", returned)
    assertTrue("it failed, which the guest would take for an error of its own", call.isActive)
    call.cancelAndJoin() // what closing the guest does
  }

  @Test
  fun aCallAfterTheWipeIsNeverSent() = runBlocking {
    val era = GuestEra(begun = true).apply { end() }
    val server = Server()
    val http = EraHostHttp(server, era)
    var closed = 0
    val listener = object : HostHttpProgressListener {
      override fun onProgress(progress: HttpProgress) = Unit

      override fun close() {
        closed++
      }
    }
    val calls = listOf(
      now { http.execute(HttpRequest(method = "GET", path = "/me")) },
      now { http.executeWithProgress(HttpRequest(method = "POST", path = "/file"), listener) },
    )
    settle()
    assertEquals(emptyList<String>(), server.asked)
    assertEquals(1, closed)
    calls.forEach { it.cancel() }
    calls.joinAll()
    assertEquals(1, closed)
  }

  @Test
  fun theNewGuestsCallsWaitUntilTheOldDataIsGone() = runBlocking {
    val era = GuestEra(begun = false)
    val ran = mutableListOf<String>()
    val sql = EraSqlDriver(Database(ran, "new"), era)
    val call = async(start = CoroutineStart.UNDISPATCHED) { sql.execute("SELECT", emptyList()) }
    settle()
    assertEquals(emptyList<String>(), ran)
    era.begin()
    call.await()
    assertEquals(listOf("new:SELECT"), ran)
  }

  @Test
  fun aBridgeCallOfTheOldGuestDoesNotRunAndOneUnderWayIsCancelled() = runBlocking {
    val era = GuestEra(begun = true)
    val here = coroutineContext[kotlin.coroutines.ContinuationInterceptor] as CoroutineDispatcher
    val bridges = CoroutineScope(coroutineContext + EraDispatcher(here, era) + kotlinx.coroutines.SupervisorJob())
    val steps = mutableListOf<String>()
    val underWay = bridges.launch {
      try {
        steps += "began"
        delay(50)
        steps += "went on"
      } finally {
        steps += "put away"
      }
    }
    settle()
    assertEquals(listOf("began"), steps)
    era.end()
    val late = bridges.launch { steps += "late" }
    joinAll(underWay, late)
    assertEquals(listOf("began", "put away"), steps)
  }

  @Test
  fun aWipeDeletesBetweenTwoStatementsAndTheNextOneOpensANewDatabase() = runBlocking {
    val ran = mutableListOf<String>()
    val made = mutableListOf<Database>()
    var files = 0
    val sql = WipeableSqlHost(
      unfinished = false,
      open = { Database(ran, "db${made.size + 1}").also { made += it; files = 1 } },
      close = { it.closed = true },
      delete = {
        ran += "delete"
        files = 0
        true
      },
    )
    sql.ready()
    sql.execute("INSERT", emptyList())
    assertTrue(sql.wipe())
    assertTrue(made.single().closed)
    assertEquals(0, files)
    assertTrue("twice in a row", sql.wipe())
    sql.executeBatch(listOf(SqlStatement("CREATE")))
    assertEquals(listOf("db1:INSERT", "delete", "delete", "db2:CREATE"), ran)
  }

  @Test
  fun aWipeWaitsForTheStatementThatRuns() = runBlocking {
    val finish = CompletableDeferred<Unit>()
    var closed = false
    val slow = object : HostSqlDriver {
      override suspend fun execute(sql: String, args: List<String?>): SqlRows {
        finish.await()
        check(!closed)
        return SqlRows()
      }

      override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows = SqlRows()
    }
    val sql = WipeableSqlHost(unfinished = false, open = { slow }, close = { closed = true }, delete = { true })
    val statement = async(start = CoroutineStart.UNDISPATCHED) { sql.execute("INSERT", emptyList()) }
    val wipe = async(start = CoroutineStart.UNDISPATCHED) { sql.wipe() }
    settle()
    assertFalse(closed)
    finish.complete(Unit)
    statement.await()
    assertTrue(wipe.await() && closed)
  }

  @Test
  fun whatAStoppedWipeLeftIsDeletedBeforeTheDatabaseIsOpened() = runBlocking {
    val steps = mutableListOf<String>()
    var stuck = true
    val sql = WipeableSqlHost(
      unfinished = true,
      open = { Database(steps, "db").also { steps += "open" } },
      close = {},
      delete = {
        steps += "delete"
        !stuck
      },
    )
    // A file that cannot be deleted: nobody reads it, and the guest loads.
    sql.ready()
    assertRefused(sql)
    assertFalse(sql.wipe())
    stuck = false
    sql.ready()
    sql.execute("SELECT", emptyList())
    assertEquals(listOf("delete", "delete", "delete", "delete", "open", "db:SELECT"), steps)
  }

  private suspend fun assertRefused(sql: HostSqlDriver) {
    assertTrue(runCatching { sql.execute("SELECT", emptyList()) }.exceptionOrNull()?.message.orEmpty().startsWith("HostSqlDriver refused: "))
  }

  /** The load goes on, each statement fails, and the first one that can open it does. */
  @Test
  fun aDatabaseThatCannotBeOpenedFailsStatementsNotTheLoad() = runBlocking {
    val steps = mutableListOf<String>()
    val said = mutableListOf<String>()
    var opens = false
    val sql = WipeableSqlHost(
      unfinished = false,
      open = { if (opens) Database(steps, "db") else error("damaged") },
      close = {},
      delete = { true },
      log = { said += it },
    )
    sql.ready()
    assertTrue(said.single().endsWith("(IllegalStateException)"))
    assertEquals("damaged", runCatching { sql.execute("SELECT", emptyList()) }.exceptionOrNull()?.message)
    assertTrue("there is nothing to close", sql.wipe())
    opens = true
    sql.execute("SELECT", emptyList())
    assertEquals(listOf("db:SELECT"), steps)
  }

  /** What throws in a wipe is a step that failed: the old database is still nobody's. */
  @Test
  fun aStepOfTheWipeThatThrowsLeavesTheOldDatabaseToNobody() = runBlocking {
    for (broken in listOf("rest", "close", "delete", "record")) {
      var stuck = true
      fun step(name: String): Boolean = if (stuck && name == broken) error(name) else true
      val steps = mutableListOf<String>()
      val sql = WipeableSqlHost(
        unfinished = false,
        open = { Database(steps, "db").also { steps += "open" } },
        close = { step("close") },
        delete = { step("delete") },
        deleteRest = { step("rest") },
        record = { step("record") },
      )
      sql.ready()
      assertEquals(broken, broken == "close", sql.wipe()) // The files are deleted all the same.
      if (broken == "delete" || broken == "record") assertRefused(sql)
      stuck = false
      sql.execute("SELECT", emptyList())
      assertEquals(broken, listOf("open", "open", "db:SELECT"), steps)
      assertTrue(broken, sql.wipe())
    }
  }

  /** The record of a wipe on the disk, over process starts: [start] is a new process. */
  private class Install {
    val steps = mutableListOf<String>()
    var unfinished = false
    var databaseGone = false
    var restDeletes = true
    var writes = true

    fun start() = WipeableSqlHost(
      unfinished = unfinished,
      open = { Database(steps, "db").also { steps += "open" } },
      close = {},
      delete = { steps.add("database") },
      databaseGone = databaseGone,
      deleteRest = {
        steps += "rest"
        restDeletes
      },
      record = { restGone ->
        if (writes) {
          unfinished = !restGone
          databaseGone = !restGone
        }
        writes
      },
    )
  }

  @Test
  fun aStartFinishesAWipeBeforeItOpensTheDatabaseAndOnlyThenIsTheWipeOver() = runBlocking {
    val install = Install().apply { unfinished = true }
    install.start().ready()
    assertEquals(listOf("rest", "database", "open"), install.steps)
    assertFalse(install.unfinished)
    install.steps.clear()
    install.start().ready()
    assertEquals(listOf("open"), install.steps)
  }

  @Test
  fun whatIsLeftBesideTheDatabaseIsDeletedLaterAndTheNewGuestsDatabaseStays() = runBlocking {
    val install = Install().apply {
      unfinished = true // as the host marks it before it wipes
      restDeletes = false
    }
    val first = install.start()
    assertFalse("the images are still there", first.wipe())
    first.ready() // the new guest gets its database
    assertTrue(install.unfinished && install.databaseGone)
    install.steps.clear()
    install.restDeletes = true
    install.start().ready()
    assertEquals(listOf("rest", "open"), install.steps)
    assertFalse(install.unfinished || install.databaseGone)
  }

  /** A mark that stays on the disk would delete what the new guest writes, at the next start. */
  @Test
  fun aWipeWhoseEndCannotBeRecordedGivesNobodyADatabase() = runBlocking {
    val install = Install().apply {
      unfinished = true
      writes = false
    }
    val sql = install.start()
    assertFalse(sql.wipe())
    sql.ready()
    assertRefused(sql)
    install.writes = true
    sql.ready()
    assertFalse(install.unfinished)
  }

  @Test
  fun anAppThatBindsAsTheWipeBeginsIsOfTheNewEraOrIsSeenAsStale() {
    val old = GuestEra(begun = true)
    val new = GuestEra(begun = true)
    var current = old
    val seat = GuestSeat()
    assertFalse("nothing bound yet: nothing to end", seat.stale)
    assertSame(old, seat.take { current })
    current = new
    old.end()
    assertTrue(seat.stale)
    // The wipe begins between the two looks at the era.
    var looks = 0
    val racing = GuestSeat()
    assertSame(new, racing.take { if (looks++ == 0) old else new })
    assertFalse(racing.stale)
  }

  @Test
  fun aStoredReleaseTheServerNoLongerNamesDoesNotStartAfterTheWipe() {
    fun after(stored: Long?, named: Long?) = startAfterWipe(stored, floor = 5, named = named, ran = 5, kept = null)
    assertEquals("the one that ran", AfterWipe.STORED, after(stored = 5, named = 5))
    assertEquals("a complete one that waited, still named", AfterWipe.STORED, after(stored = 6, named = 6))
    assertEquals("older than the one named", AfterWipe.STORED, after(stored = 6, named = 7))
    assertEquals("withdrawn: a check names 5 again", AfterWipe.SERVER, after(stored = 6, named = 5))
    assertEquals("no check on this channel named anything", AfterWipe.SERVER, after(stored = 6, named = null))
    assertEquals("from before its sequence was recorded: it ran", AfterWipe.STORED, after(stored = null, named = null))
  }

  @Test
  fun theReleaseThatRanStartsFromItsKeptManifestAfterTheWipe() {
    fun after(stored: Long?, named: Long?, ran: Long?, kept: Long?, floor: Long = 5) = startAfterWipe(stored, floor, named, ran, kept)
    assertEquals("6 was withdrawn: no server is asked", AfterWipe.KEPT, after(stored = 6, named = 5, ran = 5, kept = 5))
    assertEquals("no check on this channel named anything", AfterWipe.KEPT, after(stored = 6, named = null, ran = 5, kept = 5))
    assertEquals("5 ran, and has not proved healthy: 4 is the kept one", AfterWipe.SERVER, after(stored = 6, named = 5, ran = 5, kept = 4))
    assertEquals("the one that ran has no sequence", AfterWipe.SERVER, after(stored = 6, named = 5, ran = null, kept = null))
    assertEquals("crash rollback went back to 4, below the floor", AfterWipe.KEPT, after(stored = 6, named = 5, ran = 4, kept = 4))
    assertEquals("the stored one may show: as before", AfterWipe.STORED, after(stored = 6, named = 6, ran = 5, kept = 5))
  }

  @Test
  fun theReportSaysWhyTheGuestLoadedAgain() {
    assertEquals("wiped", reportReason("loaded", GUEST_WIPED))
  }
}
