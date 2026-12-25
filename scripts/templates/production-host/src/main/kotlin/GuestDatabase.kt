package @@PACKAGE@@

import java.io.File
import java.io.IOException

/**
 * Where the guest's SQLite database is. A guest may keep a session or a person's data in it, so it is
 * kept out of backups and device transfers ([notBackedUp]: the app's noBackupFilesDir, which Android
 * never backs up, whatever the app's own backup rules say) unless the app chose otherwise
 * (keliver.backupGuestDatabase=true: [backedUp], the ordinary databases directory). When the database
 * is in the other place (an earlier version of the app put it there, or the app changed the setting) it
 * is moved ([moveDatabase]); one that cannot be moved is used where it is, and [log] says so: the
 * guest's data is never left behind. When both places have one, the one for this setting is used and
 * the other is kept as it is (it may hold what the first lacks), which [log] says once, at each start.
 */
internal fun guestDatabaseFile(
  notBackedUp: File,
  backedUp: File,
  backUp: Boolean,
  disk: MoveDisk = MoveDisk(),
  log: (String) -> Unit = {},
): File {
  val (here, other) = if (backUp) backedUp to notBackedUp else notBackedUp to backedUp
  here.parentFile?.mkdirs()
  if (here.exists()) {
    if (other.exists()) {
      log("two databases of the guest: the one in ${here.parent} is used; the other, in ${other.parent}, is kept and not read")
    } else {
      deleteSidecars(other, disk) // What a move that was stopped left, on either side of it.
    }
    return here
  }
  if (!other.exists() || moveDatabase(other, here, disk)) return here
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
 */
private fun moveDatabase(from: File, to: File, disk: MoveDisk): Boolean {
  if (!deleteSidecars(to, disk)) return false
  val moved = try {
    for (suffix in SIDECARS - "-shm") {
      val sidecar = File(from.path + suffix)
      if (sidecar.exists()) disk.copy(sidecar, File(to.path + suffix))
    }
    to.parentFile?.let(disk::syncFolder)
    disk.rename(from, to)
  } catch (_: IOException) {
    false // A full disk, most likely.
  }
  if (!moved) {
    deleteSidecars(to, disk)
    return false
  }
  // The rename is on the disk before the old journals go: a phone that loses its power must not find only the second.
  to.parentFile?.let(disk::syncFolder)
  from.parentFile?.let(disk::syncFolder)
  deleteSidecars(from, disk)
  return true
}

/** False when one is still there. */
private fun deleteSidecars(database: File, disk: MoveDisk): Boolean =
  SIDECARS.map { File(database.path + it) }.filter { it.exists() }.map(disk::delete).all { it }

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
