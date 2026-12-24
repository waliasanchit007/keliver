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
@file:OptIn(ExperimentalSerializationApi::class)

package dev.keliver.portal.sql

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames

/**
 * A field added to a SQL message without a level of its own fails here. An older host drops a field it does not know
 * without saying so, and for SQL that is a statement that did something else than it was written to do. So: a new row, a
 * new capability and host feature, and a guest that asks for it before it sends the field (as the HTTP service does:
 * keliver-capabilities' HostHttpLevelsTest).
 */
class SqlLevelsTest {
  @Test fun everyFieldBelongsToALevel() {
    val levels = mapOf(
      1 to mapOf(
        "SqlStatement" to setOf("sql", "args"),
        "SqlRows" to setOf("rows", "rowsAffected"),
        "SqlRow" to setOf("values"),
      ),
    )
    val now = listOf(SqlStatement.serializer(), SqlRows.serializer(), SqlRow.serializer())
      .associate { it.descriptor.serialName.substringAfterLast('.') to it.descriptor.elementNames.toSet() }
    val pinned = levels.values.flatMap { it.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, fields) -> fields.flatten().toSet() }
    assertEquals(pinned, now)
    assertEquals("HostSqlDriver@${levels.keys.max()}", HOST_SQL_CAPABILITY)
  }
}
