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

import android.content.Context
import dev.keliver.portal.sql.SqlStatement
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The Android host's executor of the guest's SQL (AndroidSqlHost.kt) over a real SQLite, beside a second
 * database file of the app. Its twin for iOS is in the host's IosSqlHostTest.kt.
 */
class AndroidSqlHostTest {
  private val root = Files.createTempDirectory("android-sql-host").toFile()
  private val other = File(root, "other.db").also { file ->
    DriverManager.getConnection("jdbc:sqlite:$file").use { database ->
      database.createStatement().use { it.execute("CREATE TABLE theirs(v TEXT)") }
    }
  }
  private val host = AndroidSqlHost(Context(root))

  @AfterTest fun cleanUp() {
    root.deleteRecursively()
  }

  private suspend fun first(sql: String) = host.execute(sql, emptyList()).rows.map { it.values.first() }

  @Test fun theAppsOtherDatabasesAreNotOpened(): Unit = runBlocking {
    val copy = File(root, "copy.db")
    for (sql in listOf("ATTACH DATABASE '$other' AS other", " ;/* */ attach '$other' as other", "VACUUM INTO '$copy'", "DETACH DATABASE other")) {
      val refused = assertFailsWith<IllegalArgumentException>(sql) { host.execute(sql, emptyList()) }
      assertTrue(refused.message!!.startsWith("HostSqlDriver refused: "), refused.message)
    }
    assertEquals(listOf<String?>("main"), first("SELECT name FROM pragma_database_list"))
    assertFalse(copy.exists())
  }

  @Test fun aBatchWithOneRefusedStatementRunsNothing(): Unit = runBlocking {
    host.execute("CREATE TABLE t(v TEXT)", emptyList())
    assertFailsWith<IllegalArgumentException> {
      host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES ('x')", emptyList()), SqlStatement("ATTACH '$other' AS other", emptyList())))
    }
    assertEquals(listOf<String?>("0"), first("SELECT count(*) FROM t"))
    // No transaction is left open: the next batch runs.
    host.executeBatch(listOf(SqlStatement("INSERT INTO t VALUES (?)", listOf("y"))))
    assertEquals(listOf<String?>("y"), first("SELECT v FROM t"))
  }
}
