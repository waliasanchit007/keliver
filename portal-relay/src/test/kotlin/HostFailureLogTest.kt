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
import hosttemplate.answerForLog
import hosttemplate.failureForLog
import hosttemplate.guestFailureForLog
import hosttemplate.jsonDepthProblem
import hosttemplate.loadFailureForLog
import hosttemplate.reasonForLog
import hosttemplate.refusalForLog
import hosttemplate.rollbackProblem
import hosttemplate.tooLarge
import hosttemplate.urlsForLog
import java.io.File
import java.io.IOException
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
    assertEquals(" (other)", reasonForLog(e.message, debugBuild = false))
    assertEquals(" (${e.message})", reasonForLog(e.message, debugBuild = true))
    assertEquals("NumberFormatException", failureForLog(runCatching { Json.parseToJsonElement("""{"a":"Asha"}""").jsonObject["a"]!!.jsonPrimitive.int }.exceptionOrNull()!!, false))
  }

  /** A class name in a release build is obfuscated, so the line for an ended guest has the report's word too, never the text. */
  @Test
  fun aReleaseLogSaysWhyAGuestEnded() {
    val ended = mapOf(
      "the screen's code did not answer for 10 s, and was ended" to "no-answer",
      "the screen's code needed more memory than its limit of 256 MiB" to "memory-limit",
      "Unexpected JSON token at \$.phone: +91 98765 43210" to "screen-failed",
      "a timeout the guest names itself" to "screen-failed",
    )
    for ((text, word) in ended) {
      assertEquals("IllegalStateException, $word", guestFailureForLog(IllegalStateException(text), debugBuild = false))
      assertEquals(text, guestFailureForLog(IllegalStateException(text), debugBuild = true))
    }
    assertEquals("IllegalStateException, screen-failed", guestFailureForLog(IllegalStateException(), debugBuild = false))
  }

  /** Why a bundle was refused is in a release log as the category a report sends, never as the text. */
  @Test
  fun aReleaseLogNamesWhyABundleWasRefused() {
    val url = "https://cdn.example/bundles/v4/main.zipline"
    val refusals = mapOf(
      tooLarge(url, 1) to "too-large",
      "manifest sha256 mismatch: $url is ab, the index says cd" to "sha256-mismatch",
      rollbackProblem(1, 2)!! to "below-floor",
      jsonDepthProblem("[".repeat(100))!! to "malformed",
      "failed to fetch $url: HTTP 500" to "other",
      "" to "other",
    )
    for ((text, category) in refusals) {
      assertEquals(category, refusalForLog(text, debugBuild = false))
      assertEquals(text, refusalForLog(text, debugBuild = true))
      assertEquals("IOException, $category", loadFailureForLog(IOException(text), debugBuild = false))
      assertEquals(text, loadFailureForLog(IOException(text), debugBuild = true))
    }
    assertEquals("", reasonForLog(null, debugBuild = false))
    assertEquals("", answerForLog(" (", """{"user":"Asha"}""", debugBuild = false, after = ")"))
    assertEquals(""" ({"user":"Asha"})""", answerForLog(" (", """{"user":"Asha"}""", debugBuild = true, after = ")"))
  }

  /** The lines the hosts' logs have; whatever else one says, a URL in it is not in a release build's. */
  @Test
  fun noUrlIsInAReleaseLog() {
    val lines = mapOf(
      "loading https://cdn.example/b/v4/manifest.zipline.json (index sequence 4, channel stable); rollback floor 3" to
        "loading <url> (index sequence 4, channel stable); rollback floor 3",
      "(last loaded from https://cdn.example/v3/manifest.zipline.json); rollback floor 3" to "(last loaded from <url>); rollback floor 3",
      "the bundle server 'http://10.0.0.2:8077/a?token=b' is not" to "the bundle server '<url>' is not",
      "no bundles/index.json at http://me:secret@host:8077/; asking bundles/latest" to "no bundles/index.json at <url>; asking bundles/latest",
      "https://a.example/(1)/x https://b.example" to "<url> <url>",
      "update applied: sequence 4" to "update applied: sequence 4",
    )
    for ((line, release) in lines) {
      assertEquals(release, urlsForLog(line, debugBuild = false))
      assertEquals(line, urlsForLog(line, debugBuild = true))
    }
  }

  /**
   * Both hosts' own log lines go through [urlsForLog], and none prints what the bundle server sent, or
   * a refusal's text, but through the helpers above. Their source, as below.
   */
  @Test
  fun noHostLogLineCarriesAUrlOrAnAnswer() {
    val gates = listOf(
      "  private fun line(text: String) = urlsForLog(text, BuildConfig.DEBUG)",
      "private fun log(message: String) = consoleLine(\"\$TAG: \${urlsForLog(message, debugBinary)}\")",
    )
    // Android's own Log is called by the gate alone: four lines through it, and a debug build's stack.
    val androidLog = Regex("""^import android\.util\.Log\b|\bandroid\.util\.Log\.""")
    val gated = Regex("""android\.util\.Log\.[a-z]\(tag, line\(text\)\)|if \(BuildConfig\.DEBUG\) android\.util\.Log\.e""")
    for ((path, lines) in hosts()) {
      assertEquals(1, lines.count { it in gates }, path)
      assertEquals(emptyList(), lines.filter { androidLog.containsMatchIn(it) && !gated.containsMatchIn(it) }, path)
      val answer = Regex("""\b(Log\.[a-z]+|log)\(.*(\${'$'}body|\bbody\b|\${'$'}path|\.manifestPath|\${'$'}problem)""")
      assertEquals(emptyList(), lines.filter { answer.containsMatchIn(it) && "answerForLog(" !in it }, path)
    }
  }

  private val templates: File =
    File(generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "scripts/templates").isDirectory }, "scripts/templates")

  /** Each host's source, by path: it compiles only in a scaffolded app. */
  private fun hosts(): Map<String, List<String>> =
    listOf("production-host/src/main/kotlin/KeliverHost.kt", "ios-host/src/iosMain/kotlin/MainViewController.kt")
      .associateWith { File(templates, it).readLines() }

  /**
   * The same for every other file a host is built from, the 0.5 line's edits and a Benchmark build's timing included: a thrown
   * exception's own text reaches a log line through [failureForLog] or [loadFailureForLog], or in a debug build only. The one
   * exception to it is HostHttp's `HostHttpFailed`, whose words are the host's own and name no path, value or server.
   */
  @Test
  fun noTemplateLogsAnExceptionsOwnText() {
    val sources = listOf("production-host/src", "ios-host/src").flatMap { root -> File(templates, root).walkTopDown().filter { it.isFile } }
      .filter { file -> (file.extension == "kt" || file.extension == "edits") && !file.name.contains("Test") && file.path.split('/').none { it == "debug" || it == "debuglink" } }
    assertTrue(sources.size > 40, "${sources.size} sources")
    val logged = Regex("""\b(Log\.[a-z]+|log|consoleLine|println)\(.*(\.message\b|localizedDescription|onFailure.*\${'$'}it\b|\${'$'}(e|t|exception|failure)\b)|\.onFailure \{.*\b(Log\.[a-z]+|log|consoleLine|println)\(.*\${'$'}it\b""")
    val cleaned = listOf("ailureForLog(", "if (BuildConfig.DEBUG)", "isDebugBinary")
    val hostHttpsOwn = mapOf(
      "OkHttpHostHttp.kt.edits" to listOf("\"\${why.message}\"", "\"\${refused.message}\"", "HostHttpFailed(HostHttpFailureKind."),
      "IosHttp.kt.edits" to listOf("\"KeliverHost: \${why.message}\"", "HostHttpFailed(HostHttpFailureKind."),
      "KeliverHostHttpAnswer.kt" to listOf("answer.exceptionOrNull()?.let { log(\"KeliverHost: \${it.message}\") }"),
      // A debug build's live stream, and the build's own key problem ([noHostLogLineCarriesAGuestExceptionsText]).
      "KeliverHost.kt" to listOf("live updates:", "refusing to load:"),
      "MainViewController.kt" to listOf("live updates:", "refusing to load:"),
    )
    val bad = sources.flatMap { file ->
      file.readLines().filter { line -> logged.containsMatchIn(line) && (cleaned + hostHttpsOwn[file.name].orEmpty()).none { it in line } }.map { "${file.name}: $it" }
    }
    assertEquals(emptyList(), bad)
  }

  /**
   * Both hosts' log lines for a guest's (or a callback's) exception go through it. The hosts themselves
   * compile only in a scaffolded app, so this reads their source: no log call may take an exception, or
   * its message, except the live stream's of a debug build and the build's own key problem, which no
   * guest, callback or server can make.
   */
  @Test
  fun noHostLogLineCarriesAGuestExceptionsText() {
    val own = listOf("live updates:", "refusing to load:", "if (BuildConfig.DEBUG) \"\${e.javaClass.simpleName}")
    // A message, a reason in the text, or the exception itself as Log's third argument (its stack prints every message).
    val logged = Regex("""\b(Log\.[a-z]+|log|consoleLine)\(.*(\.message\b|\(\${'$'}reason\))|\bLog\.[a-z]+\(TAG, .*, (e|it|exception)\)""")
    for ((path, lines) in hosts()) {
      val bad = lines.filter { line -> logged.containsMatchIn(line) && own.none { it in line } && "if (BuildConfig.DEBUG) Log" !in line }
      assertEquals(emptyList(), bad, path)
      assertEquals(2, lines.count { "logFailure(\"" in it || "log(\"codeLoadFailed: \${loadFailureForLog" in it || "log(\"uncaughtException: \${guestFailureForLog" in it }, path)
    }
  }
}
