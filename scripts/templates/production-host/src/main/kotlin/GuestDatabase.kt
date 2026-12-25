package @@PACKAGE@@

import java.io.File

/**
 * Where the guest's SQLite database is. A guest may keep a session or a person's data in it, so it is
 * kept out of backups and device transfers ([notBackedUp]: the app's noBackupFilesDir, which Android
 * never backs up, whatever the app's own backup rules say) unless the app chose otherwise
 * (keliver.backupGuestDatabase=true: [backedUp], the ordinary databases directory). When the database
 * is in the other place (an earlier version of the app put it there, or the app changed the setting) it
 * is moved, its journals first, so an interrupted move is finished at the next start; one that cannot
 * be moved is used where it is, and [log] says so: the guest's data is never left behind. When both
 * places have one, the one for this setting is used and the other is kept as it is (it may hold what
 * the first lacks), which [log] says once, at each start.
 */
internal fun guestDatabaseFile(notBackedUp: File, backedUp: File, backUp: Boolean, log: (String) -> Unit = {}): File {
  val (here, other) = if (backUp) backedUp to notBackedUp else notBackedUp to backedUp
  here.parentFile?.mkdirs()
  if (!other.exists()) return here
  if (here.exists()) {
    log("two databases of the guest: the one in ${here.parent} is used; the other, in ${other.parent}, is kept and not read")
    return here
  }
  val moved = ArrayList<Pair<File, File>>()
  // The database last: until it has moved, the next start finds it in the other place and goes on.
  for (suffix in listOf("-journal", "-wal", "-shm", "")) {
    val from = File(other.path + suffix)
    val to = File(here.path + suffix)
    if (!from.exists()) continue
    if (!from.renameTo(to)) {
      moved.forEach { (was, now) -> now.renameTo(was) }
      log("the guest's database could not be moved to ${here.parent}: it stays in ${other.parent}")
      return other
    }
    moved += from to to
  }
  return here
}
