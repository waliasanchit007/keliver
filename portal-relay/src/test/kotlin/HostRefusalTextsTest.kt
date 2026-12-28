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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * How the messages begin with which a host refuses, or ends, a guest's storage and SQL calls (docs/COMPATIBILITY_RULES.md, "The
 * protocol"). A published bundle can only tell them from a database that failed by this text, so each is written out here on purpose.
 * What the guest gets of it is HostRefusalInGuestTest's (keliver-treehouse-host).
 */
class HostRefusalTextsTest {
  private val templates = File("../scripts/templates")
  private val rules by lazy { File("../docs/COMPATIBILITY_RULES.md").readText() }

  /** ALL the messages in the host's source at [path] that name a service begin with one of [prefixes], and the page has each. */
  private fun begins(path: String, vararg prefixes: String) {
    val found = Regex(""""(Host[A-Za-z]+ [^":${'$'}]*:) """).findAll(File(templates, path).readText()).map { it.groupValues[1] }.toSet()
    assertEquals(prefixes.toSet(), found, "$path: published bundles know a refusal by these (docs/COMPATIBILITY_RULES.md, \"The protocol\")")
    for (prefix in prefixes) assertTrue("`$prefix`" in rules, "docs/COMPATIBILITY_RULES.md does not name `$prefix`")
  }

  @Test fun storageRefuses() = begins("production-host/src/line-0.5/kotlin/SqlHostStorage.kt", "HostStorage refused:")

  @Test fun sqlRefusesAndEndsStatementsOnBothPlatforms() {
    for (path in listOf("production-host/src/main/kotlin/GuestSql.kt", "ios-host/src/commonMain/kotlin/GuestSql.kt")) {
      begins(path, "HostSqlDriver refused:", "HostSqlDriver ended the statement:")
    }
    begins("production-host/src/main/kotlin/AndroidSqlHost.kt", "HostSqlDriver refused:")
  }

  @Test fun aRefusedStatementSaysSo() {
    val refused = assertFailsWith<IllegalArgumentException> { checkGuestSql("ATTACH DATABASE 'other.db' AS other") }
    assertTrue(refused.message!!.startsWith("HostSqlDriver refused: "), refused.message)
  }

  @Test fun aResultThatIsTooLargeSaysSo() {
    val refused = assertFailsWith<IllegalArgumentException> { ResultSize(most = 1).addValue(2) }
    assertTrue(refused.message!!.startsWith("HostSqlDriver refused: "), refused.message)
  }

  @Test fun aStatementThatWasEndedSaysSo(): Unit = runBlocking {
    val interrupted = java.util.concurrent.CountDownLatch(1)
    val ended = assertFailsWith<IllegalStateException> {
      EndableStatements(readMillis = 1, lookMillis = 1).run(reads = true, interrupt = interrupted::countDown) {
        interrupted.await()
        error("interrupted")
      }
    }
    assertTrue(ended.message!!.startsWith("HostSqlDriver ended the statement: "), ended.message)
  }
}
