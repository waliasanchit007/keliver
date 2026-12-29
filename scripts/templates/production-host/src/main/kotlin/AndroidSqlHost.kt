/*
 * The Android side of Keliver's data-layer wire (HostSqlDriver): ONE dumb SQLite executor.
 * The guest owns schema/queries/migrations (they ship OTA in the bundle);
 * this class never knows what tables exist. It serves that one database: a statement that
 * reaches past it is refused, and one that runs too long or returns too much is ended (GuestSql.kt). The file is kept out of backups and device
 * transfers unless keliver.backupGuestDatabase says otherwise (GuestDatabase.kt).
 */
package @@PACKAGE@@

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRow
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AndroidSqlHost(private val context: Context) : HostSqlDriver {
  /** Null while it could not be opened, or not be given its size limit: no statement runs without that. After the constructor, in [turn]. */
  @Volatile private var opened: SQLiteDatabase? = null

  /** Opens it when that has yet to work: a file that cannot be opened fails the guest's statements, each of which tries again. */
  private val db: SQLiteDatabase get() = opened ?: open().also { opened = it }

  init {
    // Here, so that the first statement need not wait for it. What fails must neither end the app nor stop the load.
    runCatching { db }.onFailure { Log.w(TAG, "the guest's database could not be opened: its statements fail until it can be (${it::class.simpleName})") }
  }

  private fun open(): SQLiteDatabase {
    val made = SQLiteDatabase.openOrCreateDatabase(
      guestDatabaseFile(
        notBackedUp = File(context.noBackupFilesDir, "keliver/portal-app.db"),
        backedUp = context.getDatabasePath("portal-app.db"),
        backUp = BuildConfig.KELIVER_BACKUP_GUEST_DATABASE,
        disk = AndroidMoveDisk,
      ) { Log.w(TAG, it) },
      null,
    )
    try {
      made.maximumSize = MAX_DATABASE_BYTES
    } catch (e: Exception) {
      runCatching { made.close() }
      throw IllegalStateException("HostSqlDriver refused: the database's size limit could not be set: ${e.message}", e)
    }
    return made
  }

  // One connection, one statement at a time, so that the wait for another one is not counted as this one's time.
  private val turn = Mutex()
  private val endable = EndableStatements()

  /**
   * How often the guest's tables may have changed. Android keeps prepared statements by their text and reads how many columns one has
   * before SQLite prepares it again, so after a change the same query would return the old columns: this number, as a comment at its end,
   * makes it another text ([run]). In [turn].
   */
  private var schema = 0

  override suspend fun execute(sql: String, args: List<String?>): SqlRows = withContext(Dispatchers.IO) {
    checkStatement(sql)
    val end = CancellationSignal()
    turn.withLock { endable.run(guestSqlReads(sql), end::cancel) { run(sql, args, end) } }
  }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows = withContext(Dispatchers.IO) {
    statements.forEach { checkStatement(it.sql) } // All of them, before any of them runs.
    val end = CancellationSignal()
    turn.withLock {
      endable.run(reads = false, end::cancel) {
        var affected = 0L
        val before = schema
        val db = db
        db.beginTransaction() // The transaction is this thread's: nothing in it may suspend.
        try {
          statements.forEach { affected += run(it.sql, it.args, end).rowsAffected }
          db.setTransactionSuccessful()
        } catch (e: Throwable) {
          if (schema != before) schema++ // Its changes are undone too.
          // SQLite has undone it itself after ON CONFLICT ROLLBACK, a trigger's RAISE(ROLLBACK) or on a full disk. Android's own ROLLBACK then
          // fails, and its error would take the place of the statement's.
          runCatching { db.endTransaction() }
          throw e
        }
        try {
          db.endTransaction()
        } catch (e: Throwable) {
          if (schema != before) schema++
          // The commit failed (a deferred foreign key, say): Android is done with the transaction, but SQLite keeps it open, and what is written
          // next would be in it. Android takes a statement that begins with ROLLBACK for its own; after a `;` SQLite gets it.
          runCatching { db.execSQL(";ROLLBACK") }
          throw e
        }
        SqlRows(rowsAffected = affected)
      }
    }
  }

  /**
   * [checkGuestSql], and what Android itself takes for BEGIN, COMMIT or ROLLBACK: it runs its own transaction then, and SQLite never sees the
   * text. Android finds the first word by rules that are not SQLite's and differ between API levels, so it is asked, about the text as
   * SQLiteProgram cuts it. The comment that [run] may add changes no answer: it follows only a text that begins with SELECT or PRAGMA.
   */
  private fun checkStatement(sql: String) {
    checkGuestSql(sql)
    val word = when (DatabaseUtils.getSqlStatementType(sql.trim { it <= ' ' })) {
      DatabaseUtils.STATEMENT_BEGIN -> "BEGIN"
      DatabaseUtils.STATEMENT_COMMIT -> "COMMIT"
      DatabaseUtils.STATEMENT_ABORT -> "ROLLBACK"
      else -> return
    }
    throw IllegalArgumentException(
      "HostSqlDriver refused: Android takes this statement for $word, which is refused: $NO_TRANSACTION " +
        "If it is another statement, rewrite or leave out the comment before it.",
    )
  }

  private fun run(sql: String, args: List<String?>, end: CancellationSignal): SqlRows {
    val trimmed = sql.trim()
    fun begins(verb: String) = trimmed.startsWith(verb, ignoreCase = true)
    if (begins("SELECT") || begins("PRAGMA")) {
      // On a line of its own: the guest's text may end in a comment.
      val query = if (schema == 0) sql else "$sql\n/* $schema */"
      return db.rawQuery(query, args.map { it ?: "" }.toTypedArray(), end).use { c ->
        val size = ResultSize()
        val rows = mutableListOf<SqlRow>()
        while (c.moveToNext()) {
          size.addRow()
          rows += SqlRow(
            (0 until c.columnCount).map { i ->
              (if (c.isNull(i)) null else c.getString(i)).also { size.addValue(it?.length ?: 0) }
            },
          )
        }
        SqlRows(rows = rows)
      }
    }
    // A write goes through a cursor too: Android's SQLiteStatement cannot be ended while it runs.
    val bind = SQLiteDatabase.CursorFactory { _, driver, table, query ->
      args.forEachIndexed { i, a -> if (a == null) query.bindNull(i + 1) else query.bindString(i + 1, a) }
      SQLiteCursor(driver, table, query)
    }
    db.rawQueryWithFactory(bind, sql, emptyArray<String>(), "", end).use { c ->
      check(c.columnCount == 0) { "HostSqlDriver refused: a statement that returns rows begins with SELECT or PRAGMA, not: $sql" }
      c.moveToNext() // Runs it.
    }
    if (guestSqlChangesSchema(sql)) schema++
    return SqlRows(
      rowsAffected = when {
        begins("INSERT") -> minOf(changes(), 1L)
        begins("UPDATE") || begins("DELETE") -> changes()
        else -> 0L
      },
    )
  }

  /** The rows the last write changed. It has happened, so this is not ended with it. */
  private fun changes(): Long = db.rawQuery("SELECT changes()", emptyArray<String>(), CancellationSignal()).use { c ->
    c.moveToNext()
    c.getString(0).toLong()
  }
}

/** android.system.Os opens a folder, which java.io does not. Where a file system refuses to sync one, the move goes on without. */
private object AndroidMoveDisk : MoveDisk() {
  override fun syncFolder(folder: File) {
    try {
      val opened = Os.open(folder.path, OsConstants.O_RDONLY, 0)
      try {
        Os.fsync(opened)
      } finally {
        Os.close(opened)
      }
    } catch (e: ErrnoException) {
      Log.w(TAG, "the folder of the guest's database could not be synced: ${OsConstants.errnoName(e.errno)}")
    }
  }
}
