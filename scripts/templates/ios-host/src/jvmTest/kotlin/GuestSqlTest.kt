package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** What a guest's SQL may not do (GuestSql.kt), that nothing else is refused, and when a statement is ended. */
class GuestSqlTest {
  private fun assertRefused(what: String, sql: String) {
    val refusal = guestSqlRefusal(sql)
    assertTrue(refusal != null && refusal.startsWith("$what is refused: "), "$refusal for: $sql")
  }

  @Test fun otherDatabaseFilesAreRefused() {
    assertRefused("ATTACH", "ATTACH DATABASE 'other.db' AS other")
    assertRefused("ATTACH", "attach 'other.db' as other")
    assertRefused("ATTACH", "ATTACH'other.db'AS other")
    assertRefused("ATTACH", "Attach ? AS other")
    assertRefused("DETACH", "DETACH DATABASE other")
    assertRefused("VACUUM", "VACUUM")
    assertRefused("VACUUM", "VACUUM;")
    assertRefused("VACUUM", "vacuum main")
    assertRefused("VACUUM", "VACUUM INTO 'copy.db'")
  }

  @Test fun whatSqliteSkipsIsSkipped() {
    for (skipped in listOf(" ", "\t\n\u000C\r ", ";", " ; ;\n", "\uFEFF", "-- a note\n", "/* a note */", "/**/", "/* -- */", "-- /*\n", "/* ; * / */;--\n\uFEFF ", "/**/ \u000B", "; \u000B", "-- x\n\u000B")) {
      assertRefused("ATTACH", "${skipped}ATTACH 'other.db' AS other")
      assertNull(guestSqlRefusal("${skipped}SELECT 1"), skipped)
    }
    // Android's SQLiteProgram trims every character up to the space before SQLite sees the text.
    assertRefused("ATTACH", "\u0000\u0001\u000B ATTACH 'other.db' AS other")
    assertRefused("ATTACH", "ATTACH/**/'other.db' AS other")
    // White space is the same at every place.
    for (space in " \t\n\u000B\u000C\r\uFEFF") {
      assertRefused("ATTACH", "; ${space}ATTACH 'other.db' AS other")
      assertRefused("VACUUM", "EXPLAIN ${space}QUERY ${space}PLAN ${space}VACUUM")
      assertRefused("PRAGMA soft_heap_limit", "PRAGMA ${space}main ${space}. ${space}soft_heap_limit = 1")
      assertRefused("PRAGMA soft_heap_limit", "PRAGMA ${space}\"soft_heap_limit\" = 1")
    }
  }

  /** SQLite prepares what it explains, and a pragma may act as it is prepared. */
  @Test fun explainIsLookedThrough() {
    assertRefused("ATTACH", "EXPLAIN ATTACH 'other.db' AS other")
    assertRefused("VACUUM", "explain /* */ query -- \n plan VACUUM")
    assertRefused("PRAGMA temp_store_directory", "EXPLAIN PRAGMA temp_store_directory = 'x'")
    assertNull(guestSqlRefusal("EXPLAIN QUERY PLAN SELECT * FROM attach"))
    assertNull(guestSqlRefusal("EXPLAIN SELECT 1"))
  }

  @Test fun pragmasThatReachOutsideOrLiftTheSizeLimitAreRefused() {
    for (name in listOf("temp_store_directory", "data_store_directory", "lock_proxy_file", "soft_heap_limit", "hard_heap_limit", "writable_schema", "max_page_count", "page_size", "wal_autocheckpoint")) {
      assertRefused("PRAGMA $name", "PRAGMA $name = 'x'")
      assertRefused("PRAGMA $name", "pragma ${name.uppercase()}('x')")
      assertRefused("PRAGMA $name", "PRAGMA main.$name")
      assertRefused("PRAGMA $name", "PRAGMA /* */ \"main\" . -- \n \"$name\" = 'x'")
      assertRefused("PRAGMA $name", "PRAGMA [$name]='x'")
      assertRefused("PRAGMA $name", "PRAGMA `$name`='x'")
      assertRefused("PRAGMA $name", "PRAGMA 'main'.'$name'='x'")
    }
  }

  @Test fun transactionsOfTheGuestsOwnAreRefused() {
    for (sql in listOf("BEGIN", "BEGIN;", "begin immediate", "BEGIN EXCLUSIVE TRANSACTION", "COMMIT", "END", "end transaction", "ROLLBACK", "ROLLBACK TO s", "SAVEPOINT s", "RELEASE s", "Release Savepoint s")) {
      val word = sql.substringBefore(' ').removeSuffix(";").uppercase()
      for (before in listOf("", " ", "; ", "/* a note */", "-- a note\n", "EXPLAIN ")) assertRefused(word, before + sql)
    }
    // Android takes a statement for one of these by its first three letters, before SQLite reads it.
    for (sql in listOf("BEG", "BEGINS", "COMMENT", "ENDS", "ROLL")) assertRefused(sql, sql)
    val refused = assertFailsWith<IllegalArgumentException> { checkGuestSql("BEGIN") }
    assertEquals(
      "HostSqlDriver refused: BEGIN is refused: a transaction left open would stop or lose what every screen writes after it. " +
        "Send the statements that belong together with executeBatch: it runs them in one transaction.",
      refused.message,
    )
  }

  @Test fun aTextInTheOtherByteOrderIsRefused() {
    val swapped = "ATTACH 'other.db' AS other".map { (it.code shl 8).toChar() }.joinToString("")
    assertRefused("A statement that begins with U+FFFE", "\uFFFE$swapped")
    assertRefused("A statement that begins with U+FFFE", " \uFFFE$swapped")
  }

  @Test fun everythingElseRuns() {
    for (
      sql in listOf(
        "",
        ";",
        "-- ATTACH 'other.db' AS other",
        "/* ATTACH 'other.db' AS other",
        "SELECT 'attach'",
        "SELECT 1 -- ATTACH",
        "SELECT * FROM attachments",
        "INSERT INTO attachments VALUES ('VACUUM')",
        "INSERT INTO vacuum VALUES (';ATTACH')",
        "CREATE TABLE attach(detach TEXT)",
        "WITH attach AS (SELECT 1) SELECT * FROM attach",
        "WITH attach AS (SELECT 1) INSERT INTO t SELECT * FROM attach",
        "UPDATE t SET v = 'temp_store_directory'",
        "DELETE FROM t",
        "REINDEX",
        "SELECT 'BEGIN' -- ;BEGIN",
        "CREATE TABLE begin_1(savepoint_1 TEXT)",
        // SQLite's own words for undoing a transaction from inside a statement.
        "CREATE TRIGGER g BEFORE INSERT ON t BEGIN SELECT RAISE(ROLLBACK, 'no'); END",
        "CREATE TABLE u(id INTEGER PRIMARY KEY ON CONFLICT ROLLBACK)",
        "INSERT OR ROLLBACK INTO t VALUES (1)",
        "savepoints",
        "release_1",
        "attachments",
        "ATTACH_1",
        "- ATTACH",
        "/ ATTACH",
        "PRAGMA",
        "PRAGMA main.",
        // The guest's own file and the journals beside it, nowhere else.
        "PRAGMA journal_mode=WAL",
        "PRAGMA user_version",
        "PRAGMA user_version = 3",
        "PRAGMA foreign_keys=ON",
        "PRAGMA table_info(temp_store_directory)",
        "PRAGMA table_info('temp_store_directory')",
        "PRAGMA temp_store = MEMORY",
        "PRAGMA wal_checkpoint(TRUNCATE)",
      )
    ) {
      assertNull(guestSqlRefusal(sql), sql)
    }
  }

  @Test fun theErrorSaysWhatAndWhatToDo() {
    val refused = assertFailsWith<IllegalArgumentException> { checkGuestSql("ATTACH 'other.db' AS other") }
    assertEquals(
      "HostSqlDriver refused: ATTACH is refused: a guest has one database, its own, and opens no other file. Keep the data in tables of that database.",
      refused.message,
    )
    checkGuestSql("SELECT 1")
  }

  @Test fun oneResultHoldsRowsAndCharactersTogetherUpToTheLimit() {
    // A screen that reads 10,000 rows of ten columns of twenty characters.
    val screen = ResultSize()
    repeat(10_000) {
      screen.addRow()
      repeat(10) { screen.addValue(20) }
    }
    val small = ResultSize(most = 100)
    small.addRow()
    small.addValue(68)
    val refused = assertFailsWith<IllegalArgumentException> { small.addRow() }
    assertEquals(
      "HostSqlDriver refused: the result is larger than one call returns (100 characters, all its rows together). Read it in pages, with LIMIT and OFFSET.",
      refused.message,
    )
    assertFailsWith<IllegalArgumentException> { ResultSize().addValue(MAX_RESULT_CHARS.toInt()) }
    // By its UTF-8 bytes only what cannot fit is refused: 84 units may be 252 bytes. It adds nothing.
    ResultSize(most = 100).run {
      repeat(3) { checkFits(utf8Bytes = 252) }
      assertFailsWith<IllegalArgumentException> { checkFits(utf8Bytes = 253) }
      addValue(84)
      assertFailsWith<IllegalArgumentException> { checkFits(utf8Bytes = 0) }
    }
    // Empty rows count too.
    assertFailsWith<IllegalArgumentException> { ResultSize().run { while (true) addRow() } }
  }

  @Test fun onlyWhatSurelyReadsCountsAsARead() {
    for (sql in listOf("SELECT 1", " /* */ select 1", "-- x\nVALUES (1)", "PRAGMA user_version", "EXPLAIN DELETE FROM t")) assertTrue(guestSqlReads(sql), sql)
    for (sql in listOf("INSERT INTO t SELECT 1", "WITH a AS (SELECT 1) DELETE FROM t", "REINDEX", "")) assertFalse(guestSqlReads(sql), sql)
  }

  /** A statement that ends only when it is interrupted, as SQLite's: an interrupt before it runs is not heard. */
  private class Endless(private val workMillis: Long = 60_000) {
    val running = CompletableDeferred<Unit>()

    @Volatile var interrupts = 0

    fun interrupt() {
      interrupts++
    }

    fun run(): String {
      Thread.sleep(20)
      val before = interrupts
      running.complete(Unit)
      val until = System.nanoTime() + workMillis * 1_000_000
      while (System.nanoTime() < until) {
        if (interrupts > before) error("interrupted")
        Thread.sleep(1)
      }
      return "done"
    }
  }

  private val quick = EndableStatements(readMillis = 1_000, writeMillis = 2_000, writeGraceMillis = 400, lookMillis = 5)

  @Test fun aReadEndsWhenItsCallIsCancelledAndNothingInterruptsTheNextOne() = runBlocking {
    val read = Endless()
    val call = CoroutineScope(Dispatchers.Default).launch { quick.run(reads = true, read::interrupt) { read.run() } }
    read.running.await()
    call.cancel()
    withTimeout(5_000) { call.join() }
    val interrupts = read.interrupts
    assertTrue(interrupts > 0)
    assertEquals("done", quick.run(reads = true, read::interrupt) { Endless(workMillis = 50).run() })
    assertEquals(interrupts, read.interrupts)
  }

  @Test fun aWriteMayFinishAfterItsCallIsCancelledButNotRunForever() = runBlocking {
    var saved = ""
    val short = Endless(workMillis = 50)
    val saving = CoroutineScope(Dispatchers.Default).launch { quick.run(reads = false, short::interrupt) { saved = short.run() } }
    short.running.await()
    saving.cancel()
    withTimeout(5_000) { saving.join() }
    assertEquals("done" to 0, saved to short.interrupts)

    val endless = Endless()
    val stuck = CoroutineScope(Dispatchers.Default).launch { quick.run(reads = false, endless::interrupt) { endless.run() } }
    endless.running.await()
    stuck.cancel()
    withTimeout(5_000) { stuck.join() }
    assertTrue(endless.interrupts > 0)
  }

  @Test fun aStatementThatRunsTooLongEndsWithAnErrorThatSaysWhatToDo() = runBlocking {
    for ((reads, seconds, instead) in listOf(Triple(true, 1, "LIMIT and OFFSET"), Triple(false, 2, "fewer rows"))) {
      val endless = Endless()
      val ended = assertFailsWith<IllegalStateException> { quick.run(reads, endless::interrupt) { endless.run() } }
      assertTrue("more than $seconds seconds" in ended.message!! && instead in ended.message!!, ended.message)
    }
    // An error of the statement's own stays as it is.
    assertEquals("no such table", assertFailsWith<IllegalStateException> { quick.run(reads = true, {}) { error("no such table") } }.message)
  }
}
