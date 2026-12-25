/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package hosttemplate

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The Android host's move of the guest's database (scripts/templates/production-host/src/main/kotlin/GuestDatabase.kt), stopped after
 * every step, on real files that a killed app left: a hot `-journal`, or an unfinished `-wal`. Whatever starts next, the data is the
 * last commit's. Its twin for iOS is in the host's IosSqlHostTest.kt.
 */
class GuestDatabaseMoveTest {
  private val root = Files.createTempDirectory("guest-database-move").toFile()
  private var made = 0

  @AfterTest fun cleanUp() {
    root.deleteRecursively()
  }

  private fun newFolder() = File(root, "${made++}").apply { mkdirs() }

  private fun <T> File.sql(act: Connection.() -> T): T = DriverManager.getConnection("jdbc:sqlite:$path").use { it.act() }

  private fun Connection.run(vararg statements: String) = createStatement().use { for (sql in statements) it.execute(sql) }

  private fun Connection.strings(sql: String): List<String> = createStatement().use { statement ->
    val rows = statement.executeQuery(sql)
    buildList { while (rows.next()) add(rows.getString(1)) }
  }

  /** What the database at this file holds: each word of its rows with their number, and whether SQLite finds the file whole. */
  private fun File.holds(): List<String> = sql { strings("SELECT v || ' ' || count(*) FROM t GROUP BY v") + strings("PRAGMA integrity_check") }

  private fun lastCommit(word: String) = listOf("$word $ROWS", "ok")

  /** The files, by suffix, of an app that committed [word] in every row and was killed in its next transaction, a part of it written. */
  private fun killed(journalMode: String, word: String): Map<String, ByteArray> {
    val database = File(newFolder(), "app.db")
    return database.sql {
      run(
        "PRAGMA journal_mode=$journalMode",
        "PRAGMA wal_autocheckpoint=0",
        "CREATE TABLE t(id INTEGER PRIMARY KEY, v TEXT, pad TEXT)",
        "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < $ROWS) INSERT INTO t SELECT i, 'before', hex(zeroblob(400)) FROM n",
        "PRAGMA wal_checkpoint(TRUNCATE)",
        "UPDATE t SET v = '$word'",
        // Too small a cache for the transaction: SQLite writes a part of it out before the commit, which never comes.
        "PRAGMA cache_size=5",
        "BEGIN",
        "UPDATE t SET v = 'never committed'",
      )
      SUFFIXES.filter { File(database.path + it).exists() }.associateWith { File(database.path + it).readBytes() }
    }
  }

  private fun Map<String, ByteArray>.writeTo(database: File) {
    database.parentFile.mkdirs()
    for ((suffix, bytes) in this) File(database.path + suffix).writeBytes(bytes)
  }

  private val left = mapOf("a hot journal" to killed("DELETE", COMMITTED), "an unfinished WAL" to killed("WAL", COMMITTED))

  /** Of an earlier move that was stopped, when the data was another: each would change the database it is put beside. */
  private val leftovers = (killed("WAL", "stale") + killed("DELETE", "stale")) - ""

  private class Killed : Error("the app was killed here")

  /** The app is killed once [steps] are done; with [inCopy], half-way through the copy that comes next. */
  private class KillingDisk(private val steps: Int, private val inCopy: Boolean = false) : MoveDisk() {
    val done = mutableListOf<String>()

    private fun <T> step(name: String, act: () -> T): T {
      if (done.size == steps) throw Killed()
      return act().also { done += name }
    }

    private fun name(file: File) = "${file.parentFile.name}/${file.name}"

    override fun delete(file: File) = step("delete ${name(file)}") { super.delete(file) }
    override fun copy(from: File, to: File) {
      if (inCopy && done.size == steps) copyHalf(from, to)
      step("copy ${name(from)}") { super.copy(from, to) }
    }
    override fun rename(from: File, to: File) = step("rename ${name(from)}") { super.rename(from, to) }
    override fun syncFolder(folder: File) = step("sync ${folder.name}") { super.syncFolder(folder) }
  }

  /** The two places, with a killed app's database in one and leftovers in the other. [backUp] is the setting the move is for. */
  private inner class Install(files: Map<String, ByteArray>, val backUp: Boolean) {
    private val folder = newFolder()
    val notBackedUp = File(folder, "no_backup/app.db")
    val backedUp = File(folder, "databases/app.db")
    val from = if (backUp) notBackedUp else backedUp
    val to = if (backUp) backedUp else notBackedUp
    val said: MutableList<String> = Collections.synchronizedList(mutableListOf())

    init {
      files.writeTo(from)
      leftovers.writeTo(to)
    }

    /** One start of the app: its process ends with it, and frees its locks. */
    fun start(backUp: Boolean = this.backUp, disk: MoveDisk = MoveDisk()) = newLock().use { start(it, disk, backUp) }

    fun start(lock: MoveLock, disk: MoveDisk = MoveDisk(), backUp: Boolean = this.backUp) =
      guestDatabaseFile(notBackedUp, backedUp, backUp, disk, lock) { said += it }

    /** Of another process. It never runs out of time by itself: [nanos] is what it reads as the time. */
    fun newLock(nanos: () -> Long = { 0 }, pause: () -> Unit = { Thread.sleep(1) }) = MoveLock(File(notBackedUp.path + ".lock"), nanos, pause)

    fun sidecars(database: File) = SUFFIXES.filter { it != "" && File(database.path + it).exists() }
  }

  /** Every step of the move, by name. */
  private fun steps(files: Map<String, ByteArray>, backUp: Boolean): List<String> =
    KillingDisk(Int.MAX_VALUE).also { Install(files, backUp).start(disk = it) }.done

  /** Each kind of database in [left], moved each way and stopped at each place: [check] starts what comes next. The number of stops. */
  private fun stoppedEverywhere(check: Install.(where: String) -> Unit): Int {
    var stops = 0
    for ((kind, files) in left) {
      for (backUp in listOf(false, true)) {
        val steps = steps(files, backUp)
        val places = (0..steps.size).map { it to false } + steps.indices.filter { steps[it].startsWith("copy") }.map { it to true }
        for ((step, inCopy) in places) {
          val install = Install(files, backUp)
          val disk = KillingDisk(step, inCopy)
          val thrown = runCatching { install.start(disk = disk) }.exceptionOrNull()
          assertEquals(step < steps.size, thrown is Killed, "$thrown")
          install.check("$kind, backUp=$backUp, killed after ${disk.done}${if (inCopy) " and in the next copy" else ""}")
          stops++
        }
      }
    }
    return stops
  }

  /** What the tests below rest on: without the file beside it a database is not the last commit's, nor with a leftover there instead. */
  @Test fun aKilledAppsDatabaseNeedsTheFileBesideIt() {
    for ((kind, files) in left) {
      val whole = File(newFolder(), "app.db").also { files.writeTo(it) }
      assertEquals(lastCommit(COMMITTED), whole.holds(), kind)
      val alone = File(newFolder(), "app.db").also { files.filterKeys { suffix -> suffix == "" }.writeTo(it) }
      assertNotEquals(lastCommit(COMMITTED), runCatching { alone.holds() }.getOrDefault(emptyList()), kind)
      val mixed = File(newFolder(), "app.db").also { (files.filterKeys { suffix -> suffix == "" } + leftovers).writeTo(it) }
      assertNotEquals(lastCommit(COMMITTED), runCatching { mixed.holds() }.getOrDefault(emptyList()), kind)
    }
  }

  @Test fun theOldPlaceIsWholeUntilTheDatabaseHasMoved() {
    val clear = listOf("delete no_backup/app.db-journal", "delete no_backup/app.db-wal", "delete no_backup/app.db-shm")
    fun moved(vararg sidecars: String) = listOf("sync no_backup", "rename databases/app.db", "sync no_backup", "sync databases") +
      sidecars.map { "delete databases/app.db$it" }
    assertEquals(clear + "copy databases/app.db-journal" + moved("-journal"), steps(left.getValue("a hot journal"), backUp = false))
    assertEquals(clear + "copy databases/app.db-wal" + moved("-wal", "-shm"), steps(left.getValue("an unfinished WAL"), backUp = false))
  }

  /** The start after one that was killed between the rename and its sync: the rename may still not be on the disk. */
  @Test fun theNextStartSyncsTheFoldersBeforeItDeletesOldJournals() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      val untilRename = steps(files, backUp = false).indexOf("rename databases/app.db") + 1
      assertTrue(runCatching { install.start(disk = KillingDisk(untilRename)) }.exceptionOrNull() is Killed, kind)
      val next = KillingDisk(Int.MAX_VALUE).also { install.start(disk = it) }.done
      assertEquals(listOf("sync no_backup", "sync databases"), next.take(2), kind)
      assertTrue(next.size > 2 && next.drop(2).all { it.startsWith("delete databases/") }, "$kind: $next")
      // Nothing is left to delete: nothing to sync.
      assertEquals(emptyList(), KillingDisk(Int.MAX_VALUE).also { install.start(disk = it) }.done, kind)
    }
  }

  /** The same version of the app, or one with the other setting: both find the last commit, and what they commit is found after them. */
  @Test fun theNextStartFindsTheLastCommit() {
    for (flipped in listOf(false, true)) {
      val stops = stoppedEverywhere { where ->
        val setting = backUp != flipped
        val used = start(setting)
        assertEquals(if (setting) backedUp else notBackedUp, used, where)
        assertEquals(lastCommit(COMMITTED), used.holds(), "$where, then flipped=$flipped")
        used.sql { run("UPDATE t SET v = 'later'") }
        assertEquals(lastCommit("later"), start(setting).holds(), where)
        assertEquals(lastCommit("later"), start(!setting).holds(), where)
        assertEquals(emptyList(), sidecars(used), "$where: left where no database is")
        assertEquals(emptyList(), said, where)
      }
      assertEquals(STOPS, stops)
    }
  }

  /** Killed at every start, each time a step further, until one gets through. */
  @Test fun manyInterruptedMovesInARow() {
    for ((kind, files) in left) {
      for (flips in listOf(false, true)) {
        val install = Install(files, backUp = false)
        for (step in 0..12) {
          val thrown = runCatching { install.start(backUp = flips && step % 2 == 1, disk = KillingDisk(step)) }.exceptionOrNull()
          if (thrown != null && thrown !is Killed) throw thrown
        }
        assertEquals(lastCommit(COMMITTED), install.start().holds(), "$kind, flips=$flips")
        assertEquals(emptyList(), install.said)
      }
    }
  }

  /**
   * An older version of the app, with a 0.4 host, which knows only the databases directory. Until the database has moved it finds it
   * whole, and what it commits is carried over by the next version, even when it is killed in its turn. Once the database has moved it
   * starts with an empty one, as after a move that was not stopped, and the newer version still has the data.
   */
  @Test fun anOlderVersionOfTheApp() {
    var before = 0
    stoppedEverywhere { where ->
      if (backUp) return@stoppedEverywhere
      if (backedUp.exists()) {
        before++
        assertEquals(lastCommit(COMMITTED), backedUp.holds(), where)
        for (suffix in SUFFIXES) File(backedUp.path + suffix).delete()
        killed(if ("WAL" in where) "WAL" else "DELETE", "older").writeTo(backedUp)
        assertEquals(lastCommit("older"), start().holds(), where)
        assertEquals(emptyList(), said, where)
      } else {
        assertEquals(listOf("0"), backedUp.sql { strings("SELECT count(*) FROM sqlite_master") }, where)
        backedUp.sql { run("CREATE TABLE t(v TEXT)", "INSERT INTO t VALUES ('of the older one')") }
        assertEquals(listOf("of the older one 1", "ok"), backedUp.holds(), where)
        assertEquals(lastCommit(COMMITTED), start().holds(), where)
        assertEquals(1, said.size, "two databases are said: $said")
      }
    }
    // Three deletes, the copy and the folder's sync come before the rename: 0 to 5 of them done, or killed in the copy, for each kind.
    assertEquals(2 * 7, before)
  }

  /** A full disk, or a system that refuses a step: the database is used where it is, what was copied is gone, and it is said once. */
  @Test fun aMoveThatFailsLeavesTheDatabaseWhereItWas() {
    val refusals = mapOf(
      "full" to object : MoveDisk() {
        override fun copy(from: File, to: File) {
          copyHalf(from, to)
          throw IOException("No space left on device")
        }
      },
      "no rename" to object : MoveDisk() {
        override fun rename(from: File, to: File) = false
      },
    )
    for ((kind, files) in left) {
      for (backUp in listOf(false, true)) {
        for ((why, disk) in refusals) {
          val where = "$kind, backUp=$backUp, $why"
          val install = Install(files, backUp)
          assertEquals(install.from, install.start(disk = disk), where)
          assertEquals(emptyList(), install.sidecars(install.to), where)
          assertTrue("could not be moved" in install.said.single(), "$where: ${install.said}")
          assertEquals(lastCommit(COMMITTED), install.from.holds(), where)
          // And when there is room again, it moves.
          assertEquals(install.to, install.start(), where)
          assertEquals(lastCommit(COMMITTED), install.to.holds(), where)
          assertEquals(1, install.said.size, where)
        }
      }
    }
  }

  /** A leftover that stays would be read as the database's own: the database does not go beside it. */
  @Test fun aLeftoverThatCannotBeDeletedStopsTheMove() {
    val disk = object : MoveDisk() {
      override fun delete(file: File) = !file.path.endsWith("-wal") && super.delete(file)
    }
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      assertEquals(install.from, install.start(disk = disk), kind)
      assertEquals(lastCommit(COMMITTED), install.from.holds(), kind)
      assertEquals(1, install.said.size, kind)
    }
  }

  // Hosts and processes that start at the same moment. The waiting ones read a time the test sets, so none of these depends on how fast it runs.

  /** Stops at the first sync, with the journals copied and the rename still to come, until [goOn]. */
  private class StoppingDisk : MoveDisk() {
    val copied = CountDownLatch(1)
    val goOn = CountDownLatch(1)
    val renames = AtomicInteger()

    override fun syncFolder(folder: File) {
      copied.countDown()
      goOn.await()
    }

    override fun rename(from: File, to: File): Boolean {
      renames.incrementAndGet()
      return super.rename(from, to)
    }
  }

  /** The second host of a process finds the first one in the middle of the move: it waits, and both use the new place. */
  @Test fun aSecondHostWaitsForTheFirstOnesMove() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      val disk = StoppingDisk()
      var waits = 0
      install.newLock(
        pause = {
          waits++
          disk.goOn.countDown()
          Thread.sleep(1)
        },
      ).use { lock ->
        val first = CompletableFuture.supplyAsync { install.start(lock, disk) }
        disk.copied.await()
        assertEquals(install.to, install.start(lock, disk), kind)
        assertEquals(install.to, first.get(), kind)
      }
      assertTrue(waits > 0, kind)
      assertEquals(1, disk.renames.get(), kind)
      assertEquals(lastCommit(COMMITTED), install.to.holds(), kind)
      assertEquals(emptyList(), install.sidecars(install.from), kind)
      assertEquals(emptyList(), install.said, kind)
    }
  }

  /**
   * The first host's move takes longer than the second waits: the second uses the database where it is, and the move, however late it
   * goes on, leaves it there. The next start of the app moves it, with what was written.
   */
  @Test fun aHostThatWaitedTooLongKeepsTheDatabaseInPlace() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      val disk = StoppingDisk()
      val time = AtomicLong()
      install.newLock(time::get, pause = { time.addAndGet(500_000_000) }).use { lock ->
        val first = CompletableFuture.supplyAsync { install.start(lock, disk) }
        disk.copied.await()
        assertEquals(install.from, install.start(lock), kind)
        assertEquals(MoveLock.WAIT_MILLIS * 1_000_000, time.get(), "$kind: how long it waited")
        assertEquals(lastCommit(COMMITTED), install.from.holds(), kind)
        install.from.sql { run("UPDATE t SET v = 'later'") }
        disk.goOn.countDown()
        assertEquals(install.from, first.get(), kind)
        assertEquals(0, disk.renames.get(), kind)
        assertEquals(install.from, install.start(lock), "$kind: a third host, with the database still in use")
      }
      assertEquals(lastCommit("later"), install.from.holds(), kind)
      assertEquals(emptyList(), install.sidecars(install.to), kind)
      assertEquals(3, install.said.size, "$kind: ${install.said}")
      assertEquals(install.to, install.start(), kind)
      assertEquals(lastCommit("later"), install.to.holds(), kind)
    }
  }

  @Test fun twoHostsStartAtTheSameMoment() {
    repeat(RACES) { race ->
      val (kind, files) = left.entries.elementAt(race % left.size)
      val install = Install(files, backUp = false)
      val together = CyclicBarrier(2)
      install.newLock().use { lock ->
        val hosts = List(2) {
          CompletableFuture.supplyAsync {
            together.await()
            install.start(lock)
          }
        }
        for (host in hosts) assertEquals(install.to, host.get(), "$kind, race $race")
      }
      assertEquals(lastCommit(COMMITTED), install.to.holds(), "$kind, race $race")
      assertEquals(emptyList(), install.sidecars(install.from), "$kind, race $race")
      assertEquals(emptyList(), install.said, "$kind, race $race")
    }
  }

  /** A real second process, [GuestDatabaseStart]. */
  private class OtherProcess(mode: String) : Closeable {
    private val process = ProcessBuilder(
      File(System.getProperty("java.home"), "bin/java").path,
      "-cp",
      System.getProperty("java.class.path"),
      GuestDatabaseStart::class.java.name,
      mode,
    ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val output = process.inputStream.bufferedReader()

    fun say(line: String) {
      process.outputStream.write("$line\n".toByteArray())
      process.outputStream.flush()
    }

    fun start(install: Install) = say(install.notBackedUp.parentFile.parentFile.path)

    fun heard(): String? = output.readLine()

    override fun close() {
      process.destroyForcibly().waitFor()
    }
  }

  @Test fun aSecondProcessWaitsForTheFirstOnesMove() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      OtherProcess(GuestDatabaseStart.STOP).use { other ->
        other.start(install)
        assertEquals(GuestDatabaseStart.COPIED, other.heard(), kind)
        var waits = 0
        val lock = install.newLock(
          pause = {
            if (waits++ == 0) other.say("go on")
            Thread.sleep(1)
          },
        )
        lock.use { assertEquals(install.to, install.start(it), kind) }
        assertTrue(waits > 0, kind)
        assertEquals("no_backup", other.heard(), kind)
      }
      assertEquals(lastCommit(COMMITTED), install.to.holds(), kind)
      assertEquals(emptyList(), install.sidecars(install.from), kind)
      assertEquals(emptyList(), install.said, kind)
    }
  }

  /** The system frees a killed process's locks: the one that waits does the move itself. */
  @Test fun aProcessKilledInItsMoveHoldsNobodyUp() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      OtherProcess(GuestDatabaseStart.STOP).use { other ->
        other.start(install)
        assertEquals(GuestDatabaseStart.COPIED, other.heard(), kind)
        install.newLock(pause = other::close).use { assertEquals(install.to, install.start(it), kind) }
      }
      assertEquals(lastCommit(COMMITTED), install.to.holds(), kind)
      assertEquals(emptyList(), install.said, kind)
    }
  }

  @Test fun aProcessThatWaitedTooLongKeepsTheDatabaseInPlace() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      val time = AtomicLong()
      OtherProcess(GuestDatabaseStart.STOP).use { other ->
        other.start(install)
        assertEquals(GuestDatabaseStart.COPIED, other.heard(), kind)
        install.newLock(time::get, pause = { time.addAndGet(500_000_000) }).use { lock ->
          assertEquals(install.from, install.start(lock), kind)
          install.from.sql { run("UPDATE t SET v = 'later'") }
          other.say("go on")
          assertEquals("databases", other.heard(), "$kind: the other's rename is refused")
        }
        assertEquals(lastCommit("later"), install.from.holds(), kind)
        // This process has ended; the other still uses the database where it is, and no wait would change that.
        assertEquals(install.from, install.newLock(pause = { error("it waited") }).use { install.start(it) }, kind)
      }
      assertEquals(install.to, install.start(), kind)
      assertEquals(lastCommit("later"), install.to.holds(), kind)
    }
  }

  /**
   * One process copies the journals and stops for long (Android freezes an app in the background); another waits, uses the database where
   * it is, and has ended when the first goes on. The copies are of an earlier time: beside the database as it is now they would damage it.
   */
  @Test fun aDatabaseUsedDuringTheMoveDoesNotGoBesideTheOldCopies() {
    for ((kind, files) in left) {
      for (killedToo in listOf(false, true)) {
        val where = "$kind, killedToo=$killedToo"
        val install = Install(files, backUp = false)
        val disk = object : MoveDisk() {
          var used = false

          override fun syncFolder(folder: File) {
            if (used) return
            used = true
            val time = AtomicLong()
            install.newLock(time::get, pause = { time.addAndGet(500_000_000) }).use { assertEquals(install.from, install.start(it), where) }
            assertEquals(lastCommit(COMMITTED), install.from.holds(), where)
            if (killedToo) {
              for (suffix in SUFFIXES) File(install.from.path + suffix).delete()
              killed(if ("WAL" in kind) "WAL" else "DELETE", "later").writeTo(install.from)
            } else {
              install.from.sql { run("UPDATE t SET v = 'later'") }
            }
          }
        }
        assertEquals(install.from, install.start(disk = disk), where)
        assertEquals(emptyList(), install.sidecars(install.to), where)
        assertEquals(install.to, install.start(), where)
        assertEquals(lastCommit("later"), install.to.holds(), where)
      }
    }
  }

  @Test fun twoProcessesStartAtTheSameMoment() {
    OtherProcess("").use { other ->
      repeat(RACES) { race ->
        val (kind, files) = left.entries.elementAt(race % left.size)
        val install = Install(files, backUp = false)
        other.start(install)
        assertEquals(install.to, install.start(), "$kind, race $race")
        assertEquals("no_backup", other.heard(), "$kind, race $race")
        assertEquals(lastCommit(COMMITTED), install.to.holds(), "$kind, race $race")
        assertEquals(emptyList(), install.sidecars(install.from), "$kind, race $race")
        assertEquals(emptyList(), install.said, "$kind, race $race")
      }
    }
  }

  /** The lock's file cannot be made: nothing waits, nothing moves, and the next start that can lock moves the database. */
  @Test fun withoutALockTheDatabaseStaysWhereItIs() {
    for ((kind, files) in left) {
      val install = Install(files, backUp = false)
      val aFolder = newFolder()
      val disk = KillingDisk(0) // It would be killed at the first thing it does to the disk.
      MoveLock(aFolder, nanos = { 0 }, pause = { error("it waited") }).use { assertEquals(install.from, install.start(it, disk), kind) }
      assertTrue("could not be moved" in install.said.single(), kind)
      assertEquals(lastCommit(COMMITTED), install.from.holds(), kind)
      assertEquals(install.to, install.start(), kind)
      assertEquals(lastCommit(COMMITTED), install.to.holds(), kind)
    }
  }

  private companion object {
    const val RACES = 40
    const val ROWS = 200
    const val COMMITTED = "committed"
    val SUFFIXES = listOf("", "-journal", "-wal", "-shm")

    /** Each way: a journal's move has 9 steps (0 to 9 done, and killed in the copy), a WAL's 10 (its -shm goes too). */
    const val STOPS = 2 * (11 + 12)

    fun copyHalf(from: File, to: File) = to.writeBytes(from.readBytes().let { it.copyOf(it.size / 2) })
  }
}

/**
 * Another process of the app. Each line it reads is the folder of an install, where it starts a host; it answers with the folder of the
 * database that host uses, and goes on running. With [STOP] it says [COPIED] once, in a move, with the journals copied and the rename
 * still to come, and waits for a line.
 */
internal object GuestDatabaseStart {
  const val STOP = "stop"
  const val COPIED = "copied"

  @JvmStatic fun main(args: Array<String>) {
    var stops = args[0] == STOP
    val disk = object : MoveDisk() {
      override fun syncFolder(folder: File) {
        if (!stops) return
        stops = false
        println(COPIED)
        readln()
      }
    }
    while (true) {
      val folder = File(readlnOrNull() ?: return)
      val notBackedUp = File(folder, "no_backup/app.db")
      val lock = MoveLock(File(notBackedUp.path + ".lock"), nanos = { 0 }, pause = { Thread.sleep(1) })
      val used = guestDatabaseFile(notBackedUp, File(folder, "databases/app.db"), backUp = false, disk, lock)
      println(used.parentFile.name)
    }
  }
}
