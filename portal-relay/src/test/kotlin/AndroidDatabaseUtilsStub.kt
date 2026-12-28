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
package android.database

/**
 * How Android 16 (36.1) finds out what kind of statement a text is. Not as SQLite does: it skips every character up to a space, and
 * steps over the character after each star, so it can miss the end of a comment that is all stars. Other API levels have other rules.
 */
internal object DatabaseUtils {
  const val STATEMENT_SELECT = 1
  const val STATEMENT_UPDATE = 2
  const val STATEMENT_ATTACH = 3
  const val STATEMENT_BEGIN = 4
  const val STATEMENT_COMMIT = 5
  const val STATEMENT_ABORT = 6
  const val STATEMENT_PRAGMA = 7
  const val STATEMENT_DDL = 8
  const val STATEMENT_UNPREPARED = 9
  const val STATEMENT_OTHER = 99

  fun getSqlStatementType(sql: String): Int {
    val at = prefixOffset(sql)
    if (at < 0) return STATEMENT_OTHER
    return when (sql.substring(at, minOf(at + 3, sql.length)).uppercase()) {
      "SEL" -> STATEMENT_SELECT
      "INS", "UPD", "REP", "DEL" -> STATEMENT_UPDATE
      "ATT" -> STATEMENT_ATTACH
      "COM", "END" -> STATEMENT_COMMIT
      "ROL" -> if (" TO " in sql.uppercase()) STATEMENT_OTHER else STATEMENT_ABORT
      "BEG" -> STATEMENT_BEGIN
      "PRA" -> STATEMENT_PRAGMA
      "CRE", "DRO", "ALT" -> STATEMENT_DDL
      "ANA", "DET" -> STATEMENT_UNPREPARED
      else -> STATEMENT_OTHER
    }
  }

  /** Where the first word begins, or -1. */
  private fun prefixOffset(s: String): Int {
    val limit = s.length - 2
    if (limit < 0) return -1
    var i = 0
    while (i < limit) {
      val c = s[i]
      if (c <= ' ') {
        i++
      } else if (c == '-') {
        if (s[i + 1] != '-') return i
        i = s.indexOf('\n', i + 2)
        if (i < 0) return -1
        i++
      } else if (c == '/') {
        if (s[i + 1] != '*') return i
        i++
        do {
          i = s.indexOf('*', i + 1)
          if (i < 0) return -1
          i++
        } while (s[i] != '/')
        i++
      } else {
        return i
      }
    }
    return -1
  }
}
