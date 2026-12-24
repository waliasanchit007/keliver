/*
 * Key-value storage for guests (keliver-storage's HostStorage; `keliver.hostStorage@1`, HostFeatures.kt), on the 0.5 line: the
 * Android and iOS hosts ship the same file, copied by the scaffolders.
 *
 * It is one table in the guest's own database (HostSqlDriver), and no store of its own on purpose: what holds for that database
 * holds for it, with nothing more to set. The database is moved or deleted as one file, and whether it is in the phone's backup is
 * one decision for both.
 */
package @@PACKAGE@@

import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.storage.HostStorage
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** [HostStorage] in the table `keliver_storage` of [sql]'s database, made on first use. */
internal class SqlHostStorage(private val sql: HostSqlDriver) : HostStorage {
  private val making = Mutex()
  private var made = false

  override suspend fun get(key: String): String? {
    makeTable()
    return sql.execute("SELECT value FROM keliver_storage WHERE name = ?", listOf(key)).rows.firstOrNull()?.values?.single()
  }

  override suspend fun set(key: String, value: String?) {
    makeTable()
    if (value == null) {
      sql.execute("DELETE FROM keliver_storage WHERE name = ?", listOf(key))
    } else {
      sql.execute("INSERT OR REPLACE INTO keliver_storage (name, value) VALUES (?, ?)", listOf(key, value))
    }
  }

  override suspend fun keys(prefix: String): List<String> {
    makeTable()
    // Filtered here: in SQL's LIKE, `_` and `%` in a key mean something else, and case does not count.
    return sql.execute("SELECT name FROM keliver_storage ORDER BY name", emptyList()).rows
      .mapNotNull { it.values.single() }.filter { it.startsWith(prefix) }
  }

  private suspend fun makeTable() = making.withLock {
    if (!made) {
      sql.execute("CREATE TABLE IF NOT EXISTS keliver_storage (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)", emptyList())
      made = true
    }
  }
}
