package @@PACKAGE@@

import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A held app's statements to the guests' database (GatedHostSqlDriver.kt), its key-value storage's among them. */
class GatedHostSqlDriverTest {
  private val ran = mutableListOf<String>()
  private val database = object : HostSqlDriver {
    override suspend fun execute(sql: String, args: List<String?>): SqlRows {
      ran += sql
      return SqlRows()
    }

    override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows {
      statements.forEach { ran += it.sql }
      return SqlRows()
    }
  }
  private val fence = LoadFence(held = true, post = { it() })
  private val sql = GatedHostSqlDriver(database, fence.calls)

  @Test
  fun theyRunOnceTheAppShows() = runBlocking {
    val one = async(start = CoroutineStart.UNDISPATCHED) { sql.execute("INSERT", emptyList()) }
    val batch = async(start = CoroutineStart.UNDISPATCHED) { sql.executeBatch(listOf(SqlStatement("CREATE"))) }
    assertFalse(one.isCompleted || batch.isCompleted)
    assertEquals(emptyList<String>(), ran)
    fence.goLive()
    one.await()
    batch.await()
    assertEquals(setOf("INSERT", "CREATE"), ran.toSet())
  }

  @Test
  fun aDroppedAppsNeverRun() = runBlocking {
    val one = async(start = CoroutineStart.UNDISPATCHED) { runCatching { sql.execute("INSERT", emptyList()) } }
    val batch = async(start = CoroutineStart.UNDISPATCHED) { runCatching { sql.executeBatch(listOf(SqlStatement("CREATE"))) } }
    val stored = async(start = CoroutineStart.UNDISPATCHED) { runCatching { SqlHostStorage(sql).set("name", "value") } }
    fence.drop()
    listOf(one, batch, stored).forEach { assertTrue(it.await().isFailure) }
    assertTrue(DROPPED_CALL in one.await().exceptionOrNull()?.message.orEmpty())
    assertEquals(emptyList<String>(), ran)
  }
}
