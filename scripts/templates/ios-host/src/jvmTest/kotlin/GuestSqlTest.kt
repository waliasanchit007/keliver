package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a guest's SQL may not do (GuestSql.kt), and that nothing else is refused. */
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

  @Test fun pragmasThatReachOutsideAreRefused() {
    for (name in listOf("temp_store_directory", "data_store_directory", "lock_proxy_file", "soft_heap_limit", "hard_heap_limit", "writable_schema")) {
      assertRefused("PRAGMA $name", "PRAGMA $name = 'x'")
      assertRefused("PRAGMA $name", "pragma ${name.uppercase()}('x')")
      assertRefused("PRAGMA $name", "PRAGMA main.$name")
      assertRefused("PRAGMA $name", "PRAGMA /* */ \"main\" . -- \n \"$name\" = 'x'")
      assertRefused("PRAGMA $name", "PRAGMA [$name]='x'")
      assertRefused("PRAGMA $name", "PRAGMA `$name`='x'")
      assertRefused("PRAGMA $name", "PRAGMA 'main'.'$name'='x'")
    }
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
        "BEGIN",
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
}
