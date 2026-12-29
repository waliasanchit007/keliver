/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package hosttemplate

import android.content.Context
import dev.keliver.portal.sql.SqlStatement
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Android host's executor of the guest's SQL (AndroidSqlHost.kt) over a real SQLite, beside a second
 * database file of the app. Its twin for iOS is in the host's IosSqlHostTest.kt.
 */
class AndroidSqlHostTest {
  private val root = Files.createTempDirectory("android-sql-host").toFile()
  private val other = File(root, "other.db").also { file ->
    DriverManager.getConnection("jdbc:sqlite:$file").use { database ->
      database.createStatement().use { it.execute("CREATE TABLE theirs(v TEXT)") }
    }
  }
  private val host = AndroidSqlHost(Context(root))

  @AfterTest fun cleanUp() {
    root.deleteRecursively()
  }

  private suspend fun first(sql: String) = host.execute(sql, emptyList()).rows.map { it.values.first() }

  private fun counting(most: Long) = "(WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n LIMIT $most) SELECT i FROM n)"

  @Test fun aResultOverTheLimitEndsWithAnErrorThatSaysToReadInPages(): Unit = runBlocking {
    val all = "SELECT i FROM ${counting(2_000_000)}"
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    for (call in listOf<suspend () -> Unit>(
      { host.execute(all, emptyList()) },
      { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')", emptyList()), SqlStatement(all, emptyList()))) },
    )) {
      val refused = assertFailsWith<IllegalArgumentException> { call() }
      assertTrue("LIMIT and OFFSET" in refused.message!!, refused.message)
    }
    // The batch was undone, and the database goes on.
    assertEquals(listOf<String?>("0"), first("SELECT count(*) FROM t"))
    assertEquals(20_000, first("SELECT i FROM ${counting(20_000)}").size)
  }

  /** What closing the app's session does to a call under way (Zipline cancels it), and a wipe on the 0.5 line. */
  @Test fun aStatementUnderWayEndsWhenItsCallIsCancelled(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    host.execute("INSERT INTO t VALUES (?)", listOf("kept"))
    // Not endless, so that a host that does not end them fails here and lets the computer go.
    val long = "(SELECT count(*) FROM ${counting(300_000_000)})"
    for (sql in listOf("SELECT $long", "UPDATE t SET v = $long")) {
      val call = CoroutineScope(Dispatchers.Default).launch { host.execute(sql, emptyList()) }
      delay(300)
      assertTrue(call.isActive, sql)
      call.cancel()
      assertTrue(withTimeoutOrNull(60_000) { call.join() } != null, "it still runs: $sql")
      assertEquals(listOf<String?>("kept"), first("SELECT v FROM t"))
    }
  }

  /**
   * A batch gets the same few seconds as a write, then it is undone whole. The few seconds are counted in short waits, which take far longer
   * on a build machine that is short of processors: hence the long limit here.
   */
  @Test fun aBatchUnderWayIsUndoneWhenItsCallIsCancelled(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    host.execute("INSERT INTO t VALUES (?)", listOf("kept"))
    val long = "UPDATE t SET v = (SELECT count(*) FROM ${counting(300_000_000)})"
    val call = CoroutineScope(Dispatchers.Default).launch {
      host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (?)", listOf("undone")), SqlStatement(long, emptyList())))
    }
    delay(300)
    assertTrue(call.isActive)
    call.cancel()
    assertTrue(withTimeoutOrNull(60_000) { call.join() } != null, "it still runs")
    assertEquals(listOf<String?>("kept"), first("SELECT v FROM t"))
    host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (?)", listOf("next"))))
    assertEquals(listOf<String?>("kept", "next"), first("SELECT v FROM t"))
  }

  /** Android keeps a prepared statement by its text, with the columns it had then: the guest's migrations change them. */
  @Test fun aQueryHasTheColumnsItsTableHasNow(): Unit = runBlocking {
    val all = "SELECT * FROM notes WHERE id = 1 -- every column"
    suspend fun run(sql: String) = host.execute(sql, emptyList())
    suspend fun row() = run(all).rows.single().values
    fun batch(vararg sql: String) = sql.map { SqlStatement(it, emptyList()) }
    run("CREATE TABLE notes(id INTEGER, v TEXT)")
    run("INSERT INTO notes VALUES (1, 'a')")
    assertEquals(listOf<String?>("1", "a"), row())
    run("/* 2 */ ALTER TABLE notes ADD COLUMN stars INTEGER DEFAULT 3")
    assertEquals(listOf<String?>("1", "a", "3"), row())
    // In a batch.
    host.executeBatch(batch("ALTER TABLE notes ADD COLUMN four INTEGER DEFAULT 4", all))
    assertEquals(listOf<String?>("1", "a", "3", "4"), row())
    // In a batch that is undone after it read the new columns itself.
    assertFailsWith<Exception> { host.executeBatch(batch("ALTER TABLE notes ADD COLUMN five INTEGER DEFAULT 5", all, "INSERT INTO nowhere VALUES (1)")) }
    assertEquals(listOf<String?>("1", "a", "3", "4"), row())
    // In a batch that SQLite undoes itself, because a write in it fails, and in one whose commit fails.
    run("PRAGMA foreign_keys=ON")
    run("CREATE TABLE one(id INTEGER PRIMARY KEY, other INTEGER REFERENCES one(id) DEFERRABLE INITIALLY DEFERRED)")
    run("INSERT INTO one VALUES (1, NULL)")
    for (last in listOf("INSERT OR ROLLBACK INTO one VALUES (1, NULL)", "INSERT INTO one VALUES (2, 3)")) {
      assertFailsWith<Exception> { host.executeBatch(batch("ALTER TABLE notes ADD COLUMN five INTEGER DEFAULT 5", all, last)) }
      assertEquals(listOf<String?>("1", "a", "3", "4"), row())
    }
    run("DROP TABLE notes")
    run("CREATE TABLE notes(id INTEGER)")
    run("INSERT INTO notes VALUES (1)")
    assertEquals(listOf<String?>("1"), row())
    // SQLite keeps the text of a CREATE: it stays the guest's own.
    run("CREATE VIEW ids AS SELECT id FROM notes")
    assertEquals(listOf<String?>("CREATE VIEW ids AS SELECT id FROM notes"), first("SELECT sql FROM sqlite_master WHERE name = 'ids'"))
  }

  /**
   * SQLite undoes the whole transaction itself for ON CONFLICT ROLLBACK and a trigger's RAISE(ROLLBACK), and keeps it open when its commit
   * fails. The guest gets the error of its own statement, nothing of the batch stays, and the next statement and batch are kept: another
   * connection reads them. The twin is in IosSqlHostTest.kt.
   */
  @Test fun aBatchThatSqliteEndsItselfEndsRight(): Unit = runBlocking {
    host.execute("PRAGMA foreign_keys=ON", emptyList())
    host.execute("CREATE TABLE t(id INTEGER PRIMARY KEY ON CONFLICT ROLLBACK, v TEXT, other INTEGER REFERENCES t(id) DEFERRABLE INITIALLY DEFERRED)", emptyList())
    host.execute("CREATE TRIGGER guard BEFORE INSERT ON t WHEN new.v = 'bad' BEGIN SELECT RAISE(ROLLBACK, 'the guard says no'); END", emptyList())
    host.execute("INSERT INTO t VALUES (1, 'kept', NULL)", emptyList())
    var id = 1
    val kept = mutableListOf<String?>("kept")
    for ((last, reason) in listOf(
      "INSERT INTO t VALUES (9, 'bad', NULL)" to "the guard says no",
      "INSERT INTO t VALUES (1, 'again', NULL)" to "UNIQUE constraint failed",
      "INSERT OR ROLLBACK INTO t VALUES (1, 'again', NULL)" to "UNIQUE constraint failed",
      "INSERT INTO t VALUES (9, 'points nowhere', 10)" to "FOREIGN KEY constraint failed",
    )) {
      val failed = assertFailsWith<Exception>(last) {
        host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (8, 'undone', NULL)", emptyList()), SqlStatement(last, emptyList()), SqlStatement("SELECT 1", emptyList())))
      }
      assertTrue(reason in failed.message!!, "${failed.message} for: $last")
      host.execute("INSERT INTO t VALUES (?, 'alone', NULL)", listOf("${++id}"))
      host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (?, 'in a batch', NULL)", listOf("${++id}"))))
      kept += listOf("alone", "in a batch")
      assertEquals(kept, first("SELECT v FROM t ORDER BY id"), last)
      assertEquals("${kept.size}", countedByAnother("t"), last)
    }
  }

  private fun countedByAnother(table: String): String =
    DriverManager.getConnection("jdbc:sqlite:${root.walk().single { it.name == "portal-app.db" }}").use { database ->
      database.createStatement().use { it.executeQuery("SELECT count(*) FROM $table").getString(1) }
    }

  /** Android ties a transaction to its thread: every later statement of every screen would wait for one that the guest left open. */
  @Test fun aTransactionOfTheGuestsOwnIsRefused(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    for (sql in listOf("BEGIN", " ;/* */ begin immediate", "COMMIT", "END", "ROLLBACK", "SAVEPOINT s", "RELEASE s")) {
      for (call in listOf<suspend () -> Unit>(
        { host.execute(sql, emptyList()) },
        { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')", emptyList()), SqlStatement(sql, emptyList()))) },
      )) {
        val refused = assertFailsWith<IllegalArgumentException>(sql) { call() }
        assertTrue(refused.message!!.startsWith("HostSqlDriver refused: ") && "executeBatch" in refused.message!!, refused.message)
      }
    }
    assertEquals("0", countedByAnother("t"))
    host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('next')", emptyList())))
    assertEquals("1", countedByAnother("t"))
  }

  /**
   * Android finds a statement's first word by rules of its own, and runs what it takes for BEGIN, COMMIT or ROLLBACK itself: SQLite would
   * refuse these texts, or read a SELECT.
   */
  @Test fun whatAndroidTakesForATransactionIsRefused(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    for (word in listOf("BEGIN", "COMMIT", "END", "ROLLBACK")) {
      for (sql in listOf("/**/\u0001$word", " \u0001$word", "/***/ SELECT 1 /* */$word")) {
        for (call in listOf<suspend () -> Unit>(
          { host.execute(sql, emptyList()) },
          { host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')", emptyList()), SqlStatement(sql, emptyList()))) },
        )) {
          val refused = assertFailsWith<IllegalArgumentException>(sql) { call() }
          assertTrue(refused.message!!.startsWith("HostSqlDriver refused: ") && "executeBatch" in refused.message!!, refused.message)
          // Another statement to SQLite: only Android's reading refuses it, and the comment is why.
          if ("SELECT" in sql) assertTrue("leave out the comment before it" in refused.message!!, refused.message)
        }
      }
    }
    assertEquals("0", countedByAnother("t"))
    host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('next')", emptyList())))
    assertEquals("1", countedByAnother("t"))
  }

  @Test fun aCommentOrAWordInsideAStatementIsNotATransaction(): Unit = runBlocking {
    val statements = listOf(
      "/* begin */ CREATE TABLE t(v TEXT)",
      "/***/ CREATE TABLE log(v TEXT)",
      "-- commit\nCREATE TRIGGER copy AFTER INSERT ON t BEGIN INSERT INTO log VALUES (new.v); END",
      "/* a */ INSERT INTO t VALUES ('begin'), ('/* */BEGIN'), ('/***/ COMMIT')",
      "/***/ INSERT INTO t VALUES ('rollback')",
    )
    statements.dropLast(1).forEach { host.execute(it, emptyList()) }
    host.executeBatch(listOf(SqlStatement(statements.last(), emptyList())))
    val all = listOf<String?>("begin", "/* */BEGIN", "/***/ COMMIT", "rollback")
    assertEquals(all, first("SELECT v FROM log -- end"))
    assertEquals(all, first("SELECT CASE WHEN 1 THEN v END /* begin */ FROM log"))
  }

  /** The same numbers as IosSqlHostTest.kt: UTF-16 units, and 16 more a value and a row, whatever the letters are. */
  @Test fun lettersThatAreNotLatinCountAsOneCharacterEach(): Unit = runBlocking {
    val letters = "replace(hex(zeroblob(200000)), '0', '\u0905')"
    val rows = "SELECT substr($letters, 1, 20000) FROM ${counting(400)}"
    assertEquals(List(400) { 20_000 }, first(rows).map { it!!.length })
    // What is left for one more row, of which the last letter takes two units: 8 Mi - 400 * (20,000 + 32) - 32.
    fun andOneMore(units: Int) = "$rows UNION ALL SELECT substr($letters, 1, ${units - 2}) || '\uD83D\uDE00'"
    assertEquals(375_776, first(andOneMore(375_776)).last()!!.length)
    val refused = assertFailsWith<IllegalArgumentException> { first(andOneMore(375_777)) }
    assertTrue("LIMIT and OFFSET" in refused.message!!, refused.message)
  }

  @Test fun whatAWriteChangedIsCounted(): Unit = runBlocking {
    suspend fun affected(sql: String, vararg args: String?) = host.execute(sql, args.toList()).rowsAffected
    assertEquals(0L, affected("CREATE TABLE t(k TEXT PRIMARY KEY, v TEXT)"))
    assertEquals(1L, affected("INSERT INTO t VALUES (?, ?)", "a", null))
    assertEquals(0L, affected("INSERT OR IGNORE INTO t VALUES (?, ?)", "a", "again"))
    assertEquals(1L, affected("INSERT INTO t VALUES (?, ?)", "b", "it's"))
    assertEquals(listOf<String?>(null, "it's"), first("SELECT v FROM t ORDER BY k"))
    assertEquals(2L, affected("UPDATE t SET v = ?", "both"))
    assertEquals(0L, affected("CREATE INDEX i ON t(v)"))
    assertEquals(1L, affected("DELETE FROM t WHERE k = ?", "a"))
    val batch = listOf(SqlStatement("INSERT INTO t VALUES (?, ?)", listOf("c", null)), SqlStatement("DELETE FROM t", emptyList()))
    assertEquals(3L, host.executeBatch(batch).rowsAffected)
  }

  /** Its twin is in IosSqlHostTest.kt. */
  @Test fun theDatabaseGrowsToItsLimitAndNoFurther(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v BLOB)", emptyList())
    val fifth = "INSERT INTO t VALUES (zeroblob(${MAX_DATABASE_BYTES / 5}))" // With SQLite's own pages, four fit.
    repeat(4) { host.execute(fifth, emptyList()) }
    for (sql in listOf("PRAGMA max_page_count = 4294967294", "PRAGMA page_size = 65536")) {
      assertFailsWith<IllegalArgumentException>(sql) { host.execute(sql, emptyList()) }
    }
    val full = assertFailsWith<Exception> { host.execute(fifth, emptyList()) }
    assertTrue("full" in full.message!!, full.message)
    assertEquals(listOf<String?>("4"), first("SELECT count(*) FROM t"))
    host.execute("DELETE FROM t", emptyList())
    host.execute(fifth, emptyList()) // The space of what was deleted is used again.
  }

  /**
   * Whatever is in the file's place, the host is made, and only the guest's statements fail. Its twin is in IosSqlHostTest.kt. Android itself
   * deletes a damaged file; the SQLite of these tests keeps it.
   */
  @Test fun aDatabaseThatCannotBeOpenedFailsItsStatementsOnly(): Unit = runBlocking {
    val real = File(root, "real.db").also { file ->
      DriverManager.getConnection("jdbc:sqlite:$file").use { database ->
        database.createStatement().use {
          it.execute("CREATE TABLE t(v BLOB)")
          it.execute("INSERT INTO t VALUES (zeroblob(100000))")
        }
      }
    }.readBytes()
    val inItsPlace = mapOf<String, (File) -> Unit>(
      "random bytes" to { it.writeBytes(Random(1).nextBytes(20_000)) },
      "a real one, cut in its first page" to { it.writeBytes(real.copyOf(1_000)) },
      "a real one, cut later" to { it.writeBytes(real.copyOf(real.size / 2)) },
      "a directory" to { it.mkdirs() },
    )
    for ((what, put) in inItsPlace) {
      val app = Context(File(root, what))
      val file = File(app.noBackupFilesDir, "keliver/portal-app.db").also { it.parentFile.mkdirs() }
      put(file)
      val damaged = AndroidSqlHost(app)
      repeat(2) {
        assertFailsWith<Exception>(what) { damaged.execute("SELECT sum(length(CAST(v AS TEXT))) FROM t", emptyList()) }
        assertFailsWith<Exception>(what) { damaged.executeBatch(listOf(SqlStatement("UPDATE t SET v = 'x'", emptyList()))) }
      }
      if (what == "a real one, cut later") continue // It opened, with its limit.
      // It can be opened now: the next statement does that, with the size limit.
      assertTrue(file.deleteRecursively(), what)
      damaged.execute("CREATE TABLE t(v BLOB)", emptyList())
      val fifth = "INSERT INTO t VALUES (zeroblob(${MAX_DATABASE_BYTES / 5}))"
      repeat(4) { damaged.execute(fifth, emptyList()) }
      val full = assertFailsWith<Exception>(what) { damaged.execute(fifth, emptyList()) }
      assertTrue("full" in full.message!!, full.message)
      file.delete()
    }
  }

  /** An empty file is an empty database to SQLite. */
  @Test fun anEmptyFileIsANewDatabase(): Unit = runBlocking {
    val app = Context(File(root, "empty"))
    val file = File(app.noBackupFilesDir, "keliver/portal-app.db").also { it.parentFile.mkdirs() }
    assertTrue(file.createNewFile())
    AndroidSqlHost(app).execute("CREATE TABLE t(v TEXT)", emptyList())
    assertTrue(file.length() > 0)
  }

  @Test fun theAppsOtherDatabasesAreNotOpened(): Unit = runBlocking {
    val copy = File(root, "copy.db")
    for (sql in listOf("ATTACH DATABASE '$other' AS other", " ;/* */ attach '$other' as other", "/**/ \u000BATTACH '$other' AS other", "PRAGMA \u000Bsoft_heap_limit=0", "PRAGMA writable_schema=ON", "VACUUM INTO '$copy'", "DETACH DATABASE other")) {
      val refused = assertFailsWith<IllegalArgumentException>(sql) { host.execute(sql, emptyList()) }
      assertTrue(refused.message!!.startsWith("HostSqlDriver refused: "), refused.message)
    }
    assertEquals(listOf<String?>("main"), first("SELECT name FROM pragma_database_list"))
    assertFalse(copy.exists())
  }

  /**
   * Whatever SQLite itself runs as one of the refused statements, the check refuses: each statement with every
   * control character, comment and mark, one or two of them, in place of `~`, run on a SQLite without the check.
   * The twin of this table is in IosSqlHostTest.kt.
   */
  @Test fun whateverSqliteRunsAsARefusedStatementIsRefused() {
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
    DriverManager.getConnection("jdbc:sqlite::memory:").use { database ->
      fun runs(sql: String) = try {
        database.prepareStatement(sql).use { it.execute() }
        true
      } catch (_: SQLException) {
        false
      }
      val allowed = mutableListOf<String>()
      for ((statement, before, after) in table) {
        var ran = 0
        // Inside a statement `;` ends it, and what is left is another one.
        for (gap in if (statement.startsWith("~")) gaps else gaps.filter { ';' !in it }) {
          val sql = statement.replace("~", gap)
          if (before != null) check(runs(before))
          if (runs(sql)) {
            ran++
            if (guestSqlRefusal(sql) == null) allowed += sql
            if (after != null) check(runs(after))
          } else if (before != null) {
            check(runs(if (before == attach) detach else "ROLLBACK"))
          }
        }
        // At least each pair that begins with one of the five spaces and goes on with one of the seven.
        assertTrue(ran >= 35, "SQLite ran only $ran forms of $statement")
      }
      assertEquals(emptyList(), allowed.map { sql -> sql.map { if (it in ' '..'~') "$it" else "<${it.code}>" }.joinToString("") })
    }
  }

  @Test fun aBatchWithOneRefusedStatementRunsNothing(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    assertFailsWith<IllegalArgumentException> {
      host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')", emptyList()), SqlStatement("ATTACH '$other' AS other", emptyList())))
    }
    assertEquals(listOf<String?>("0"), first("SELECT count(*) FROM t"))
    // No transaction is left open: the next batch runs.
    host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (?)", listOf("y"))))
    assertEquals(listOf<String?>("y"), first("SELECT v FROM t"))
  }
}
