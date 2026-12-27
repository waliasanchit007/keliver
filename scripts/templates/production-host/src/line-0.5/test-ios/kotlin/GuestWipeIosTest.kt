@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import dev.keliver.portal.sql.SqlRow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

/** wipeGuestData() on a real database: closed, deleted with what SQLite keeps beside it, and made again empty (the rest: GuestWipeTest). */
class GuestWipeIosTest {
  private val files = NSFileManager.defaultManager
  private val support = NSTemporaryDirectory().trimEnd('/') + "/keliver-wipe-${NSUUID().UUIDString}"
  private val databases = listOf("$support/$NOT_BACKED_UP/portal-app.db", "$support/portal-app.db")

  @AfterTest fun cleanUp() {
    files.removeItemAtPath(support, error = null)
  }

  private fun host(unfinished: Boolean = false, delete: () -> Boolean = { deleteGuestDatabase(support) }) = WipeableSqlHost(
    unfinished = unfinished,
    open = { IosSqlHost(backUp = false, directory = support) },
    close = IosSqlHost::closeDatabase,
    delete = delete,
  )

  private suspend fun WipeableSqlHost<IosSqlHost>.fill() {
    execute("CREATE TABLE notes (text TEXT)", emptyList())
    execute("INSERT INTO notes VALUES (?)", listOf("of the first person"))
  }

  private suspend fun WipeableSqlHost<IosSqlHost>.tables(): List<SqlRow> =
    execute("SELECT name FROM sqlite_master WHERE type = 'table'", emptyList()).rows

  @Test fun nothingOfTheOldDatabaseIsLeftAndTheNextStatementHasANewOne() = runBlocking {
    val host = host()
    // A write-ahead log keeps commits in files of its own.
    host.execute("PRAGMA journal_mode = WAL", emptyList())
    host.fill()
    assertTrue(files.fileExistsAtPath(databases[0]))
    assertTrue(host.wipe())
    databases.forEach { database ->
      listOf("", "-journal", "-wal", "-shm").forEach { assertFalse(files.fileExistsAtPath(database + it), database + it) }
    }
    assertEquals(emptyList(), host.tables())
    host.fill() // the new one takes statements as the old one did
    assertTrue(host.wipe())
    assertTrue(host.wipe()) // twice in a row
  }

  @Test fun aQueryThatIsStillRunningDoesNotHoldTheWipe() = runBlocking {
    val host = host()
    host.fill()
    val era = GuestEra(begun = true)
    val long = "SELECT count(*) FROM (WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n LIMIT 300000000) SELECT i FROM n)"
    val call = CoroutineScope(Dispatchers.Default).launch { EraSqlDriver(host, era).execute(long, emptyList()) }
    delay(300)
    era.end()
    assertTrue(withTimeout(10_000) { host.wipe() })
    call.cancelAndJoin()
    assertEquals(emptyList(), host.tables())
  }

  @Test fun aDatabaseInTheOtherPlaceGoesToo() = runBlocking {
    val host = host()
    host.fill()
    databases.drop(1).flatMap { listOf(it, "$it-journal", "$it-wal") }.forEach { files.createFileAtPath(it, contents = null, attributes = null) }
    assertTrue(host.wipe())
    databases.forEach { assertFalse(files.fileExistsAtPath(it), it) }
  }

  @Test fun aWipeTheLastProcessDidNotFinishGoesOnBeforeTheDatabaseIsOpened() = runBlocking {
    host().fill()
    assertEquals(emptyList(), host(unfinished = true).tables())
  }

  @Test fun whatCouldNotBeDeletedIsNotOpened() = runBlocking {
    var deletes = false
    val host = host(delete = { deletes && deleteGuestDatabase(support) })
    host.fill()
    assertFalse(host.wipe())
    assertFailsWith<IllegalStateException> { host.tables() }
    deletes = true
    assertEquals(emptyList(), host.tables())
  }
}
