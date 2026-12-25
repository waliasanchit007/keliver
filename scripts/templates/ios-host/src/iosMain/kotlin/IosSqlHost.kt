/*
 * The iOS side of Keliver's data-layer wire (HostSqlDriver): ONE dumb SQLite
 * executor, the twin of the Android host's AndroidSqlHost. The guest owns the
 * schema, queries and migrations (they ship OTA in the bundle); this class
 * never knows what tables exist. The database lives in Application Support,
 * so the guest's data survives a restart, in a directory kept out of iCloud and
 * computer backups unless HostConfig.kt's BACKUP_GUEST_DATABASE says otherwise.
 */
@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRow
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.posix.rename
import keliver.sqlite3.SQLITE_DONE
import keliver.sqlite3.SQLITE_NULL
import keliver.sqlite3.SQLITE_OK
import keliver.sqlite3.SQLITE_ROW
import cnames.structs.sqlite3
import keliver.sqlite3.sqlite3_bind_null
import keliver.sqlite3.sqlite3_bind_text
import keliver.sqlite3.sqlite3_changes
import keliver.sqlite3.sqlite3_column_count
import keliver.sqlite3.sqlite3_column_text
import keliver.sqlite3.sqlite3_column_type
import keliver.sqlite3.sqlite3_errmsg
import keliver.sqlite3.sqlite3_exec
import keliver.sqlite3.sqlite3_finalize
import keliver.sqlite3.sqlite3_open
import keliver.sqlite3.sqlite3_prepare_v2
import keliver.sqlite3.sqlite3_step
import cnames.structs.sqlite3_stmt

private fun applicationSupport(): String =
  NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String

/** The directory, in Application Support, that holds the guest's database when it is not backed up. */
internal const val NOT_BACKED_UP = "keliver-not-backed-up"

/**
 * Where the guest's database is. A guest may keep a session or a person's data in it, so it is in a
 * directory excluded from backups ([NOT_BACKED_UP]: the whole directory, because SQLite makes its
 * journals beside the database as it runs), or, when the app chose [backUp], in [directory] itself.
 * When it is in the other place (an earlier version of the app put it there, or the app changed the
 * setting) it is moved, its journals first, so an interrupted move is finished at the next start; one
 * that cannot be moved is used where it is, and said so: the guest's data is never left behind. When
 * both places have one, the one for this setting is used and the other is kept as it is (it may hold
 * what the first lacks), which [log] says at each start. The Android host's twin is GuestDatabase.kt.
 */
internal fun guestDatabasePath(
  directory: String,
  fileName: String,
  backUp: Boolean,
  log: (String) -> Unit = { consoleLine("KeliverHost: $it") },
): String {
  val files = NSFileManager.defaultManager
  val excluded = "$directory/$NOT_BACKED_UP"
  files.createDirectoryAtPath(if (backUp) directory else excluded, withIntermediateDirectories = true, attributes = null, error = null)
  if (!backUp && !NSURL.fileURLWithPath(excluded, isDirectory = true).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)) {
    log("the guest's database could not be excluded from backups")
  }
  val here = if (backUp) "$directory/$fileName" else "$excluded/$fileName"
  val other = if (backUp) "$excluded/$fileName" else "$directory/$fileName"
  if (!files.fileExistsAtPath(other)) return here
  if (files.fileExistsAtPath(here)) {
    val (used, kept) = if (backUp) "" to "/$NOT_BACKED_UP" else "/$NOT_BACKED_UP" to ""
    log("two databases of the guest: the one in Application Support$used is used; the other, in Application Support$kept, is kept and not read")
    return here
  }
  val moved = ArrayList<String>()
  // The database last: until it has moved, the next start finds it in the other place and goes on.
  for (suffix in listOf("-journal", "-wal", "-shm", "")) {
    if (!files.fileExistsAtPath(other + suffix)) continue
    // POSIX's rename replaces what is there, as Android's does and NSFileManager's move does not: a journal at the new place is from a
    // move that was interrupted before an earlier version of the app ran again, and the one beside the database is newer.
    if (rename(other + suffix, here + suffix) != 0) {
      moved.forEach { rename(here + it, other + it) }
      log("the guest's database could not be moved: it stays where it was")
      return other
    }
    moved += suffix
  }
  return here
}

class IosSqlHost(
  fileName: String = "portal-app.db",
  backUp: Boolean = BACKUP_GUEST_DATABASE,
  directory: String = applicationSupport(),
) : HostSqlDriver {
  // One connection, one statement at a time: calls are serialized here.
  private val lock = Mutex()
  private val db: CPointer<sqlite3> = open(guestDatabasePath(directory, fileName, backUp))

  override suspend fun execute(sql: String, args: List<String?>): SqlRows =
    withContext(Dispatchers.Default) { lock.withLock { run(sql, args) } }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows =
    withContext(Dispatchers.Default) {
      lock.withLock {
        exec("BEGIN")
        var affected = 0L
        try {
          statements.forEach { affected += run(it.sql, it.args).rowsAffected }
          exec("COMMIT")
        } catch (e: Throwable) {
          runCatching { exec("ROLLBACK") }
          throw e
        }
        SqlRows(rowsAffected = affected)
      }
    }

  private fun run(sql: String, args: List<String?>): SqlRows = memScoped {
    val out = alloc<CPointerVar<sqlite3_stmt>>()
    check(sqlite3_prepare_v2(db, sql, -1, out.ptr, null) == SQLITE_OK) { "sqlite: ${message()} in: $sql" }
    // Empty or comment-only SQL prepares to no statement: nothing to run.
    val stmt = out.value ?: return@memScoped SqlRows()
    try {
      args.forEachIndexed { i, a ->
        if (a == null) sqlite3_bind_null(stmt, i + 1) else sqlite3_bind_text(stmt, i + 1, a, -1, SQLITE_TRANSIENT)
      }
      val rows = mutableListOf<SqlRow>()
      while (true) {
        when (sqlite3_step(stmt)) {
          SQLITE_ROW -> rows += SqlRow(
            (0 until sqlite3_column_count(stmt)).map { c ->
              if (sqlite3_column_type(stmt, c) == SQLITE_NULL) null
              else sqlite3_column_text(stmt, c)?.reinterpret<ByteVar>()?.toKString()
            },
          )
          SQLITE_DONE -> break
          else -> error("sqlite: ${message()} in: $sql")
        }
      }
      val verb = sql.trimStart().take(6).uppercase()
      val affected = if (verb == "INSERT" || verb == "UPDATE" || verb == "DELETE") sqlite3_changes(db).toLong() else 0L
      SqlRows(rows = rows, rowsAffected = affected)
    } finally {
      sqlite3_finalize(stmt)
    }
  }

  private fun exec(sql: String) {
    check(sqlite3_exec(db, sql, null, null, null) == SQLITE_OK) { "sqlite: ${message()} in: $sql" }
  }

  private fun message(): String = sqlite3_errmsg(db)?.toKString() ?: "unknown error"

  private companion object {
    // SQLite copies bound text before sqlite3_bind_text returns.
    val SQLITE_TRANSIENT = (-1L).toCPointer<CFunction<(COpaquePointer?) -> Unit>>()

    fun open(path: String): CPointer<sqlite3> = memScoped {
      val out = alloc<CPointerVar<sqlite3>>()
      check(sqlite3_open(path, out.ptr) == SQLITE_OK) { "sqlite: could not open $path" }
      out.value!!
    }
  }
}
