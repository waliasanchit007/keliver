/*
 * The guest gets its own database and nothing else: what its SQL may not do, checked before a statement
 * runs (AndroidSqlHost.kt, IosSqlHost.kt). One file for both hosts: keep them the same.
 */
package @@PACKAGE@@

/** Throws, before anything runs, when [sql] would reach past the guest's own database. A batch checks all of its statements first. */
internal fun checkGuestSql(sql: String) {
  guestSqlRefusal(sql)?.let { throw IllegalArgumentException("HostSqlDriver refused: $it") }
}

/**
 * Why [sql] is refused, or null when it may run: ATTACH and DETACH (another database file), VACUUM (it writes
 * the database to another file, and VACUUM INTO leaves one there), the pragmas in [OUTSIDE_PRAGMAS], and
 * PRAGMA writable_schema (it opens SQLite's own schema table to INSERT, UPDATE and DELETE).
 *
 * Only the statement's own first word decides, found as SQLite finds it, so a table or a text with one of
 * these names is not refused. The hosts run the first statement of a text and nothing after it. EXPLAIN is
 * looked through: SQLite prepares the statement it explains, and some pragmas act as they are prepared. WITH
 * is not: only SELECT, INSERT, REPLACE, UPDATE and DELETE may follow it.
 */
internal fun guestSqlRefusal(sql: String): String? {
  // Android's SQLiteProgram drops these first characters before SQLite reads the text; SQLite itself refuses them.
  val text = SqlWords(sql.trimStart { it <= ' ' })
  // As UTF-16 this mark says that the rest is in the other byte order: SQLite would read other words than this does.
  if (text.sql.startsWith('\uFFFE')) return "A statement that begins with U+FFFE is refused: write it without that character."
  var word = text.word(first = true)
  if (word == "explain") {
    word = text.word()
    if (word == "query") {
      text.word() // PLAN
      word = text.word()
    }
  }
  return when (word) {
    "attach", "detach" -> "${word.uppercase()} is refused: $ONE_DATABASE Keep the data in tables of that database."
    "vacuum" -> "VACUUM is refused: $ONE_DATABASE SQLite uses the space of deleted rows again without it."
    "pragma" -> {
      var name = text.name()
      if (text.dot()) name = text.name()
      when (name) {
        in OUTSIDE_PRAGMAS -> "PRAGMA $name is refused: it reaches past the guest's own database. Leave it out."
        "writable_schema" -> "PRAGMA writable_schema is refused: SQLite keeps its schema table itself. Change tables with CREATE, ALTER and DROP."
        else -> null
      }
    }
    else -> null
  }
}

private const val ONE_DATABASE = "a guest has one database, its own, and opens no other file."

/**
 * The pragmas that name a file or a directory, or set a limit for every database of the app's process.
 * journal_mode is not one: every mode writes beside the guest's own database only.
 */
private val OUTSIDE_PRAGMAS = setOf("temp_store_directory", "data_store_directory", "lock_proxy_file", "soft_heap_limit", "hard_heap_limit")

/** The words at the start of [sql], as SQLite's tokenizer cuts them. */
private class SqlWords(val sql: String) {
  private var at = 0

  /** The next word in lower case, or "" when what comes next is not one. [first]: `;` may stand before it. */
  fun word(first: Boolean = false): String {
    skip(first)
    val start = at
    while (at < sql.length && sql[at].isWordPart()) at++
    return sql.substring(start, at).lowercase()
  }

  /** The next name in lower case, without its quotes if it has them. */
  fun name(): String {
    skip()
    val close = when (val open = sql.getOrNull(at)) {
      '"', '\'', '`' -> open
      '[' -> ']'
      else -> return word()
    }
    val end = sql.indexOf(close, at + 1)
    if (end < 0) return ""
    return sql.substring(at + 1, end).lowercase().also { at = end + 1 }
  }

  /** Whether a `.` comes next, which is taken. */
  fun dot(): Boolean {
    skip()
    return (sql.getOrNull(at) == '.').also { if (it) at++ }
  }

  /** What SQLite skips: white space, a byte order mark, comments, and before the first word `;`. */
  private fun skip(semicolons: Boolean = false) {
    while (at < sql.length) {
      when {
        sql[at] in SPACES || (semicolons && sql[at] == ';') -> at++
        sql.startsWith("--", at) -> at = sql.indexOf('\n', at).let { if (it < 0) sql.length else it }
        sql.startsWith("/*", at) -> at = sql.indexOf("*/", at + 2).let { if (it < 0) sql.length else it + 2 }
        else -> return
      }
    }
  }

  private fun Char.isWordPart() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_' || this == '$' || code >= 0x80

  private companion object {
    /**
     * Every character that SQLite reads as white space at any place, taken as white space at every place: SQLite
     * itself does not begin white space with a vertical tab, and refuses such a statement.
     */
    const val SPACES = " \t\n\u000B\u000C\r\uFEFF"
  }
}
