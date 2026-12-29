/*
 * The guest gets its own database and nothing else: what its SQL may not do, checked before a statement
 * runs (AndroidSqlHost.kt, IosSqlHost.kt), how large one result may be, and when a statement that runs is
 * ended. One file for both hosts: keep them the same.
 */
package @@PACKAGE@@

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Throws, before anything runs, when [sql] would reach past the guest's own database. A batch checks all of its statements first. */
internal fun checkGuestSql(sql: String) {
  guestSqlRefusal(sql)?.let { throw IllegalArgumentException("HostSqlDriver refused: $it") }
}

/**
 * Why [sql] is refused, or null when it may run: ATTACH and DETACH (another database file), VACUUM (it writes
 * the database to another file, and VACUUM INTO leaves one there), the pragmas in [OUTSIDE_PRAGMAS],
 * PRAGMA writable_schema (it opens SQLite's own schema table to INSERT, UPDATE and DELETE), the pragmas that
 * would lift [MAX_DATABASE_BYTES] ([SIZE_PRAGMAS]), and what begins or ends a transaction ([isTransaction]).
 * The hosts' own statements (a batch's transaction, the size limit) do not come through here.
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
        in SIZE_PRAGMAS -> "PRAGMA $name is refused: the host limits how large the guest's database may become. Leave it out."
        "writable_schema" -> "PRAGMA writable_schema is refused: SQLite keeps its schema table itself. Change tables with CREATE, ALTER and DROP."
        else -> null
      }
    }
    else -> if (isTransaction(word)) "${word.uppercase()} is refused: $NO_TRANSACTION" else null
  }
}

/**
 * BEGIN, COMMIT, END, ROLLBACK, SAVEPOINT and RELEASE. Android ties a transaction to the thread it began on, with the only connection: every
 * later statement would wait for it and fail. On iOS later writes would be in it, and be lost when the app ends. The first four by three
 * letters, because Android goes by those, before SQLite reads the text; no other statement of SQLite begins with them. Which three letters
 * come first Android decides by its own rules, so AndroidSqlHost.kt asks it too.
 */
private fun isTransaction(word: String) = word.take(3) in setOf("beg", "com", "end", "rol") || word == "savepoint" || word == "release"

private const val ONE_DATABASE = "a guest has one database, its own, and opens no other file."
internal const val NO_TRANSACTION = "a transaction left open would stop or lose what every screen writes after it. " +
  "Send the statements that belong together with executeBatch: it runs them in one transaction."

/**
 * The pragmas that name a file or a directory, or set a limit for every database of the app's process.
 * journal_mode is not one: every mode writes beside the guest's own database only.
 */
private val OUTSIDE_PRAGMAS = setOf("temp_store_directory", "data_store_directory", "lock_proxy_file", "soft_heap_limit", "hard_heap_limit")

/**
 * How large the guests' database file may become: a write past it fails with SQLite's "database or disk is full", and what is stored
 * stays. A database that was already larger keeps its size. Your app may change the number.
 */
internal const val MAX_DATABASE_BYTES = 256L * 1024 * 1024

/** The limit itself, the size of the pages it is counted in, and what keeps the write-ahead log short. */
private val SIZE_PRAGMAS = setOf("max_page_count", "page_size", "wal_autocheckpoint")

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

/**
 * What one result may hold, in characters (UTF-16 units, on both hosts): each value counts its own and [OVERHEAD] more, and each row [OVERHEAD]. A
 * result is built whole in the app's memory before the guest has any of it, so one without an end would end the app. 8 Mi is far over
 * what a screen reads at once (10,000 rows of ten columns of 20 characters are about 4 Mi).
 *
 * What it takes at its peak, worked out and not measured, for text that is not Latin (two bytes a character): the rows 16 MB, the JSON
 * they are handed over in 32 MB (its buffer doubles as it grows, and holds the old one and the new one for a moment), and the string made
 * of that 16 MB: about 65 MB. Latin text takes about half where a string keeps it in one byte a character. A control character
 * is six characters in JSON, so a result of nothing else would take several times as much. On iOS one Latin value of the largest size that
 * is read before it is counted (24 MiB) takes about 72 MiB for a moment, and is then refused.
 */
internal const val MAX_RESULT_CHARS = 8L * 1024 * 1024

/** What a row, and a value of any length, takes beside its characters. */
private const val OVERHEAD = 16L

/** Adds up one statement's result while its rows are read, and throws once it is over [most]. */
internal class ResultSize(private val most: Long = MAX_RESULT_CHARS) {
  private var size = 0L

  fun addRow() = add(0)

  /** [length]: in UTF-16 units, what a string's length is. */
  fun addValue(length: Int) = add(length.toLong())

  /**
   * Throws when a value of [utf8Bytes] cannot fit, whatever its letters are: a UTF-16 unit takes at most three bytes. Adds nothing. For a
   * host that has the bytes before the string (iOS): one huge value is not copied.
   */
  fun checkFits(utf8Bytes: Int) = refuseOver(size + (utf8Bytes + 2L) / 3 + OVERHEAD)

  private fun add(length: Long) {
    size += length + OVERHEAD
    refuseOver(size)
  }

  private fun refuseOver(total: Long) {
    require(total <= most) {
      "HostSqlDriver refused: the result is larger than one call returns ($most characters, all its rows together). Read it in pages, with LIMIT and OFFSET."
    }
  }
}

/** Whether [sql] only reads, by its first word. One that begins with WITH may write, and counts as a write. */
internal fun guestSqlReads(sql: String): Boolean = SqlWords(sql).word(first = true) in setOf("select", "values", "pragma", "explain")

/**
 * Whether [sql] may change which columns a table has, by its first word. No pragma that [checkGuestSql] allows does. The Android host
 * asks (AndroidSqlHost.kt); the iOS host prepares each statement anew.
 */
internal fun guestSqlChangesSchema(sql: String): Boolean = SqlWords(sql).word(first = true) in setOf("create", "alter", "drop")

/**
 * Runs the guest's statements so that each can be ended from outside: SQLite does not stop by itself, and one that never ends would keep
 * a thread and the only connection for good.
 *
 * - A statement whose call is cancelled (the app's session closed, the guest was ended, or wiped on the 0.5 line) is ended: a read at
 *   once, a write [writeGraceMillis] later, because what a screen saves as it closes should be saved. One that still waits for the
 *   statement before it does not begin: after a wipe it would write the old guest's data into the new database.
 * - A read that takes longer than [readMillis], or a write or a batch longer than [writeMillis], is ended with an error for the guest.
 *   Nobody waits that long for a screen, and Android counts all rows of a query before the host gets the first, so there [ResultSize]
 *   alone does not end a query without an end.
 */
internal class EndableStatements(
  private val readMillis: Long = 30_000,
  private val writeMillis: Long = 120_000,
  private val writeGraceMillis: Long = 5_000,
  private val lookMillis: Long = 100,
) {
  /**
   * What [statement] returns or throws. It runs on one thread from its begin to its end, and cannot suspend. [interrupt] ends it, from
   * another thread: it is called again and again until the statement is over, and never afterwards.
   */
  suspend fun <T> run(reads: Boolean, interrupt: () -> Unit, statement: () -> T): T {
    val call = currentCoroutineContext().job
    call.ensureActive()
    val most = if (reads) readMillis else writeMillis
    var tooLong = false
    // Not a child of the call, which may be cancelled. Time is counted in looks, so the time a phone slept does not count.
    val watch = CoroutineScope(Dispatchers.Default).launch {
      var ran = 0L
      var unheard = 0L
      while (true) {
        delay(lookMillis)
        ran += lookMillis
        if (!call.isActive) unheard += lookMillis
        if (!call.isActive && (reads || unheard >= writeGraceMillis)) {
          interrupt()
        } else if (ran >= most) {
          tooLong = true
          interrupt()
        }
      }
    }
    val result = runCatching(statement)
    // Waited for: an interrupt that came later would end the next statement.
    withContext(NonCancellable) { watch.cancelAndJoin() }
    if (result.isFailure) {
      call.ensureActive()
      check(!tooLong) {
        val instead = if (reads) "Read less at a time: in pages, with LIMIT and OFFSET, or over an index." else "Change fewer rows at a time."
        "HostSqlDriver ended the statement: it ran for more than ${most / 1000} seconds. $instead"
      }
    }
    return result.getOrThrow()
  }
}
