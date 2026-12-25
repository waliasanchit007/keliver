package @@PACKAGE@@

import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException

/**
 * Where the guest's SQLite database is. A guest may keep a session or a person's data in it, so it is
 * kept out of backups and device transfers ([notBackedUp]: the app's noBackupFilesDir, which Android
 * never backs up, whatever the app's own backup rules say) unless the app chose otherwise
 * (keliver.backupGuestDatabase=true: [backedUp], the ordinary databases directory). When the database
 * is in the other place (an earlier version of the app put it there, or the app changed the setting) it
 * is moved ([moveDatabase]); one that cannot be moved is used where it is, and [log] says so: the
 * guest's data is never left behind. When both places have one, the one for this setting is used and
 * the other is kept as it is (it may hold what the first lacks), which [log] says once, at each start.
 * Of several hosts and processes that start at once one moves it, and the others wait for that, not long
 * ([lock], which only a start that finds a database to move takes).
 */
internal fun guestDatabaseFile(
  notBackedUp: File,
  backedUp: File,
  backUp: Boolean,
  disk: MoveDisk = MoveDisk(),
  lock: MoveLock = MoveLock.ofThisProcess(File(notBackedUp.path + ".lock")),
  log: (String) -> Unit = {},
): File {
  val (here, other) = if (backUp) backedUp to notBackedUp else notBackedUp to backedUp
  here.parentFile?.mkdirs()
  if (here.exists()) {
    if (other.exists()) {
      log("two databases of the guest: the one in ${here.parent} is used; the other, in ${other.parent}, is kept and not read")
    } else if (sidecars(other).isNotEmpty()) {
      finishMove(other, here, disk) // What a move that was stopped left, on either side of it.
    }
    return here
  }
  if (!other.exists()) return here
  val moved = lock.moving {
    if (here.exists()) {
      finishMove(other, here, disk) // Moved by the one this start waited for, which may have been killed since.
      true
    } else {
      moveDatabase(other, here, disk, lock)
    }
  }
  if (moved || !lock.keepInPlace { here.exists() }) return here
  log("the guest's database could not be moved to ${here.parent}: it stays in ${other.parent}")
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
 * A process that has the database open at [from] keeps it there: [lock] refuses the rename. One that
 * used it there during the copy and has ended since leaves other journals than were copied, or none: then
 * the copies are of another time too, and the database stays for the next start to move.
 */
private fun moveDatabase(from: File, to: File, disk: MoveDisk, lock: MoveLock): Boolean {
  if (!deleteSidecars(to, disk)) return false
  val moved = try {
    val journals = (SIDECARS - "-shm").map { File(from.path + it) to File(to.path + it) }
    for ((journal, copy) in journals) if (journal.exists()) disk.copy(journal, copy)
    to.parentFile?.let(disk::syncFolder)
    lock.renaming { journals.all { (journal, copy) -> same(journal, copy) } && disk.rename(from, to) }
  } catch (_: IOException) {
    false // A full disk, most likely.
  }
  if (!moved) {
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
private fun finishMove(from: File, to: File, disk: MoveDisk) {
  to.parentFile?.let(disk::syncFolder)
  from.parentFile?.let(disk::syncFolder)
  deleteSidecars(from, disk)
}

/** Whether both files hold the same, or neither is there. */
private fun same(one: File, two: File): Boolean {
  if (one.exists() != two.exists() || one.length() != two.length()) return false
  if (!one.exists()) return true
  return one.inputStream().use { first ->
    DataInputStream(two.inputStream()).use { second ->
      val expected = ByteArray(64 * 1024)
      val found = ByteArray(expected.size)
      while (true) {
        val count = first.read(expected)
        if (count < 0) break
        second.readFully(found, 0, count)
        for (i in 0 until count) if (expected[i] != found[i]) return false
      }
      true
    }
  }
}

private fun sidecars(database: File): List<File> = SIDECARS.map { File(database.path + it) }.filter { it.exists() }

/** False when one is still there. */
private fun deleteSidecars(database: File, disk: MoveDisk): Boolean = sidecars(database).map(disk::delete).all { it }

/**
 * One move at a time, between the app's processes and the hosts of one process, by locks on two bytes of
 * [file], which is empty and stays. The system frees them when a process ends, however it ends.
 * - [MOVING] is held by who moves the database. The others wait for it, up to [WAIT_MILLIS].
 * - [IN_PLACE] is shared by the processes that use the database at the place it should have left (the wait
 *   was too long, the phone is full), for as long as they run, and held alone for a move's rename. So the
 *   database is never moved while one of them has it open, however late the move ends.
 *
 * When there is no lock to be had at all (the file cannot be made, or the file system has no locks),
 * nothing waits and nothing moves: the database is used where it is, and the next start tries again. Such
 * a process cannot tell the others that it uses it: one that starts beside it, and does get the lock, may move it.
 *
 * Android refuses a second lock on a byte within a process as it does between two, but closing a file
 * frees all its locks of the process: so a process opens [file] once ([ofThisProcess]) and leaves it open.
 */
internal class MoveLock(
  private val file: File,
  private val nanos: () -> Long = System::nanoTime,
  private val pause: () -> Unit = { Thread.sleep(PAUSE_MILLIS) },
) : Closeable {
  private val opened: RandomAccessFile? by lazy {
    file.parentFile?.mkdirs()
    try {
      RandomAccessFile(file, "rw")
    } catch (_: IOException) {
      null
    }
  }
  private var inPlace: FileLock? = null

  /** What [move] says, when this start may move the database, or finds it moved; false when it may not. */
  fun moving(move: () -> Boolean): Boolean {
    val held = await { tryLock(MOVING, shared = false) } ?: return false
    return try {
      move()
    } finally {
      release(held)
    }
  }

  /** False, without [rename], when a process uses the database where it is. */
  fun renaming(rename: () -> Boolean): Boolean {
    val held = tryLock(IN_PLACE, shared = false) ?: return false
    return try {
      rename()
    } finally {
      release(held)
    }
  }

  /** Until this process ends no other moves the database. False when it has [moved] after all, just now. */
  fun keepInPlace(moved: () -> Boolean): Boolean {
    await { claim() } // No claim: a rename that takes this long, or no locks at all. What is there now decides.
    if (!moved()) return true
    synchronized(this) {
      inPlace?.let(::release)
      inPlace = null
    }
    return false
  }

  /** The hosts of a process share its claim. */
  @Synchronized private fun claim(): FileLock? = inPlace ?: tryLock(IN_PLACE, shared = true).also { inPlace = it }

  /** Null when someone else has it, in this process or another. */
  private fun tryLock(byte: Long, shared: Boolean): FileLock? = try {
    (opened ?: throw IOException("no $file")).channel.tryLock(byte, 1, shared)
  } catch (_: OverlappingFileLockException) {
    null
  }

  private fun release(lock: FileLock) {
    try {
      lock.release()
    } catch (_: IOException) {
      // The file is closed, and the lock went with it.
    }
  }

  /** Tries until it has a lock, the time is up, or there is none to be had. */
  private fun await(attempt: () -> FileLock?): FileLock? {
    val started = nanos()
    try {
      while (true) {
        attempt()?.let { return it }
        if (nanos() - started >= WAIT_MILLIS * 1_000_000) return null
        pause()
      }
    } catch (_: IOException) {
      return null
    } catch (_: InterruptedException) {
      Thread.currentThread().interrupt()
      return null
    }
  }

  /** What the end of the process does. */
  override fun close() {
    opened?.close()
  }

  companion object {
    private const val MOVING = 0L
    private const val IN_PLACE = 1L

    /** A move copies a journal of a few megabytes at most; a start must not wait longer for one that hangs. */
    const val WAIT_MILLIS = 2_000L
    private const val PAUSE_MILLIS = 10L

    private val ofThisProcess = HashMap<String, MoveLock>()

    fun ofThisProcess(file: File): MoveLock = synchronized(ofThisProcess) { ofThisProcess.getOrPut(file.path) { MoveLock(file) } }
  }
}

/** What a move does to the disk, a call for each step: the tests stop it after each, and fill the disk. */
internal open class MoveDisk {
  open fun delete(file: File): Boolean = file.delete()

  /** The copy is on the disk itself when this returns. */
  open fun copy(from: File, to: File) {
    from.inputStream().use { source ->
      to.outputStream().use {
        source.copyTo(it)
        it.fd.sync()
      }
    }
  }

  open fun rename(from: File, to: File): Boolean = from.renameTo(to)

  /** Puts the names in [folder] on the disk, where the platform can (AndroidSqlHost.kt): java.io cannot open a folder. */
  open fun syncFolder(folder: File) = Unit
}
