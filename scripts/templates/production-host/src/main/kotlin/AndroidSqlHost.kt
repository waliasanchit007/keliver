/*
 * The Android side of Keliver's data-layer wire (HostSqlDriver): ONE dumb SQLite executor.
 * The guest owns schema/queries/migrations (they ship OTA in the bundle);
 * this class never knows what tables exist. It serves that one database: a statement that
 * reaches past it is refused (GuestSql.kt). The file is kept out of backups and device
 * transfers unless keliver.backupGuestDatabase says otherwise (GuestDatabase.kt).
 */
package @@PACKAGE@@

import android.content.Context
import android.database.sqlite.SQLiteDatabase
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
import kotlinx.coroutines.withContext

class AndroidSqlHost(context: Context) : HostSqlDriver {
  private val db: SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(
    guestDatabaseFile(
      notBackedUp = File(context.noBackupFilesDir, "keliver/portal-app.db"),
      backedUp = context.getDatabasePath("portal-app.db"),
      backUp = BuildConfig.KELIVER_BACKUP_GUEST_DATABASE,
      disk = AndroidMoveDisk,
    ) { Log.w(TAG, it) },
    null,
  )

  override suspend fun execute(sql: String, args: List<String?>): SqlRows = withContext(Dispatchers.IO) {
    checkGuestSql(sql)
    val trimmed = sql.trim()
    if (trimmed.startsWith("SELECT", ignoreCase = true) || trimmed.startsWith("PRAGMA", ignoreCase = true)) {
      db.rawQuery(sql, args.map { it ?: "" }.toTypedArray()).use { c ->
        val rows = mutableListOf<SqlRow>()
        while (c.moveToNext()) {
          rows += SqlRow((0 until c.columnCount).map { i -> if (c.isNull(i)) null else c.getString(i) })
        }
        SqlRows(rows = rows)
      }
    } else {
      db.compileStatement(sql).use { stmt ->
        args.forEachIndexed { i, a -> if (a == null) stmt.bindNull(i + 1) else stmt.bindString(i + 1, a) }
        val affected = when {
          trimmed.startsWith("INSERT", ignoreCase = true) -> if (stmt.executeInsert() >= 0) 1L else 0L
          trimmed.startsWith("UPDATE", ignoreCase = true) ||
            trimmed.startsWith("DELETE", ignoreCase = true) -> stmt.executeUpdateDelete().toLong()
          else -> { stmt.execute(); 0L }
        }
        SqlRows(rowsAffected = affected)
      }
    }
  }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows = withContext(Dispatchers.IO) {
    statements.forEach { checkGuestSql(it.sql) } // All of them, before any of them runs.
    var affected = 0L
    db.beginTransaction()
    try {
      statements.forEach { affected += execute(it.sql, it.args).rowsAffected }
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
    }
    SqlRows(rowsAffected = affected)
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
