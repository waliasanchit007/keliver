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

import java.io.Closeable
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

/** What the Android host's AndroidSqlHost.kt, compiled into these tests, takes from Android's SQLite, over a real one. */
internal class SQLiteDatabase private constructor(private val connection: Connection) {
  private var successful = false

  fun rawQuery(sql: String, args: Array<String>): Cursor {
    val statement = connection.prepareStatement(sql.trim())
    args.forEachIndexed { i, arg -> statement.setString(i + 1, arg) }
    return Cursor(statement, statement.executeQuery())
  }

  fun compileStatement(sql: String) = SQLiteStatement(connection.prepareStatement(sql.trim()))

  fun beginTransaction() {
    successful = false
    connection.autoCommit = false
  }

  fun setTransactionSuccessful() {
    successful = true
  }

  fun endTransaction() {
    if (successful) connection.commit() else connection.rollback()
    connection.autoCommit = true
  }

  companion object {
    @Suppress("UNUSED_PARAMETER")
    fun openOrCreateDatabase(file: File, factory: Nothing?) = SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:$file"))
  }
}

internal class Cursor(private val statement: PreparedStatement, private val rows: ResultSet) : Closeable {
  val columnCount: Int get() = rows.metaData.columnCount

  fun moveToNext(): Boolean = rows.next()

  fun isNull(column: Int): Boolean = rows.getString(column + 1) == null

  fun getString(column: Int): String = rows.getString(column + 1)

  override fun close() = statement.close()
}

internal class SQLiteStatement(private val statement: PreparedStatement) : Closeable {
  fun bindNull(index: Int) = statement.setNull(index, Types.NULL)

  fun bindString(index: Int, value: String) = statement.setString(index, value)

  fun executeInsert(): Long = statement.executeUpdate().toLong()

  fun executeUpdateDelete(): Int = statement.executeUpdate()

  fun execute() {
    statement.execute()
  }

  override fun close() = statement.close()
}
