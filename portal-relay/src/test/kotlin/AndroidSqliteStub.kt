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
 * Android, a transaction belongs to the thread that began it, and a query runs at the first [SQLiteCursor.moveToNext].
 */
internal class SQLiteDatabase private constructor(private val connection: Connection) {
  private var successful = false
  private var owner: Thread? = null

  fun interface CursorFactory {
    fun newCursor(db: SQLiteDatabase, driver: SQLiteCursorDriver, editTable: String?, query: SQLiteQuery): SQLiteCursor
  }

  fun rawQuery(sql: String, args: Array<String>, signal: CancellationSignal): SQLiteCursor =
    rawQueryWithFactory({ _, driver, table, query -> SQLiteCursor(driver, table, query) }, sql, args, "", signal)

  fun rawQueryWithFactory(factory: CursorFactory, sql: String, args: Array<String>, editTable: String, signal: CancellationSignal): SQLiteCursor {
    check(owner == null || owner == Thread.currentThread()) { "another thread's transaction: Android would wait for it" }
    val query = SQLiteQuery(connection.prepareStatement(sql.trim()), signal)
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
    if (successful) connection.commit() else connection.rollback()
    connection.autoCommit = true
    owner = null
  }

  companion object {
    @Suppress("UNUSED_PARAMETER")
    fun openOrCreateDatabase(file: File, factory: Nothing?) = SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:$file"))
  }
}

internal interface SQLiteCursorDriver

internal class SQLiteQuery(val statement: PreparedStatement, val signal: CancellationSignal) {
  fun bindNull(index: Int) = statement.setNull(index, Types.NULL)

  fun bindString(index: Int, value: String) = statement.setString(index, value)
}

@Suppress("UNUSED_PARAMETER")
internal class SQLiteCursor(driver: SQLiteCursorDriver, editTable: String?, private val query: SQLiteQuery) : Closeable {
  private val statement = query.statement
  private var ran = false
  private var rows: ResultSet? = null

  /** This JDBC driver throws when a statement has none. */
  val columnCount: Int = try {
    statement.metaData.columnCount
  } catch (_: SQLException) {
    0
  }

  fun moveToNext(): Boolean {
    if (!ran) {
      ran = true
      query.signal.whileRunning(statement::cancel) { if (statement.execute()) rows = statement.resultSet }
    }
    return query.signal.whileRunning(statement::cancel) { rows?.next() == true }
  }

  fun isNull(column: Int): Boolean = rows!!.getString(column + 1) == null

  fun getString(column: Int): String = rows!!.getString(column + 1)

  override fun close() = statement.close()
}
