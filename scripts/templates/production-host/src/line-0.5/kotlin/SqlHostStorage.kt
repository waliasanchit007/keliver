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
import dev.keliver.portal.sql.SqlRow
import dev.keliver.storage.HOST_STORAGE_MAX_VALUE_BYTES
import dev.keliver.storage.HostStorage
import kotlin.concurrent.Volatile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** [HostStorage] in the table `keliver_storage` of [sql]'s database, made on first use, and again when the app's own SQL dropped it. */
internal class SqlHostStorage(private val sql: HostSqlDriver) : HostStorage {
  @Volatile private var made = false

  override suspend fun get(key: String): String? =
    inTable("SELECT value FROM keliver_storage WHERE name = ?", key).firstOrNull()?.values?.single()

  override suspend fun set(key: String, value: String?) {
    checkSize("key", key)
    if (value == null) {
      inTable("DELETE FROM keliver_storage WHERE name = ?", key)
    } else {
      checkSize("value", value)
      inTable("INSERT OR REPLACE INTO keliver_storage (name, value) VALUES (?, ?)", key, value)
    }
  }

  // Filtered here: in SQL's LIKE, `_` and `%` in a key mean something else, and case does not count.
  override suspend fun keys(prefix: String): List<String> =
    inTable("SELECT name FROM keliver_storage ORDER BY name").mapNotNull { it.values.single() }.filter { it.startsWith(prefix) }

  private suspend fun inTable(statement: String, vararg args: String): List<SqlRow> {
    if (made) {
      try {
        return sql.execute(statement, args.asList()).rows
      } catch (e: Exception) {
        // The table may be gone. Every statement here can run twice, so any other failure comes again below, and is thrown.
        currentCoroutineContext().ensureActive()
      }
    }
    sql.execute("CREATE TABLE IF NOT EXISTS keliver_storage (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)", emptyList())
    made = true
    return sql.execute(statement, args.asList()).rows
  }

  /** The same limit on both platforms; without it Android keeps a row it can never read (HOST_STORAGE_MAX_VALUE_BYTES). */
  private fun checkSize(what: String, text: String) {
    // A UTF-16 unit is at most three bytes of UTF-8, so a small value is never encoded just to be measured.
    if (text.length * 3L <= HOST_STORAGE_MAX_VALUE_BYTES) return
    val size = text.encodeToByteArray().size
    require(size <= HOST_STORAGE_MAX_VALUE_BYTES) {
      "HostStorage refused: the $what is $size bytes, over the limit of $HOST_STORAGE_MAX_VALUE_BYTES"
    }
  }
}
