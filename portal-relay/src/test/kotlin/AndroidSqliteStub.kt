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
package android.database.sqlite

import android.database.DatabaseUtils
import android.os.CancellationSignal
import java.io.Closeable
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Types

/**
 * What the Android host's AndroidSqlHost.kt, compiled into these tests, takes from Android's SQLite, over a real one. As on
 * Android, a transaction belongs to the thread that began it, a query runs at the first [SQLiteCursor.moveToNext], and a statement
 * is kept by its text: used again, it has the columns it had when it was first prepared, whatever happened to its tables since. Not as
 * on Android: a damaged file stays (Android deletes one it finds damaged, and opens a new one).
 */
internal class SQLiteDatabase private constructor(private val connection: Connection) {
  private val prepared = mutableMapOf<String, PreparedSql>()
  private var successful = false
  private var owner: Thread? = null

  /** Android sets it as this does: SQLite counts it in the database's pages. */
  var maximumSize: Long
    get() = pragma("max_page_count") * pragma("page_size")
    set(bytes) {
      pragma("max_page_count = ${bytes / pragma("page_size")}")
    }

  fun close() = connection.close()

  private fun pragma(text: String): Long = connection.createStatement().use { it.executeQuery("PRAGMA $text").getLong(1) }

  fun interface CursorFactory {
    fun newCursor(db: SQLiteDatabase, driver: SQLiteCursorDriver, editTable: String?, query: SQLiteQuery): SQLiteCursor
  }

  fun rawQuery(sql: String, args: Array<String>, signal: CancellationSignal): SQLiteCursor =
    rawQueryWithFactory({ _, driver, table, query -> SQLiteCursor(driver, table, query) }, sql, args, "", signal)

  fun rawQueryWithFactory(factory: CursorFactory, sql: String, args: Array<String>, editTable: String, signal: CancellationSignal): SQLiteCursor {
    check(owner == null || owner == Thread.currentThread()) { "another thread's transaction: Android would wait for it" }
    var text = sql.trim { it <= ' ' }
    // Android runs what it takes for one of these itself, and SQLite never sees the text.
    when (DatabaseUtils.getSqlStatementType(text)) {
      DatabaseUtils.STATEMENT_BEGIN -> beginTransaction()
      DatabaseUtils.STATEMENT_COMMIT -> setTransactionSuccessful().also { endTransaction() }
      DatabaseUtils.STATEMENT_ABORT -> endTransaction()
      else -> null
    }?.let { text = "DROP TABLE IF EXISTS there_is_none" }
    val query = SQLiteQuery(prepared.getOrPut(text) { PreparedSql(connection.prepareStatement(text)) { prepared -= text } }, signal)
    args.forEachIndexed { i, arg -> query.bindString(i + 1, arg) }
    return factory.newCursor(this, object : SQLiteCursorDriver {}, editTable, query)
  }

  fun beginTransaction() {
    owner = Thread.currentThread()
    successful = false
    connection.autoCommit = false
  }

  fun setTransactionSuccessful() {
    check(owner == Thread.currentThread()) { "no transaction of this thread" }
    successful = true
  }

  fun endTransaction() {
    check(owner == Thread.currentThread()) { "no transaction of this thread" }
    owner = null
    try {
      // Throws when SQLite has undone the transaction itself, as it does when a write in it is interrupted; it is over all the same.
      if (successful) connection.commit() else connection.rollback()
    } finally {
      // After a commit that failed, SQLite still has the transaction open, here as on Android.
      runCatching { connection.autoCommit = true }
    }
  }

  /** Android runs a statement that begins with one of these words as [endTransaction], which needs a transaction it began itself. */
  fun execSQL(sql: String) {
    val type = DatabaseUtils.getSqlStatementType(sql.trim { it <= ' ' })
    check(type !in DatabaseUtils.STATEMENT_BEGIN..DatabaseUtils.STATEMENT_ABORT) { "no transaction of this thread" }
    connection.createStatement().use { it.execute(sql) }
  }

  companion object {
    @Suppress("UNUSED_PARAMETER")
    fun openOrCreateDatabase(file: File, factory: Nothing?) = SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:$file"))
  }
}

internal interface SQLiteCursorDriver

internal class PreparedSql(val statement: PreparedStatement, private val onForget: () -> Unit) {
  fun forget() {
    statement.close()
    onForget()
  }

  /** This JDBC driver throws when a statement has none. */
  val columnCount: Int = try {
    statement.metaData.columnCount
  } catch (_: SQLException) {
    0
  }
}

internal class SQLiteQuery(val prepared: PreparedSql, val signal: CancellationSignal) {
  fun bindNull(index: Int) = prepared.statement.setNull(index, Types.NULL)

  fun bindString(index: Int, value: String) = prepared.statement.setString(index, value)
}

@Suppress("UNUSED_PARAMETER")
internal class SQLiteCursor(driver: SQLiteCursorDriver, editTable: String?, private val query: SQLiteQuery) : Closeable {
  private val statement = query.prepared.statement
  private var ran = false
  private var atEnd = false
  private var rows: ResultSet? = null
  val columnCount: Int = query.prepared.columnCount

  fun moveToNext(): Boolean {
    if (!ran) {
      ran = true
      query.signal.whileRunning(statement::cancel) { if (statement.execute()) rows = statement.resultSet }
    }
    return query.signal.whileRunning(statement::cancel) { rows?.next() == true }.also { atEnd = !it }
  }

  fun isNull(column: Int): Boolean = rows!!.getString(column + 1) == null

  fun getString(column: Int): String = rows!!.getString(column + 1)

  /** Kept for the next use when it returned rows, to the last one. This JDBC driver would leave the others running, so they are forgotten. */
  override fun close() {
    if (!atEnd || columnCount == 0) return query.prepared.forget()
    rows?.close()
    statement.clearParameters()
  }
}
