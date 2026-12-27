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
      assertTrue(withTimeoutOrNull(10_000) { call.join() } != null, "it still runs: $sql")
      assertEquals(listOf<String?>("kept"), first("SELECT v FROM t"))
    }
  }

  /** A batch gets the same few seconds as a write, then it is undone whole. */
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
    assertTrue(withTimeoutOrNull(10_000) { call.join() } != null, "it still runs")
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
    // In the guest's own transaction, undone by the guest, or by SQLite because a write in it fails.
    run("CREATE TABLE one(id INTEGER PRIMARY KEY)")
    run("INSERT INTO one VALUES (1)")
    for (undo in listOf<suspend () -> Unit>({ run("ROLLBACK") }, { assertFailsWith<Exception> { run("INSERT OR ROLLBACK INTO one VALUES (1)") } })) {
      run("BEGIN")
      run("ALTER TABLE notes ADD COLUMN five INTEGER DEFAULT 5")
      assertEquals(listOf<String?>("1", "a", "3", "4", "5"), row())
      undo()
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
            check(runs(detach))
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
