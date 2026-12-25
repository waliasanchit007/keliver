package @@PACKAGE@@

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guest's database is kept where Android never backs it up, unless the app chose otherwise, and an earlier one moves there whole. */
class GuestDatabaseTest {
  private val data = Files.createTempDirectory("guest-database").toFile()
  private val notBackedUp = File(data, "no_backup/keliver/portal-app.db")
  private val backedUp = File(data, "databases/portal-app.db")

  @After fun cleanUp() {
    data.deleteRecursively()
  }

  private fun File.with(text: String) = apply {
    parentFile!!.mkdirs()
    writeText(text)
  }

  @Test fun aNewDatabaseIsNotBackedUp() {
    assertEquals(notBackedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false))
    assertTrue("its directory is there for SQLite", notBackedUp.parentFile!!.isDirectory)
  }

  @Test fun theAppMayChooseBackups() {
    assertEquals(backedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = true))
    assertTrue(backedUp.parentFile!!.isDirectory)
  }

  /** An app updated from a host that kept it in the databases directory: nothing is lost, and nothing stays to be backed up. */
  @Test fun anEarlierDatabaseMovesWithItsJournals() {
    backedUp.with("db")
    File(backedUp.path + "-wal").with("wal")
    File(backedUp.path + "-journal").with("journal")
    assertEquals(notBackedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false))
    assertEquals("db", notBackedUp.readText())
    assertEquals("wal", File(notBackedUp.path + "-wal").readText())
    assertEquals("journal", File(notBackedUp.path + "-journal").readText())
    assertEquals(emptyList<String>(), backedUp.parentFile!!.list()!!.toList())
    // And back, when the app changes its mind.
    assertEquals(backedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = true))
    assertEquals("db", backedUp.readText())
    assertFalse(notBackedUp.exists())
  }

  /** The process ended while a journal was copied, before the database moved. */
  @Test fun anInterruptedMoveIsDoneAgain() {
    backedUp.with("db")
    File(backedUp.path + "-wal").with("wal")
    File(notBackedUp.path + "-wal").with("w")
    assertEquals(notBackedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false))
    assertEquals("db" to "wal", notBackedUp.readText() to File(notBackedUp.path + "-wal").readText())
  }

  /** The process ended after the database moved and before the journals at the old place were gone: they hold the guest's data too. */
  @Test fun whatAnInterruptedMoveLeftIsDeleted() {
    notBackedUp.with("db")
    File(notBackedUp.path + "-wal").with("wal")
    File(backedUp.path + "-wal").with("wal")
    assertEquals(notBackedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false))
    assertEquals("db" to "wal", notBackedUp.readText() to File(notBackedUp.path + "-wal").readText())
    assertEquals(emptyList<String>(), backedUp.parentFile!!.list()!!.toList())
  }

  /** The same, and then an earlier version of the app ran and left a journal of its own beside the database. */
  @Test fun aJournalLeftByAnInterruptedMoveDoesNotStopTheNextOne() {
    File(notBackedUp.path + "-journal").with("stale")
    backedUp.with("db")
    File(backedUp.path + "-journal").with("newer")
    assertEquals(notBackedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false))
    assertEquals("db" to "newer", notBackedUp.readText() to File(notBackedUp.path + "-journal").readText())
    assertEquals(emptyList<String>(), backedUp.parentFile!!.list()!!.toList())
  }

  @Test fun aDatabaseThatIsThereIsNeverReplaced() {
    notBackedUp.with("in use")
    backedUp.with("older")
    val said = mutableListOf<String>()
    assertEquals(notBackedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false) { said += it })
    assertEquals("in use" to "older", notBackedUp.readText() to backedUp.readText())
    // Said once, with both places: the older one may hold what someone misses.
    val line = said.single()
    assertTrue(line, "in ${notBackedUp.parent} is used" in line && "in ${backedUp.parent}, is kept" in line)
  }

  @Test fun oneDatabaseSaysNothing() {
    val said = mutableListOf<String>()
    guestDatabaseFile(notBackedUp, backedUp, backUp = false) { said += it }
    notBackedUp.with("db")
    guestDatabaseFile(notBackedUp, backedUp, backUp = false) { said += it }
    assertEquals(emptyList<String>(), said)
  }

  @Test fun aDatabaseThatCannotMoveIsUsedWhereItIs() {
    backedUp.with("db")
    File(backedUp.path + "-journal").with("journal")
    // The new place cannot be made: every rename into it fails.
    File(data, "no_backup").with("a file, not a directory")
    val said = mutableListOf<String>()
    assertEquals(backedUp, guestDatabaseFile(notBackedUp, backedUp, backUp = false) { said += it })
    assertEquals("db" to "journal", backedUp.readText() to File(backedUp.path + "-journal").readText())
    assertEquals(1, said.size)
  }
}
