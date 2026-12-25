@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package @@PACKAGE@@

import dev.keliver.portal.sql.SqlRow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.dataUsingEncoding
import platform.Foundation.stringWithContentsOfFile

/** The guest's database is out of the app's backups unless the app chose otherwise, and an earlier one moves there whole. */
class IosSqlHostTest {
  private val files = NSFileManager.defaultManager
  private val support = NSTemporaryDirectory().trimEnd('/') + "/keliver-sql-${NSUUID().UUIDString}"
  private val running = "$support-running"
  private val excluded = "$support/$NOT_BACKED_UP"

  @AfterTest fun cleanUp() {
    files.removeItemAtPath(support, error = null)
    files.removeItemAtPath(running, error = null)
  }

  private fun isExcludedFromBackup(path: String): Boolean = memScoped {
    val value = alloc<ObjCObjectVar<Any?>>()
    // A new NSURL each time: one keeps the values it has read.
    check(NSURL.fileURLWithPath(path).getResourceValue(value.ptr, forKey = NSURLIsExcludedFromBackupKey, error = null)) { "no $path" }
    (value.value as? NSNumber)?.boolValue == true
  }

  private fun names(directory: String): List<String> = files.contentsOfDirectoryAtPath(directory, error = null).orEmpty().map { "$it" }.sorted()

  private fun IosSqlHost.write(value: String) = runBlocking {
    execute("CREATE TABLE IF NOT EXISTS t(v TEXT)", emptyList())
    execute("INSERT INTO t VALUES (?)", listOf(value))
  }

  private fun IosSqlHost.read(): List<SqlRow> = runBlocking { execute("SELECT v FROM t", emptyList()).rows }

  @Test
  fun theGuestsDatabaseIsNotBackedUp() {
    IosSqlHost(directory = support, backUp = false).write("session")
    assertTrue(isExcludedFromBackup(excluded))
    // Nothing of it, journals included, is anywhere a backup reads.
    assertEquals(listOf(NOT_BACKED_UP), names(support))
    assertTrue("portal-app.db" in names(excluded))
  }

  @Test
  fun theAppMayChooseBackups() {
    IosSqlHost(directory = support, backUp = true).write("session")
    assertEquals(listOf("portal-app.db"), names(support))
    assertFalse(isExcludedFromBackup("$support/portal-app.db"))
  }

  /**
   * An app updated from a host that kept it in Application Support itself, and that was killed with the
   * write still in its write-ahead log. The files are a copy: a connection that is still open in this
   * process would hold the ones that move, which no app update does.
   */
  @Test
  fun anEarlierDatabaseMovesWithWhatItHolds() {
    val earlier = IosSqlHost(directory = running, backUp = true)
    runBlocking { earlier.execute("PRAGMA journal_mode=WAL", emptyList()) }
    earlier.write("kept")
    assertTrue(files.copyItemAtPath(running, toPath = support, error = null))
    assertTrue("portal-app.db-wal" in names(support), names(support).toString())
    assertEquals(listOf(SqlRow(listOf("kept"))), IosSqlHost(directory = support, backUp = false).read())
    assertEquals(listOf(NOT_BACKED_UP), names(support))
  }

  /** A move that was interrupted after the journal, then an earlier version of the app ran and left a journal of its own beside the database. */
  @Test
  fun aJournalLeftByAnInterruptedMoveDoesNotStopTheNextOne() {
    @Suppress("CAST_NEVER_SUCCEEDS")
    fun file(path: String, text: String) =
      assertTrue(files.createFileAtPath(path, contents = (text as NSString).dataUsingEncoding(NSUTF8StringEncoding), attributes = null))
    fun text(path: String) = NSString.stringWithContentsOfFile(path, encoding = NSUTF8StringEncoding, error = null)
    files.createDirectoryAtPath(excluded, withIntermediateDirectories = true, attributes = null, error = null)
    file("$excluded/portal-app.db-journal", "stale")
    file("$support/portal-app.db", "db")
    file("$support/portal-app.db-journal", "newer")
    val said = mutableListOf<String>()
    assertEquals("$excluded/portal-app.db", guestDatabasePath(support, "portal-app.db", backUp = false) { said += it })
    assertEquals("db" to "newer", text("$excluded/portal-app.db") to text("$excluded/portal-app.db-journal"))
    assertEquals(listOf(NOT_BACKED_UP), names(support))
    assertEquals(emptyList<String>(), said)
  }

  @Test
  fun changingTheSettingMovesItBack() {
    IosSqlHost(directory = support, backUp = false).write("kept")
    assertEquals(listOf(SqlRow(listOf("kept"))), IosSqlHost(directory = support, backUp = true).read())
    assertFalse("portal-app.db" in names(excluded))
  }

  @Test
  fun aDatabaseThatIsThereIsNeverReplaced() {
    IosSqlHost(directory = support, backUp = false).write("in use")
    files.copyItemAtPath("$excluded/portal-app.db", toPath = "$support/portal-app.db", error = null)
    IosSqlHost(directory = support, backUp = false).write("and more")
    assertEquals(listOf("in use", "and more"), IosSqlHost(directory = support, backUp = false).read().map { it.values.single() })
    assertTrue(files.fileExistsAtPath("$support/portal-app.db"))
    // Said once, with both places: the older one may hold what someone misses.
    val said = mutableListOf<String>()
    assertEquals("$excluded/portal-app.db", guestDatabasePath(support, "portal-app.db", backUp = false) { said += it })
    val line = said.single()
    assertTrue("Application Support/$NOT_BACKED_UP is used" in line && "in Application Support, is kept" in line, line)
  }

  @Test
  fun oneDatabaseSaysNothing() {
    val said = mutableListOf<String>()
    guestDatabasePath(support, "portal-app.db", backUp = false) { said += it }
    IosSqlHost(directory = support, backUp = false).write("kept")
    guestDatabasePath(support, "portal-app.db", backUp = false) { said += it }
    assertEquals(emptyList<String>(), said)
  }
}
