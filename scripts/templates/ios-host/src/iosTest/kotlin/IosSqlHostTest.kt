@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package @@PACKAGE@@

import cnames.structs.sqlite3
import cnames.structs.sqlite3_stmt
import dev.keliver.portal.sql.SqlRow
import dev.keliver.portal.sql.SqlStatement
import keliver.sqlite3.SQLITE_DONE
import keliver.sqlite3.SQLITE_OK
import keliver.sqlite3.SQLITE_ROW
import keliver.sqlite3.sqlite3_close
import keliver.sqlite3.sqlite3_column_text
import keliver.sqlite3.sqlite3_errmsg
import keliver.sqlite3.sqlite3_finalize
import keliver.sqlite3.sqlite3_open
import keliver.sqlite3.sqlite3_prepare_v2
import keliver.sqlite3.sqlite3_step
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSData
import platform.Foundation.NSFileProtectionComplete
import platform.Foundation.NSFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSFileManager
import platform.Foundation.NSISOLatin1StringEncoding
import platform.Foundation.NSMakeRange
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.subdataWithRange

/** The guest's database is out of the app's backups unless the app chose otherwise, and an earlier one moves there whole. */
class IosSqlHostTest {
  private val files = NSFileManager.defaultManager
  private val support = NSTemporaryDirectory().trimEnd('/') + "/keliver-sql-${NSUUID().UUIDString}"
  private val running = "$support-running"
  private val excluded = "$support/$NOT_BACKED_UP"
  private var made = 0

  @AfterTest fun cleanUp() {
    files.removeItemAtPath(support, error = null)
    files.removeItemAtPath(running, error = null)
  }

  private fun isExcludedFromBackup(path: String): Boolean = memScoped {
    val value = alloc<ObjCObjectVar<Any?>>()
    // A new NSURL each time: one keeps the values it has read.
    check(NSURL.fileURLWithPath(path).getResourceValue(value.ptr, forKey = NSURLIsExcludedFromBackupKey, error = null)) { "no $path" }
    (value.value as? NSNumber)?.boolValue == true
  }

  private fun names(directory: String): List<String> = files.contentsOfDirectoryAtPath(directory, error = null).orEmpty().map { "$it" }.sorted()

  private fun IosSqlHost.write(value: String) = runBlocking {
    execute("CREATE TABLE IF NOT EXISTS t(v TEXT)", emptyList())
    execute("INSERT INTO t VALUES (?)", listOf(value))
  }

  private fun IosSqlHost.read(): List<SqlRow> = runBlocking { execute("SELECT v FROM t", emptyList()).rows }

  private fun protection(path: String): String? = files.attributesOfItemAtPath(path, error = null)?.get(NSFileProtectionKey) as? String

  /** File protection as a phone keeps it: the simulator reports no class, so the tests below keep their own. */
  private class Classes {
    val of = mutableMapOf<String, String?>()
    fun read(path: String): Any? = of[path]
    fun write(path: String, protection: String?): Boolean {
      of[path] = protection
      return true
    }
  }

  @Test
  fun theGuestsDatabaseItsJournalsAndItsFolderAreProtected() {
    IosSqlHost(directory = support, backUp = false).write("session")
    val asked = mutableListOf<String>()
    protectGuestDatabase(support, "portal-app.db") { asked += it }
    assertEquals(listOf(excluded) + listOf("", "-journal", "-wal", "-shm").map { "$support/portal-app.db$it" }, asked)
    // The folder that is not backed up is the host's: all of it takes the class, the database in it too.
    val classes = Classes()
    protectGuestDatabase(support, "portal-app.db") { protectFiles(it, read = classes::read, write = classes::write) }
    assertEquals(NSFileProtectionCompleteUntilFirstUserAuthentication, classes.of[excluded])
    assertEquals(NSFileProtectionCompleteUntilFirstUserAuthentication, classes.of["$excluded/portal-app.db"])
  }

  @Test
  fun filesThatAreAlreadyThereGetTheClassAndAStrongerOneIsKept() {
    val cache = "$support/cache"
    files.createDirectoryAtPath("$cache/inner", withIntermediateDirectories = true, attributes = null, error = null)
    assertTrue(files.createFileAtPath("$cache/inner/bundle", contents = null, attributes = null))
    val classes = Classes()
    protectFiles(cache, read = classes::read, write = classes::write)
    assertEquals(setOf(cache, "$cache/inner", "$cache/inner/bundle"), classes.of.keys)
    assertTrue(classes.of.values.all { it == NSFileProtectionCompleteUntilFirstUserAuthentication }, "${classes.of}")
    // An app whose entitlement asks for more: not lowered.
    classes.of["$cache/inner/bundle"] = NSFileProtectionComplete
    protectFiles(cache, read = classes::read, write = classes::write)
    assertEquals(NSFileProtectionComplete, classes.of["$cache/inner/bundle"])
    // One that cannot be set is said, and the rest are set.
    val lines = mutableListOf<String>()
    protectFiles(cache, NSFileProtectionComplete, log = { lines += it }, read = classes::read, write = { p, c -> p.endsWith("inner") == false && classes.write(p, c) })
    assertEquals(listOf("the file protection of 1 file(s) under cache could not be set"), lines)
    assertEquals(NSFileProtectionComplete, classes.of[cache])
  }

  @Test
  fun onAPhoneTheClassIsOnTheFile() {
    val probe = "$support/probe"
    files.createDirectoryAtPath(support, withIntermediateDirectories = true, attributes = null, error = null)
    assertTrue(files.createFileAtPath(probe, contents = null, attributes = null))
    protectFiles(probe, NSFileProtectionComplete)
    // The simulator keeps no class (nothing to read back); a phone does.
    val got = protection(probe) ?: return println("onAPhoneTheClassIsOnTheFile: this platform reports no file protection, not checked")
    assertEquals(NSFileProtectionComplete, got)
  }

  @Test
  fun ziplinesCacheFolderIsNotMadeWhereAnEarlierOneWaitsToBeMoved() {
    files.createDirectoryAtPath("$running/name", withIntermediateDirectories = true, attributes = null, error = null)
    val asked = mutableListOf<String>()
    protectZiplineCache("name", support = support, caches = running, make = true) { asked += it }
    assertFalse(files.fileExistsAtPath("$support/name"))
    assertEquals(listOf("$support/name", "$running/name"), asked)
    protectZiplineCache("other", support = support, caches = running, make = true) {}
    assertTrue(files.fileExistsAtPath("$support/other"))
  }

  @Test
  fun theGuestsDatabaseIsNotBackedUp() {
    IosSqlHost(directory = support, backUp = false).write("session")
    assertTrue(isExcludedFromBackup(excluded))
    // Nothing of it, journals included, is anywhere a backup reads.
    assertEquals(listOf(NOT_BACKED_UP), names(support))
    assertTrue("portal-app.db" in names(excluded))
  }

  @Test
  fun theAppMayChooseBackups() {
    IosSqlHost(directory = support, backUp = true).write("session")
    assertEquals(listOf("portal-app.db"), names(support))
    assertFalse(isExcludedFromBackup("$support/portal-app.db"))
  }

  /**
   * An app updated from a host that kept it in Application Support itself, and that was killed with the
   * write still in its write-ahead log. The files are a copy: a connection that is still open in this
   * process would hold the ones that move, which no app update does.
   */
  @Test
  fun anEarlierDatabaseMovesWithWhatItHolds() {
    val earlier = IosSqlHost(directory = running, backUp = true)
    runBlocking { earlier.execute("PRAGMA journal_mode=WAL", emptyList()) }
    earlier.write("kept")
    assertTrue(files.copyItemAtPath(running, toPath = support, error = null))
    assertTrue("portal-app.db-wal" in names(support), names(support).toString())
    assertEquals(listOf(SqlRow(listOf("kept"))), IosSqlHost(directory = support, backUp = false).read())
    assertEquals(listOf(NOT_BACKED_UP), names(support))
  }

  /** A move that was interrupted after the journal, then an earlier version of the app ran and left a journal of its own beside the database. */
  @Test
  fun aJournalLeftByAnInterruptedMoveDoesNotStopTheNextOne() {
    @Suppress("CAST_NEVER_SUCCEEDS")
    fun file(path: String, text: String) =
      assertTrue(files.createFileAtPath(path, contents = (text as NSString).dataUsingEncoding(NSUTF8StringEncoding), attributes = null))
    fun text(path: String) = NSString.stringWithContentsOfFile(path, encoding = NSUTF8StringEncoding, error = null)
    files.createDirectoryAtPath(excluded, withIntermediateDirectories = true, attributes = null, error = null)
    file("$excluded/portal-app.db-journal", "stale")
    file("$support/portal-app.db", "db")
    file("$support/portal-app.db-journal", "newer")
    val said = mutableListOf<String>()
    assertEquals("$excluded/portal-app.db", guestDatabasePath(support, "portal-app.db", backUp = false) { said += it })
    assertEquals("db" to "newer", text("$excluded/portal-app.db") to text("$excluded/portal-app.db-journal"))
    assertEquals(listOf(NOT_BACKED_UP), names(support))
    assertEquals(emptyList<String>(), said)
  }

  @Test
  fun changingTheSettingMovesItBack() {
    IosSqlHost(directory = support, backUp = false).write("kept")
    assertEquals(listOf(SqlRow(listOf("kept"))), IosSqlHost(directory = support, backUp = true).read())
    assertFalse("portal-app.db" in names(excluded))
  }

  @Test
  fun aDatabaseThatIsThereIsNeverReplaced() {
    IosSqlHost(directory = support, backUp = false).write("in use")
    files.copyItemAtPath("$excluded/portal-app.db", toPath = "$support/portal-app.db", error = null)
    IosSqlHost(directory = support, backUp = false).write("and more")
    assertEquals(listOf("in use", "and more"), IosSqlHost(directory = support, backUp = false).read().map { it.values.single() })
    assertTrue(files.fileExistsAtPath("$support/portal-app.db"))
    // Said once, with both places: the older one may hold what someone misses.
    val said = mutableListOf<String>()
    assertEquals("$excluded/portal-app.db", guestDatabasePath(support, "portal-app.db", backUp = false) { said += it })
    val line = said.single()
    assertTrue("Application Support/$NOT_BACKED_UP is used" in line && "in Application Support, is kept" in line, line)
  }

  @Test
  fun oneDatabaseSaysNothing() {
    val said = mutableListOf<String>()
    guestDatabasePath(support, "portal-app.db", backUp = false) { said += it }
    IosSqlHost(directory = support, backUp = false).write("kept")
    guestDatabasePath(support, "portal-app.db", backUp = false) { said += it }
    assertEquals(emptyList<String>(), said)
  }

  @Test
  fun theDatabaseGrowsToItsLimitAndNoFurther() = runBlocking {
    val host = IosSqlHost(directory = support, backUp = false)
    host.execute("CREATE TABLE t(v BLOB)", emptyList())
    val fifth = "INSERT INTO t VALUES (zeroblob(${MAX_DATABASE_BYTES / 5}))" // With SQLite's own pages, four fit.
    repeat(4) { host.execute(fifth, emptyList()) }
    for (text in listOf("PRAGMA max_page_count = 4294967294", "PRAGMA page_size = 65536")) {
      assertFailsWith<IllegalArgumentException>(text) { host.execute(text, emptyList()) }
    }
    val full = assertFailsWith<IllegalStateException> { host.execute(fifth, emptyList()) }
    assertTrue("full" in full.message!!, full.message)
    assertEquals(listOf(SqlRow(listOf("4"))), host.execute("SELECT count(*) FROM t", emptyList()).rows)
  }

  /** Whatever is in the file's place, the host is made, and only the guest's statements fail. Keliver's AndroidSqlHostTest is the Android host's twin. */
  @Test
  fun aDatabaseThatCannotBeOpenedFailsItsStatementsOnly() = runBlocking {
    IosSqlHost(directory = running, backUp = true).write("x".repeat(100_000))
    val real = files.contentsAtPath("$running/portal-app.db")!!
    val random = Random(1)
    @Suppress("CAST_NEVER_SUCCEEDS")
    val noise = (CharArray(20_000) { random.nextInt(256).toChar() }.concatToString() as NSString).dataUsingEncoding(NSISOLatin1StringEncoding)!!
    val inItsPlace = mapOf(
      "random bytes" to noise,
      "a real one, cut in its first page" to real.subdataWithRange(NSMakeRange(0u, 1_000u)),
      "a real one, cut later" to real.subdataWithRange(NSMakeRange(0u, real.length / 2u)),
      "a directory" to null,
    )
    val file = "$excluded/portal-app.db"
    for ((what, bytes) in inItsPlace) {
      files.removeItemAtPath(support, error = null)
      files.createDirectoryAtPath(if (bytes == null) file else excluded, withIntermediateDirectories = true, attributes = null, error = null)
      if (bytes != null) assertTrue(files.createFileAtPath(file, contents = bytes, attributes = null))
      val host = IosSqlHost(directory = support, backUp = false)
      repeat(2) {
        assertFailsWith<Exception>(what) { host.execute("SELECT sum(length(v)) FROM t", emptyList()) }
        assertFailsWith<Exception>(what) { host.executeBatch(listOf(SqlStatement("UPDATE t SET v = 'x'", emptyList()))) }
      }
      if (bytes != null) continue
      // It can be opened now: the next statement does that, with the size limit.
      assertTrue(files.removeItemAtPath(file, error = null))
      host.execute("CREATE TABLE t(v BLOB)", emptyList())
      val fifth = "INSERT INTO t VALUES (zeroblob(${MAX_DATABASE_BYTES / 5}))"
      repeat(4) { host.execute(fifth, emptyList()) }
      val full = assertFailsWith<IllegalStateException> { host.execute(fifth, emptyList()) }
      assertTrue("full" in full.message!!, full.message)
    }
  }

  /** An empty file is an empty database to SQLite. */
  @Test
  fun anEmptyFileIsANewDatabase() {
    files.createDirectoryAtPath(excluded, withIntermediateDirectories = true, attributes = null, error = null)
    assertTrue(files.createFileAtPath("$excluded/portal-app.db", contents = null, attributes = null))
    val host = IosSqlHost(directory = support, backUp = false)
    host.write("new")
    assertEquals(listOf(SqlRow(listOf("new"))), host.read())
  }

  /** The guest's SQL opens no other database file of the app and writes none. Keliver's AndroidSqlHostTest is the Android host's twin. */
  @Test
  fun theAppsOtherDatabasesAreNotOpened() {
    val other = newFolder() + "/other.db"
    sql(other, "CREATE TABLE theirs(v TEXT)")
    val copy = "$other-copy"
    val host = IosSqlHost(directory = support, backUp = false)
    host.write("kept")
    for (text in listOf("ATTACH DATABASE '$other' AS other", " ;/* */ attach '$other' as other", "/**/ \u000BATTACH '$other' AS other", "PRAGMA \u000Bsoft_heap_limit=0", "PRAGMA writable_schema=ON", "VACUUM INTO '$copy'", "DETACH DATABASE other")) {
      val refused = assertFailsWith<IllegalArgumentException>(text) { runBlocking { host.execute(text, emptyList()) } }
      assertTrue(refused.message!!.startsWith("HostSqlDriver refused: "), refused.message)
    }
    assertFailsWith<IllegalArgumentException> {
      runBlocking { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')"), SqlStatement("ATTACH '$other' AS other"))) }
    }
    assertEquals(listOf(SqlRow(listOf("kept"))), host.read())
    assertEquals(listOf("main"), runBlocking { host.execute("SELECT name FROM pragma_database_list", emptyList()) }.rows.map { it.values.single() })
    assertFalse(files.fileExistsAtPath(copy))
  }

  /**
   * SQLite undoes the whole transaction itself for ON CONFLICT ROLLBACK and a trigger's RAISE(ROLLBACK), and keeps it open when its commit
   * fails. The guest gets the error of its own statement, nothing of the batch stays, and the next statement and batch are kept: another
   * connection reads them. Keliver's AndroidSqlHostTest has the Android host's twin of this and the next.
   */
  @Test
  fun aBatchThatSqliteEndsItselfEndsRight() = runBlocking {
    val host = IosSqlHost(directory = support, backUp = false)
    host.execute("PRAGMA foreign_keys=ON", emptyList())
    host.execute("CREATE TABLE t(id INTEGER PRIMARY KEY ON CONFLICT ROLLBACK, v TEXT, other INTEGER REFERENCES t(id) DEFERRABLE INITIALLY DEFERRED)", emptyList())
    host.execute("CREATE TRIGGER guard BEFORE INSERT ON t WHEN new.v = 'bad' BEGIN SELECT RAISE(ROLLBACK, 'the guard says no'); END", emptyList())
    host.execute("INSERT INTO t VALUES (1, 'kept', NULL)", emptyList())
    var id = 1
    val kept = mutableListOf("kept")
    for ((last, reason) in listOf(
      "INSERT INTO t VALUES (9, 'bad', NULL)" to "the guard says no",
      "INSERT INTO t VALUES (1, 'again', NULL)" to "UNIQUE constraint failed",
      "INSERT OR ROLLBACK INTO t VALUES (1, 'again', NULL)" to "UNIQUE constraint failed",
      "INSERT INTO t VALUES (9, 'points nowhere', 10)" to "FOREIGN KEY constraint failed",
    )) {
      val failed = assertFailsWith<IllegalStateException>(last) {
        host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (8, 'undone', NULL)"), SqlStatement(last), SqlStatement("SELECT 1")))
      }
      assertTrue(reason in failed.message!!, "${failed.message} for: $last")
      host.execute("INSERT INTO t VALUES (?, 'alone', NULL)", listOf("${++id}"))
      host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (?, 'in a batch', NULL)", listOf("${++id}"))))
      kept += listOf("alone", "in a batch")
      assertEquals(kept, sql("$excluded/portal-app.db", "SELECT v FROM t ORDER BY id"), last)
    }
  }

  /** Every later write would be in one that the guest left open, and be lost when the app ends. */
  @Test
  fun aTransactionOfTheGuestsOwnIsRefused() = runBlocking {
    val host = IosSqlHost(directory = support, backUp = false)
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    for (text in listOf("BEGIN", " ;/* */ begin immediate", "COMMIT", "END", "ROLLBACK", "SAVEPOINT s", "RELEASE s")) {
      for (call in listOf<suspend () -> Unit>(
        { host.execute(text, emptyList()) },
        { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')"), SqlStatement(text))) },
      )) {
        val refused = assertFailsWith<IllegalArgumentException>(text) { call() }
        assertTrue(refused.message!!.startsWith("HostSqlDriver refused: ") && "executeBatch" in refused.message!!, refused.message)
      }
    }
    assertEquals(listOf("0"), sql("$excluded/portal-app.db", "SELECT count(*) FROM t"))
    host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('next')")))
    assertEquals(listOf("1"), sql("$excluded/portal-app.db", "SELECT count(*) FROM t"))
  }

  private fun counting(most: Long) = "(WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n LIMIT $most) SELECT i FROM n)"

  /** Keliver's AndroidSqlHostTest has the Android host's twin of this and the next. */
  @Test
  fun aResultOverTheLimitEndsWithAnErrorThatSaysToReadInPages() {
    val host = IosSqlHost(directory = support, backUp = false)
    host.write("kept")
    val rows = "SELECT i FROM ${counting(2_000_000)}"
    // One value is over it by itself, whatever its letters are: refused by its size, before it is copied.
    val value = "SELECT hex(zeroblob(${13 * 1024 * 1024}))"
    for (text in listOf(rows, value)) {
      for (call in listOf<suspend () -> Unit>(
        { host.execute(text, emptyList()) },
        { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')"), SqlStatement(text))) },
      )) {
        val refused = assertFailsWith<IllegalArgumentException> { runBlocking { call() } }
        assertTrue("LIMIT and OFFSET" in refused.message!!, refused.message)
      }
    }
    // The batch was undone, and the database goes on.
    assertEquals(listOf(SqlRow(listOf("kept"))), host.read())
    assertEquals(20_000, runBlocking { host.execute("SELECT i FROM ${counting(20_000)}", emptyList()) }.rows.size)
  }

  /** The same numbers as AndroidSqlHostTest: UTF-16 units, and 16 more a value and a row. SQLite hands over three bytes for each letter here. */
  @Test
  fun lettersThatAreNotLatinCountAsOneCharacterEach() {
    val host = IosSqlHost(directory = support, backUp = false)
    fun first(text: String) = runBlocking { host.execute(text, emptyList()) }.rows.map { it.values.first() }
    val letters = "replace(hex(zeroblob(200000)), '0', '\u0905')"
    val rows = "SELECT substr($letters, 1, 20000) FROM ${counting(400)}"
    assertEquals(List(400) { 20_000 }, first(rows).map { it!!.length })
    // What is left for one more row, of which the last letter takes two units: 8 Mi - 400 * (20,000 + 32) - 32.
    fun andOneMore(units: Int) = "$rows UNION ALL SELECT substr($letters, 1, ${units - 2}) || '\uD83D\uDE00'"
    assertEquals(375_776, first(andOneMore(375_776)).last()!!.length)
    val refused = assertFailsWith<IllegalArgumentException> { first(andOneMore(375_777)) }
    assertTrue("LIMIT and OFFSET" in refused.message!!, refused.message)
  }

  /** What closing the app's session does to a call under way (Zipline cancels it), and a wipe on the 0.5 line. */
  @Test
  fun aStatementUnderWayEndsWhenItsCallIsCancelled() {
    val host = IosSqlHost(directory = support, backUp = false)
    host.write("kept")
    // Not endless, so that a host that does not end them fails here and lets the computer go.
    val long = "(SELECT count(*) FROM ${counting(300_000_000)})"
    for (text in listOf("SELECT $long", "UPDATE t SET v = $long")) {
      runBlocking {
        val call = CoroutineScope(Dispatchers.Default).launch { host.execute(text, emptyList()) }
        delay(300)
        assertTrue(call.isActive, text)
        call.cancel()
        assertTrue(withTimeoutOrNull(10_000) { call.join() } != null, "it still runs: $text")
      }
      assertEquals(listOf(SqlRow(listOf("kept"))), host.read())
    }
  }

  /** Keliver's AndroidSqlHostTest has the Android host's twin. */
  @Test
  fun aBatchUnderWayIsUndoneWhenItsCallIsCancelled() {
    val host = IosSqlHost(directory = support, backUp = false)
    host.write("kept")
    val long = "UPDATE t SET v = (SELECT count(*) FROM ${counting(300_000_000)})"
    runBlocking {
      val call = CoroutineScope(Dispatchers.Default).launch { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')"), SqlStatement(long))) }
      delay(300)
      assertTrue(call.isActive)
      call.cancel()
      assertTrue(withTimeoutOrNull(10_000) { call.join() } != null, "it still runs")
    }
    assertEquals(listOf(SqlRow(listOf("kept"))), host.read())
    // The next batch begins a transaction of its own.
    assertEquals(1, runBlocking { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('next')"))) }.rowsAffected)
    assertEquals(listOf("kept", "next"), host.read().map { it.values.single() })
  }

  /** SQLite refuses an argument over its limit; the statement would run with NULL in its place. */
  @Test
  fun anArgumentThatIsTooLongFailsTheCall() {
    val host = IosSqlHost(directory = support, backUp = false)
    host.write("kept")
    val refused = assertFailsWith<IllegalStateException> { host.write("x".repeat(64 * 1024 * 1024 + 1)) }
    assertTrue("argument 1 of 1" in refused.message!!, refused.message)
    assertEquals(listOf(SqlRow(listOf("kept"))), host.read())
  }

  /**
   * Whatever SQLite itself runs as one of the refused statements, the check refuses: each statement with every
   * control character, comment and mark, one or two of them, in place of `~`, run on a SQLite without the check.
   * Keliver's AndroidSqlHostTest has the twin of this table.
   */
  @Test
  fun whateverSqliteRunsAsARefusedStatementIsRefused() = memScoped {
    val single = (1..32).map { it.toChar().toString() } + listOf("\u007F", "\uFEFF", "/**/", "-- x\n", ";")
    val gaps = single + single.flatMap { a -> single.map { b -> a + b } }
    val attach = "ATTACH ':memory:' AS other"
    val detach = "DETACH other"
    // The statement, what must run before it, and what undoes it.
    val table = listOf(
      Triple("~$attach", null, detach),
      Triple("ATTACH~':memory:'~AS other", null, detach),
      Triple("~$detach", attach, null),
      Triple("DETACH~other", attach, null),
      Triple("~VACUUM", null, null),
      Triple("VACUUM~main", null, null),
      Triple("~PRAGMA soft_heap_limit=0", null, null),
      Triple("PRAGMA~soft_heap_limit=0", null, null),
      Triple("PRAGMA~main~.~soft_heap_limit=0", null, null),
      Triple("PRAGMA~\"soft_heap_limit\"~(0)", null, null),
      Triple("~EXPLAIN $attach", null, null),
      Triple("EXPLAIN~$attach", null, null),
      Triple("EXPLAIN~QUERY~PLAN~VACUUM", null, null),
      Triple("~BEGIN", null, "ROLLBACK"),
      Triple("BEGIN~IMMEDIATE", null, "ROLLBACK"),
      Triple("~SAVEPOINT s", null, "ROLLBACK"),
      Triple("~COMMIT", "BEGIN", null),
      Triple("END~TRANSACTION", "BEGIN", null),
      Triple("~ROLLBACK", "BEGIN", null),
      Triple("RELEASE~s", "SAVEPOINT s", null),
    )
    val opened = alloc<CPointerVar<sqlite3>>()
    check(sqlite3_open(":memory:", opened.ptr) == SQLITE_OK) { "could not open a database in memory" }
    val database = opened.value
    val prepared = alloc<CPointerVar<sqlite3_stmt>>()
    fun runs(text: String): Boolean {
      if (sqlite3_prepare_v2(database, text, -1, prepared.ptr, null) != SQLITE_OK) return false
      var step = sqlite3_step(prepared.value)
      while (step == SQLITE_ROW) step = sqlite3_step(prepared.value)
      sqlite3_finalize(prepared.value)
      return step == SQLITE_DONE
    }
    try {
      val allowed = mutableListOf<String>()
      for ((statement, before, after) in table) {
        var ran = 0
        // Inside a statement `;` ends it, and what is left is another one.
        for (gap in if (statement.startsWith("~")) gaps else gaps.filter { ';' !in it }) {
          val text = statement.replace("~", gap)
          if (before != null) check(runs(before))
          if (runs(text)) {
            ran++
            if (guestSqlRefusal(text) == null) allowed += text
            if (after != null) check(runs(after))
          } else if (before != null) {
            check(runs(if (before == attach) detach else "ROLLBACK"))
          }
        }
        // At least each pair that begins with one of the five spaces and goes on with one of the seven.
        assertTrue(ran >= 35, "SQLite ran only $ran forms of $statement")
      }
      assertEquals(emptyList(), allowed.map { text -> text.map { if (it in ' '..'~') "$it" else "<${it.code}>" }.joinToString("") })
    } finally {
      sqlite3_close(database)
    }
  }

  // The move, stopped after every step, on real files that a killed app left. Keliver's GuestDatabaseMoveTest is the Android host's twin.

  /** Runs [statements] on a connection of their own, then [whileOpen], and closes it: the first column of the last one's rows. */
  private fun sql(path: String, vararg statements: String, whileOpen: () -> Unit = {}): List<String> = memScoped {
    val opened = alloc<CPointerVar<sqlite3>>()
    check(sqlite3_open(path, opened.ptr) == SQLITE_OK) { "could not open $path" }
    val database = opened.value!!
    try {
      var rows = emptyList<String>()
      for (text in statements) {
        val prepared = alloc<CPointerVar<sqlite3_stmt>>()
        check(sqlite3_prepare_v2(database, text, -1, prepared.ptr, null) == SQLITE_OK) { "${sqlite3_errmsg(database)?.toKString()} in: $text" }
        try {
          val read = mutableListOf<String>()
          while (true) {
            val step = sqlite3_step(prepared.value)
            if (step == SQLITE_DONE) break
            check(step == SQLITE_ROW) { "${sqlite3_errmsg(database)?.toKString()} in: $text" }
            read += sqlite3_column_text(prepared.value, 0)?.reinterpret<ByteVar>()?.toKString() ?: "NULL"
          }
          rows = read
        } finally {
          sqlite3_finalize(prepared.value)
        }
      }
      whileOpen()
      rows
    } finally {
      sqlite3_close(database)
    }
  }

  /** What the database at [path] holds: each word of its rows with their number, and whether SQLite finds the file whole. */
  private fun holds(path: String): List<String> = sql(path, "SELECT v || ' ' || count(*) FROM t GROUP BY v") + sql(path, "PRAGMA integrity_check")

  private fun lastCommit(word: String) = listOf("$word $ROWS", "ok")

  private fun newFolder(): String = "$running/${made++}".also {
    files.createDirectoryAtPath(it, withIntermediateDirectories = true, attributes = null, error = null)
  }

  /** The files, by suffix, of an app that committed [word] in every row and was killed in its next transaction, a part of it written. */
  private fun killed(journalMode: String, word: String): Map<String, NSData> {
    val path = newFolder() + "/portal-app.db"
    val left = mutableMapOf<String, NSData>()
    sql(
      path,
      "PRAGMA journal_mode=$journalMode",
      "PRAGMA wal_autocheckpoint=0",
      "CREATE TABLE t(id INTEGER PRIMARY KEY, v TEXT, pad TEXT)",
      "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $ROWS) INSERT INTO t SELECT i, 'before', hex(zeroblob(400)) FROM n",
      "PRAGMA wal_checkpoint(TRUNCATE)",
      "UPDATE t SET v = '$word'",
      // Too small a cache for the transaction: SQLite writes a part of it out before the commit, which never comes.
      "PRAGMA cache_size=5",
      // Apple's SQLite writes nothing out below 2500 pages, whatever the cache's size, unless it is told to.
      "PRAGMA cache_spill=5",
      "BEGIN",
      "UPDATE t SET v = '$UNCOMMITTED'",
    ) {
      for (suffix in SUFFIXES) files.contentsAtPath(path + suffix)?.let { left[suffix] = it }
    }
    // Otherwise the app was killed before it wrote anything, and the tests of the move prove nothing.
    val written = if (journalMode == "WAL") "-wal" else ""
    check(left.getValue(written).has(UNCOMMITTED)) { "nothing of the open transaction is in the $journalMode app's portal-app.db$written" }
    return left
  }

  private fun NSData.has(text: String): Boolean = text in NSString.create(data = this, encoding = NSISOLatin1StringEncoding).toString()

  private fun Map<String, NSData>.writeTo(path: String) {
    files.createDirectoryAtPath(path.substringBeforeLast('/'), withIntermediateDirectories = true, attributes = null, error = null)
    for ((suffix, bytes) in this) assertTrue(files.createFileAtPath(path + suffix, contents = bytes, attributes = null))
  }

  private val killedApps by lazy { mapOf("a hot journal" to killed("DELETE", COMMITTED), "an unfinished WAL" to killed("WAL", COMMITTED)) }

  /** Of an earlier move that was stopped, when the data was another: each would change the database it is put beside. */
  private val leftovers by lazy { (killed("WAL", "stale") + killed("DELETE", "stale")) - "" }

  private class Killed : Error("the app was killed here")

  private fun copyHalf(from: String, to: String) {
    val whole = files.contentsAtPath(from)!!
    assertTrue(files.createFileAtPath(to, contents = whole.subdataWithRange(NSMakeRange(0u, whole.length / 2u)), attributes = null))
  }

  /** The app is killed once [steps] are done; with [inCopy], half-way through the copy that comes next. */
  private inner class KillingDisk(private val steps: Int, private val inCopy: Boolean = false) : MoveDisk() {
    val done = mutableListOf<String>()

    private fun <T> step(name: String, act: () -> T): T {
      if (done.size == steps) throw Killed()
      return act().also { done += name }
    }

    private fun name(path: String) =
      (if ("/$NOT_BACKED_UP/" in path) "excluded" else "support") + path.substringAfterLast('/').removePrefix("portal-app.db")

    override fun delete(path: String) = step("delete ${name(path)}") { super.delete(path) }
    override fun copy(from: String, to: String): Boolean {
      if (inCopy && done.size == steps) copyHalf(from, to)
      return step("copy ${name(from)}") { super.copy(from, to) }
    }
    override fun rename(from: String, to: String) = step("rename ${name(from)}") { super.rename(from, to) }
    override fun syncFolder(path: String) = step("sync") { super.syncFolder(path) }
  }

  /** The two places, with a killed app's database in one and leftovers in the other. [backUp] is the setting the move is for. */
  private inner class Install(left: Map<String, NSData>, val backUp: Boolean) {
    private val folder = newFolder()
    val notBackedUp = "$folder/$NOT_BACKED_UP/portal-app.db"
    val backedUp = "$folder/portal-app.db"
    val from = if (backUp) notBackedUp else backedUp
    val to = if (backUp) backedUp else notBackedUp
    val said = mutableListOf<String>()

    init {
      left.writeTo(from)
      leftovers.writeTo(to)
    }

    fun start(backUp: Boolean = this.backUp, disk: MoveDisk = MoveDisk()) = guestDatabasePath(folder, "portal-app.db", backUp, disk) { said += it }

    fun sidecars(path: String) = SUFFIXES.filter { it != "" && files.fileExistsAtPath(path + it) }
  }

  /** Every step of the move, by name. */
  private fun steps(left: Map<String, NSData>, backUp: Boolean): List<String> =
    KillingDisk(Int.MAX_VALUE).also { Install(left, backUp).start(disk = it) }.done

  /** Each kind in [killedApps], moved each way and stopped at each place: [check] starts what comes next. The number of stops. */
  private fun stoppedEverywhere(check: Install.(where: String) -> Unit): Int {
    var stops = 0
    for ((kind, left) in killedApps) {
      for (backUp in listOf(false, true)) {
        val steps = steps(left, backUp)
        val places = (0..steps.size).map { it to false } + steps.indices.filter { steps[it].startsWith("copy") }.map { it to true }
        for ((step, inCopy) in places) {
          val install = Install(left, backUp)
          val disk = KillingDisk(step, inCopy)
          val thrown = runCatching { install.start(disk = disk) }.exceptionOrNull()
          assertEquals(step < steps.size, thrown is Killed, "$thrown")
          install.check("$kind, backUp=$backUp, killed after ${disk.done}${if (inCopy) " and in the next copy" else ""}")
          stops++
        }
      }
    }
    return stops
  }

  /** What the tests below rest on: without the file beside it a database is not the last commit's, nor with a leftover there instead. */
  @Test
  fun aKilledAppsDatabaseNeedsTheFileBesideIt() {
    fun held(left: Map<String, NSData>): List<String> {
      val path = newFolder() + "/portal-app.db"
      left.writeTo(path)
      return runCatching { holds(path) }.getOrDefault(emptyList())
    }
    for ((kind, left) in killedApps) {
      assertEquals(lastCommit(COMMITTED), held(left), kind)
      assertNotEquals(lastCommit(COMMITTED), held(left.filterKeys { it == "" }), "$kind, without the file beside it")
      assertNotEquals(lastCommit(COMMITTED), held(left.filterKeys { it == "" } + leftovers), "$kind, with a leftover instead")
    }
  }

  @Test
  fun theOldPlaceIsWholeUntilTheDatabaseHasMoved() {
    val clear = listOf("delete excluded-journal", "delete excluded-wal", "delete excluded-shm")
    fun moved(vararg sidecars: String) = listOf("sync", "rename support", "sync", "sync") + sidecars.map { "delete support$it" }
    assertEquals(clear + "copy support-journal" + moved("-journal"), steps(killedApps.getValue("a hot journal"), backUp = false))
    assertEquals(clear + "copy support-wal" + moved("-wal", "-shm"), steps(killedApps.getValue("an unfinished WAL"), backUp = false))
  }

  /** The start after one that was killed between the rename and its sync: the rename may still not be on the disk. */
  @Test
  fun theNextStartSyncsTheFoldersBeforeItDeletesOldJournals() {
    for ((kind, left) in killedApps) {
      val install = Install(left, backUp = false)
      val untilRename = steps(left, backUp = false).indexOf("rename support") + 1
      assertTrue(runCatching { install.start(disk = KillingDisk(untilRename)) }.exceptionOrNull() is Killed, kind)
      val next = KillingDisk(Int.MAX_VALUE).also { install.start(disk = it) }.done
      assertEquals(listOf("sync", "sync"), next.take(2), kind)
      assertTrue(next.size > 2 && next.drop(2).all { it.startsWith("delete support") }, "$kind: $next")
      // Nothing is left to delete: nothing to sync.
      assertEquals(emptyList<String>(), KillingDisk(Int.MAX_VALUE).also { install.start(disk = it) }.done, kind)
    }
  }

  /** The same version of the app, or one with the other setting: both find the last commit, and what they commit is found after them. */
  @Test
  fun theNextStartFindsTheLastCommit() {
    for (flipped in listOf(false, true)) {
      val stops = stoppedEverywhere { where ->
        val setting = backUp != flipped
        val used = start(setting)
        assertEquals(if (setting) backedUp else notBackedUp, used, where)
        assertEquals(lastCommit(COMMITTED), holds(used), "$where, then flipped=$flipped")
        sql(used, "UPDATE t SET v = 'later'")
        assertEquals(lastCommit("later"), holds(start(setting)), where)
        assertEquals(lastCommit("later"), holds(start(!setting)), where)
        assertEquals(emptyList<String>(), sidecars(used), "$where: left where no database is")
        assertEquals(emptyList<String>(), said, where)
      }
      // Each way: a journal's move has 9 steps (0 to 9 done, and killed in the copy), a WAL's 10 (its -shm goes too).
      assertEquals(2 * (11 + 12), stops)
    }
  }

  /**
   * An older version of the app, with a 0.4 host, which knows only Application Support itself. Until the database has moved it finds it
   * whole, and what it commits is carried over by the next version, even when it is killed in its turn. Once the database has moved it
   * starts with an empty one, as after a move that was not stopped, and the newer version still has the data.
   */
  @Test
  fun anOlderVersionOfTheApp() {
    var before = 0
    stoppedEverywhere { where ->
      if (backUp) return@stoppedEverywhere
      if (files.fileExistsAtPath(backedUp)) {
        before++
        assertEquals(lastCommit(COMMITTED), holds(backedUp), where)
        for (suffix in SUFFIXES) files.removeItemAtPath(backedUp + suffix, error = null)
        killed(if ("WAL" in where) "WAL" else "DELETE", "older").writeTo(backedUp)
        assertEquals(lastCommit("older"), holds(start()), where)
        assertEquals(emptyList<String>(), said, where)
      } else {
        assertEquals(listOf("0"), sql(backedUp, "SELECT count(*) FROM sqlite_master"), where)
        sql(backedUp, "CREATE TABLE t(v TEXT)", "INSERT INTO t VALUES ('of the older one')")
        assertEquals(listOf("of the older one 1", "ok"), holds(backedUp), where)
        assertEquals(lastCommit(COMMITTED), holds(start()), where)
        assertEquals(1, said.size, "two databases are said: $said")
      }
    }
    // Three deletes, the copy and the folder's sync come before the rename: 0 to 5 of them done, or killed in the copy, for each kind.
    assertEquals(2 * 7, before)
  }

  /** A full disk, or a system that refuses a step: the database is used where it is, what was copied is gone, and it is said once. */
  @Test
  fun aMoveThatFailsLeavesTheDatabaseWhereItWas() {
    val refusals = mapOf(
      "full" to object : MoveDisk() {
        override fun copy(from: String, to: String): Boolean {
          copyHalf(from, to)
          return false
        }
      },
      "no rename" to object : MoveDisk() {
        override fun rename(from: String, to: String) = false
      },
      // SQLite would read it as the database's own.
      A_LEFTOVER_STAYS to object : MoveDisk() {
        override fun delete(path: String) = !path.endsWith("-wal") && super.delete(path)
      },
    )
    for ((kind, left) in killedApps) {
      for (backUp in listOf(false, true)) {
        for ((why, disk) in refusals) {
          val where = "$kind, backUp=$backUp, $why"
          val install = Install(left, backUp)
          assertEquals(install.from, install.start(disk = disk), where)
          if (why != A_LEFTOVER_STAYS) assertEquals(emptyList<String>(), install.sidecars(install.to), where)
          assertTrue("could not be moved" in install.said.single(), "$where: ${install.said}")
          assertEquals(lastCommit(COMMITTED), holds(install.from), where)
          // And when there is room again, it moves.
          assertEquals(install.to, install.start(), where)
          assertEquals(lastCommit(COMMITTED), holds(install.to), where)
          assertEquals(1, install.said.size, where)
        }
      }
    }
  }

  private companion object {
    const val ROWS = 200
    const val COMMITTED = "committed"
    const val UNCOMMITTED = "never committed"
    const val A_LEFTOVER_STAYS = "a leftover stays"
    val SUFFIXES = listOf("", "-journal", "-wal", "-shm")
  }
}
