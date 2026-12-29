/*
 * The iOS side of Keliver's data-layer wire (HostSqlDriver): ONE dumb SQLite
 * executor, the twin of the Android host's AndroidSqlHost. The guest owns the
 * schema, queries and migrations (they ship OTA in the bundle); this class
 * never knows what tables exist. It serves that one database: a statement that
 * reaches past it is refused, and one that runs too long or returns too much is ended (GuestSql.kt). The database lives in Application Support,
 * so the guest's data survives a restart, in a directory kept out of iCloud and
 * computer backups unless HostConfig.kt's BACKUP_GUEST_DATABASE says otherwise.
 */
@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRow
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import kotlin.concurrent.Volatile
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
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileProtectionComplete
import platform.Foundation.NSFileProtectionCompleteUnlessOpen
import platform.Foundation.NSFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSFileProtectionKey
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.posix.F_FULLFSYNC
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.fcntl
import platform.posix.fsync
import platform.posix.open as openFile
import platform.posix.rename as renameFile
import keliver.sqlite3.SQLITE_DONE
import keliver.sqlite3.SQLITE_LIMIT_ATTACHED
import keliver.sqlite3.SQLITE_LIMIT_LENGTH
import keliver.sqlite3.SQLITE_NULL
import keliver.sqlite3.SQLITE_OK
import keliver.sqlite3.SQLITE_ROW
import cnames.structs.sqlite3
import keliver.sqlite3.sqlite3_bind_null
import keliver.sqlite3.sqlite3_bind_text
import keliver.sqlite3.sqlite3_changes
import keliver.sqlite3.sqlite3_close
import keliver.sqlite3.sqlite3_column_bytes
import keliver.sqlite3.sqlite3_column_count
import keliver.sqlite3.sqlite3_column_text
import keliver.sqlite3.sqlite3_column_type
import keliver.sqlite3.sqlite3_errmsg
import keliver.sqlite3.sqlite3_exec
import keliver.sqlite3.sqlite3_finalize
import keliver.sqlite3.sqlite3_interrupt
import keliver.sqlite3.sqlite3_limit
import keliver.sqlite3.sqlite3_open
import keliver.sqlite3.sqlite3_prepare_v2
import keliver.sqlite3.sqlite3_step
import cnames.structs.sqlite3_stmt

private fun applicationSupport(): String =
  NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String

private fun cachesDirectory(): String =
  NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String

/**
 * The data protection class of what the host keeps: the guest's database, Zipline's cache and the saved frames.
 * Until the first unlock after a restart they cannot be read; afterwards they can, also while the phone is locked.
 * [protectFiles] never lowers a class, so an app with the entitlement com.apple.developer.default-data-protection
 * keeps the stronger one.
 */
internal val FILE_PROTECTION: String? = NSFileProtectionCompleteUntilFirstUserAuthentication

/** Whether this line's Zipline cache is in Application Support ([protectZiplineCache]). */
internal const val ZIPLINE_CACHE_IN_APPLICATION_SUPPORT = false

private fun strength(protection: Any?): Int = when (protection) {
  NSFileProtectionComplete -> 3
  NSFileProtectionCompleteUnlessOpen -> 2
  NSFileProtectionCompleteUntilFirstUserAuthentication -> 1
  else -> 0
}

/**
 * Gives [path], and what is in it when it is a folder, at least [protection]. A file made in a folder later takes the
 * folder's class. One that cannot be changed is left, and said so.
 */
internal fun protectFiles(
  path: String,
  protection: String? = FILE_PROTECTION,
  log: (String) -> Unit = { consoleLine("KeliverHost: $it") },
  /** The class a file has now (a test gives its own: the simulator reports none). */
  read: (String) -> Any? = { NSFileManager.defaultManager.attributesOfItemAtPath(it, error = null)?.get(NSFileProtectionKey) },
  /** Gives a file the class; false when it could not. */
  write: (String, String?) -> Boolean = { each, p ->
    NSFileManager.defaultManager.setAttributes(mapOf<Any?, Any?>(NSFileProtectionKey to p), ofItemAtPath = each, error = null)
  },
) {
  val files = NSFileManager.defaultManager
  if (!files.fileExistsAtPath(path)) return
  val below = files.subpathsAtPath(path).orEmpty().map { "$path/$it" }
  val failed = (listOf(path) + below).count { each -> strength(read(each)) < strength(protection) && !write(each, protection) }
  if (failed > 0) log("the file protection of $failed file(s) under ${path.substringAfterLast('/')} could not be set")
}

/**
 * Zipline's cache for [name]: in Application Support, or, with the 0.4 line's library, in Caches. The library makes its
 * folder at the first load, so with [make] it is made here before that, but never while an earlier one in Caches waits
 * to be moved: the library moves that one only to a folder that is not there, and the class moves with it.
 */
internal fun protectZiplineCache(
  name: String,
  support: String = applicationSupport(),
  caches: String = cachesDirectory(),
  make: Boolean = ZIPLINE_CACHE_IN_APPLICATION_SUPPORT,
  protect: (String) -> Unit = { protectFiles(it) },
) {
  val files = NSFileManager.defaultManager
  val kept = "$support/$name"
  val earlier = "$caches/$name"
  if (make && !files.fileExistsAtPath(earlier)) {
    files.createDirectoryAtPath(kept, withIntermediateDirectories = true, attributes = null, error = null)
  }
  protect(kept)
  protect(earlier)
}

/** The directory, in Application Support, that holds the guest's database when it is not backed up. */
internal const val NOT_BACKED_UP = "keliver-not-backed-up"

/**
 * Where the guest's database is. A guest may keep a session or a person's data in it, so it is in a
 * directory excluded from backups ([NOT_BACKED_UP]: the whole directory, because SQLite makes its
 * journals beside the database as it runs), or, when the app chose [backUp], in [directory] itself.
 * When it is in the other place (an earlier version of the app put it there, or the app changed the
 * setting) it is moved ([moveDatabase]); one that cannot be moved is used where it is, and said so: the
 * guest's data is never left behind. When both places have one, the one for this setting is used and
 * the other is kept as it is (it may hold what the first lacks), which [log] says at each start. The
 * Android host's twin is GuestDatabase.kt.
 */
internal fun guestDatabasePath(
  directory: String,
  fileName: String,
  backUp: Boolean,
  disk: MoveDisk = MoveDisk(),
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
  if (files.fileExistsAtPath(here)) {
    if (files.fileExistsAtPath(other)) {
      val (used, kept) = if (backUp) "" to "/$NOT_BACKED_UP" else "/$NOT_BACKED_UP" to ""
      log("two databases of the guest: the one in Application Support$used is used; the other, in Application Support$kept, is kept and not read")
    } else if (sidecars(other).isNotEmpty()) {
      finishMove(other, here, disk) // What a move that was stopped left, on either side of it.
    }
    return here
  }
  if (!files.fileExistsAtPath(other) || moveDatabase(other, here, disk)) return here
  log("the guest's database could not be moved: it stays where it was")
  return other
}

/**
 * The files SQLite keeps beside a database, by its name. After a kill the `-journal` or the `-wal` is a
 * part of the data: the database without it is half-written, or lacks its last commits. The `-shm` is an
 * index of the `-wal`, which SQLite makes again from it, so it is never carried over.
 */
private val SIDECARS = listOf("-journal", "-wal", "-shm")

/**
 * Moves the database at [from] to [to], where there is none; false when it could not, and it is whole at
 * [from]. The app may be killed after any step, and any version of it may start next, with either
 * setting. So the database is always beside its own journals: they are copied, not moved, and the ones
 * at [from] go only once the database has. Until its rename, what is at [to] is a leftover, and the next
 * move begins by deleting it: SQLite would roll the database back, or forward, by a journal of another time.
 */
private fun moveDatabase(from: String, to: String, disk: MoveDisk): Boolean {
  if (!deleteSidecars(to, disk)) return false
  val copied = (SIDECARS - "-shm").all { !NSFileManager.defaultManager.fileExistsAtPath(from + it) || disk.copy(from + it, to + it) }
  if (copied) disk.syncFolder(to.substringBeforeLast('/'))
  if (!copied || !disk.rename(from, to)) {
    deleteSidecars(to, disk)
    return false
  }
  finishMove(from, to, disk)
  return true
}

/**
 * Deletes the old journals, once the database is at [to]. Its rename is put on the disk before they go,
 * whether this start did it or one that was stopped before it could: a phone that loses its power must
 * not find only the second.
 */
private fun finishMove(from: String, to: String, disk: MoveDisk) {
  disk.syncFolder(to.substringBeforeLast('/'))
  disk.syncFolder(from.substringBeforeLast('/'))
  deleteSidecars(from, disk)
}

/**
 * Both places a database can be ([guestDatabasePath]), with its journals. The folder that is not backed up is the host's,
 * so all of it, and its new files take the class; beside the app's own files, the database and its journals alone (a new
 * journal there takes the app's default class).
 */
internal fun protectGuestDatabase(directory: String, fileName: String, protect: (String) -> Unit = { protectFiles(it) }) {
  protect("$directory/$NOT_BACKED_UP")
  (listOf("") + SIDECARS).forEach { protect("$directory/$fileName$it") }
}

private fun sidecars(database: String): List<String> =
  SIDECARS.map { database + it }.filter { NSFileManager.defaultManager.fileExistsAtPath(it) }

/** False when one is still there. */
private fun deleteSidecars(database: String, disk: MoveDisk): Boolean = sidecars(database).map(disk::delete).all { it }

/** What a move does to the disk, a call for each step: the tests stop it after each, and fill the disk. */
internal open class MoveDisk {
  open fun delete(path: String): Boolean = NSFileManager.defaultManager.removeItemAtPath(path, error = null)

  /** The copy is on the disk itself when this says true. */
  open fun copy(from: String, to: String): Boolean = NSFileManager.defaultManager.copyItemAtPath(from, toPath = to, error = null) && sync(to)

  open fun rename(from: String, to: String): Boolean = renameFile(from, to) == 0

  /** Puts the names in the folder at [path] on the disk. */
  open fun syncFolder(path: String) {
    sync(path)
  }

  private fun sync(path: String): Boolean {
    val opened = openFile(path, O_RDONLY)
    if (opened < 0) return false
    // On iOS fsync ends at the drive's own cache; F_FULLFSYNC empties that too, where the file system has it.
    val synced = fcntl(opened, F_FULLFSYNC) != -1 || fsync(opened) == 0
    close(opened)
    return synced
  }
}

class IosSqlHost(
  private val fileName: String = "portal-app.db",
  private val backUp: Boolean = BACKUP_GUEST_DATABASE,
  private val directory: String = applicationSupport(),
) : HostSqlDriver {
  // One connection, one statement at a time: calls are serialized here.
  private val lock = Mutex()
  private val endable = EndableStatements()

  /** Null while it could not be opened ([ready]). */
  @Volatile private var db: CPointer<sqlite3>? = null

  /** Whether [db] has its size limit: no statement of the guest runs without it. After the constructor, in [lock]. */
  @Volatile private var limited = false

  init {
    // Here, so that the first statement need not wait for it. What fails must neither end the app nor stop the load.
    runCatching { ready() }.onFailure { consoleLine("KeliverHost: the guest's database could not be opened: its statements fail until it can be (${it::class.simpleName})") }
  }

  override suspend fun execute(sql: String, args: List<String?>): SqlRows =
    withContext(Dispatchers.Default) {
      checkGuestSql(sql)
      lock.withLock {
        endable.run(guestSqlReads(sql), ::interrupt) {
          ready()
          run(sql, args)
        }
      }
    }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows =
    withContext(Dispatchers.Default) {
      statements.forEach { checkGuestSql(it.sql) } // All of them, before any of them runs.
      lock.withLock {
        var begun = false
        try {
          endable.run(reads = false, ::interrupt) {
            ready()
            exec("BEGIN")
            begun = true
            var affected = 0L
            statements.forEach { affected += run(it.sql, it.args).rowsAffected }
            exec("COMMIT")
            SqlRows(rowsAffected = affected)
          }
        } catch (e: Throwable) {
          // Here nothing interrupts it. A batch that was committed all the same has nothing to undo.
          if (begun) runCatching { exec("ROLLBACK") }
          throw e
        }
      }
    }

  /** Ends the statement that runs, from another thread. */
  private fun interrupt() {
    db?.let { sqlite3_interrupt(it) }
  }

  /** Opens the database and sets its size limit when that has yet to work: until then each statement fails here, and the next tries again. */
  private fun ready() {
    if (limited) return
    if (db == null) {
      val path = guestDatabasePath(directory, fileName, backUp)
      protectGuestDatabase(directory, fileName) // The folder first: a new database and its journals take its class.
      db = open(path)
      protectGuestDatabase(directory, fileName)
    }
    run("SELECT count(*) FROM sqlite_master", emptyList()) // Reads the file: before that its page size is a guess, and a damaged file goes unseen.
    try {
      val pageBytes = run("PRAGMA page_size", emptyList()).rows.single().values.single()!!.toLong()
      run("PRAGMA max_page_count = ${MAX_DATABASE_BYTES / pageBytes}", emptyList())
    } catch (e: Exception) {
      throw IllegalStateException("HostSqlDriver refused: the database's size limit could not be set: ${e.message}", e)
    }
    limited = true
  }

  private fun run(sql: String, args: List<String?>): SqlRows = memScoped {
    val out = alloc<CPointerVar<sqlite3_stmt>>()
    check(sqlite3_prepare_v2(db, sql, -1, out.ptr, null) == SQLITE_OK) { "sqlite: ${message()} in: $sql" }
    // Empty or comment-only SQL prepares to no statement: nothing to run.
    val stmt = out.value ?: return@memScoped SqlRows()
    try {
      args.forEachIndexed { i, a ->
        val bound = if (a == null) sqlite3_bind_null(stmt, i + 1) else sqlite3_bind_text(stmt, i + 1, a, -1, SQLITE_TRANSIENT)
        // Past SQLITE_LIMIT_LENGTH, say. Left out, it would be NULL in the guest's table.
        check(bound == SQLITE_OK) { "sqlite: argument ${i + 1} of ${args.size}: ${message()} in: $sql" }
      }
      val size = ResultSize()
      val rows = mutableListOf<SqlRow>()
      while (true) {
        when (sqlite3_step(stmt)) {
          SQLITE_ROW -> {
            size.addRow()
            rows += SqlRow(
              (0 until sqlite3_column_count(stmt)).map { c ->
                // The text first, then its length: SQLite's own order for the two.
                val text = if (sqlite3_column_type(stmt, c) == SQLITE_NULL) null else sqlite3_column_text(stmt, c)
                if (text != null) size.checkFits(sqlite3_column_bytes(stmt, c))
                text?.reinterpret<ByteVar>()?.toKString().also { size.addValue(it?.length ?: 0) }
              },
            )
          }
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
      if (sqlite3_open(path, out.ptr) != SQLITE_OK) {
        sqlite3_close(out.value) // SQLite makes one all the same.
        error("sqlite: could not open $path")
      }
      // SQLite's own limit, beside checkGuestSql: no other database file on this connection.
      sqlite3_limit(out.value, SQLITE_LIMIT_ATTACHED, 0)
      // One value is built whole inside SQLite before ResultSize sees it: at most 64 MiB, not SQLite's own billion bytes.
      sqlite3_limit(out.value, SQLITE_LIMIT_LENGTH, 64 * 1024 * 1024)
      out.value!!
    }
  }
}
