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
import hosttemplate.failureForLog
import hosttemplate.reasonForLog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A release host's log names a guest's exception, never what it says: its text can quote what the guest was handling. */
class HostFailureLogTest {
  /** An API reply changed shape: the parser's error quotes the person's data. */
  @Test
  fun aParserErrorsTextStaysOutOfAReleaseLog() {
    val e = runCatching { Json.parseToJsonElement("""{"phone":"+91 98765 43210", oops}""") }.exceptionOrNull()!!
    assertTrue("98765" in e.message!!, "the premise: ${e.message}")
    assertTrue(e is SerializationException)
    assertEquals(e::class.simpleName, failureForLog(e, debugBuild = false))
    assertEquals(e.message, failureForLog(e, debugBuild = true))
    assertEquals("", reasonForLog(e.message, debugBuild = false))
    assertEquals(" (${e.message})", reasonForLog(e.message, debugBuild = true))
    assertEquals("NumberFormatException", failureForLog(runCatching { Json.parseToJsonElement("""{"a":"Asha"}""").jsonObject["a"]!!.jsonPrimitive.int }.exceptionOrNull()!!, false))
  }

  /**
   * Both hosts' log lines for a guest's (or a callback's) exception go through it. The hosts themselves
   * compile only in a scaffolded app, so this reads their source: no log call may take an exception, or
   * its message, except the lines about the host's own work (the lookup, the report's POST, the live
   * stream of a debug build), whose exceptions no guest and no callback can make.
   */
  @Test
  fun noHostLogLineCarriesAGuestExceptionsText() {
    val own = listOf("bundle lookup", "bundle index:", "report not sent", "live updates:", "refusing to load:")
    val repo = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "scripts/templates").isDirectory }
    val hosts = listOf("production-host/src/main/kotlin/KeliverHost.kt", "ios-host/src/iosMain/kotlin/MainViewController.kt")
    // A message, a reason in the text, or the exception itself as Log's third argument (its stack prints every message).
    val logged = Regex("""\b(Log\.[a-z]+|log|consoleLine)\(.*(\.message\b|\(\${'$'}reason\))|\bLog\.[a-z]+\(TAG, .*, (e|it|exception)\)""")
    for (path in hosts) {
      val lines = File(repo, "scripts/templates/$path").readLines()
      val bad = lines.filter { line -> logged.containsMatchIn(line) && own.none { it in line } && "if (BuildConfig.DEBUG) Log" !in line }
      assertEquals(emptyList(), bad, path)
      assertEquals(2, lines.count { "logFailure(\"" in it || "log(\"codeLoadFailed: \${failureForLog" in it || "log(\"uncaughtException: \${failureForLog" in it }, path)
    }
  }
}
