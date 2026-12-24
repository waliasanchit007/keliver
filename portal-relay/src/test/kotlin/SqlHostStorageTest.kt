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
package hosthttptemplate

import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRow
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement
import dev.keliver.storage.HOST_STORAGE_MAX_VALUE_BYTES
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

/** The 0.5 hosts' HostStorage (scripts/templates/production-host/src/line-0.5/kotlin/SqlHostStorage.kt), over a real SQLite. */
class SqlHostStorageTest {
  private val database = DriverManager.getConnection("jdbc:sqlite::memory:")

  /** The guest's database, as both hosts serve it: every value a string. */
  private val sql = object : HostSqlDriver {
    override suspend fun execute(sql: String, args: List<String?>): SqlRows = database.prepareStatement(sql).use { statement ->
      args.forEachIndexed { index, arg -> statement.setString(index + 1, arg) }
      if (!statement.execute()) return SqlRows(rowsAffected = statement.updateCount.toLong())
      val result = statement.resultSet
      val rows = buildList {
        while (result.next()) add(SqlRow(List(result.metaData.columnCount) { result.getString(it + 1) }))
      }
      SqlRows(rows)
    }

    override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows = error("not used")
  }

  @AfterTest fun close() = database.close()

  @Test fun aValueIsKeptReplacedAndRemoved() = runBlocking {
    val storage = SqlHostStorage(sql)
    assertNull(storage.get("name"))
    storage.set("name", "Zoë 'O''Neil' 😀")
    assertEquals("Zoë 'O''Neil' 😀", storage.get("name"))
    storage.set("name", "")
    assertEquals("", storage.get("name"))
    storage.set("name", null)
    assertNull(storage.get("name"))
    storage.set("never set", null)
    assertEquals(emptyList(), storage.keys(""))
  }

  @Test fun aNewStorageOverTheSameDatabaseReadsWhatWasKept() = runBlocking {
    SqlHostStorage(sql).set("draft", "hello")
    assertEquals("hello", SqlHostStorage(sql).get("draft"))
  }

  @Test fun keysByPrefixTakeTheLettersAsTheyAre() = runBlocking {
    val storage = SqlHostStorage(sql)
    for (key in listOf("draft_2", "draft_1", "draftX3", "Draft_4", "other")) storage.set(key, "x")
    assertEquals(listOf("draft_1", "draft_2"), storage.keys("draft_"))
    assertEquals(5, storage.keys("").size)
  }

  @Test fun aValueOverTheLimitIsRefusedAndTheOldOneStays() = runBlocking {
    val storage = SqlHostStorage(sql)
    // Two bytes each in UTF-8.
    val largest = "é".repeat(HOST_STORAGE_MAX_VALUE_BYTES / 2)
    storage.set("draft", largest)
    assertEquals(largest, storage.get("draft"))
    val refused = assertFailsWith<IllegalArgumentException> { storage.set("draft", largest + "x") }
    assertEquals("HostStorage refused: the value is 1048577 bytes, over the limit of 1048576", refused.message)
    assertEquals(largest, storage.get("draft"))
    val key = assertFailsWith<IllegalArgumentException> { storage.set(largest + "x", "x") }
    assertEquals("HostStorage refused: the key is 1048577 bytes, over the limit of 1048576", key.message)
  }

  @Test fun aTableTheAppsSqlDroppedIsMadeAgain() = runBlocking {
    val storage = SqlHostStorage(sql)
    storage.set("name", "a")
    sql.execute("DROP TABLE keliver_storage", emptyList())
    assertNull(storage.get("name"))
    sql.execute("DROP TABLE keliver_storage", emptyList())
    storage.set("name", "b")
    assertEquals(listOf("name"), storage.keys(""))
    assertEquals("b", storage.get("name"))
  }

  @Test fun aDatabaseThatFailsStillFails() {
    val storage = SqlHostStorage(sql)
    runBlocking { storage.set("name", "a") }
    database.close()
    assertFailsWith<SQLException> { runBlocking { storage.get("name") } }
  }
}
