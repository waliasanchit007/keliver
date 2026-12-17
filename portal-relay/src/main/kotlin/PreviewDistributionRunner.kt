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
import java.io.File

/** Runs and promotes the consumer editor build without ever serving a stale/incomplete dist. */
class PreviewDistributionRunner(
  private val repoDir: File,
  private val config: PortalConfig,
  /** Runs before each build (compiled component adapters); a non-null result fails the build. */
  private val prepare: () -> String? = { null },
  private val execute: (List<String>, () -> Boolean) -> CommandResult = ::executeCommand,
) : PreviewBuilder.Runner {
  data class CommandResult(val exitCode: Int, val output: String)

  override fun build(cancelled: () -> Boolean): String? {
    // One Gradle build at a time in the project: a POST /publish in flight holds the lock (GradleBuildLock).
    // prepare() writes sources the build compiles, so it runs inside the lock too.
    var error: String? = "cancelled"
    GradleBuildLock.withLockUnlessCancelled(cancelled) { error = prepare() ?: gradleBuild(cancelled) }
    return error
  }

  private fun gradleBuild(cancelled: () -> Boolean): String? {
    val command = listOf(File(repoDir, "gradlew").absolutePath, config.previewBuildTask, "-q")
    val first = execute(command, cancelled)
    if (cancelled()) return "cancelled"
    if (first.exitCode != 0) return first.errorSummary()

    val missing = missingDistributionArtifacts()
    if (missing.isEmpty()) return null

    // Gradle can report the webpack distribution task UP-TO-DATE while its
    // copied dist was deleted or is incomplete. Retry once from task outputs.
    val retry = execute(command + "--rerun-tasks", cancelled)
    if (cancelled()) return "cancelled"
    if (retry.exitCode != 0) return retry.errorSummary()
    val stillMissing = missingDistributionArtifacts()
    return if (stillMissing.isEmpty()) {
      null
    } else {
      "preview build produced an incomplete distribution after retry; missing ${stillMissing.joinToString()} at ${File(repoDir, config.previewDist)}"
    }
  }

  override fun promote() {
    val missing = missingDistributionArtifacts()
    check(missing.isEmpty()) {
      "incomplete preview distribution; missing ${missing.joinToString()} at ${File(repoDir, config.previewDist)}"
    }

    val src = File(repoDir, config.previewDist)
    val dst = File(repoDir, config.previewServeDir)
    val tmp = File(dst.parentFile ?: repoDir, dst.name + ".tmp")
    tmp.deleteRecursively()
    check(src.copyRecursively(tmp, overwrite = true)) { "could not copy $src to $tmp" }

    // Cache-bust the stable loader filename before the swap, so the promoted
    // tree is complete at every point visible to the HTTP server.
    //
    // The loader name is derived from the page, NOT hardcoded. It used to be
    // literally `web-spike.js`, which is this repo's own dogfood editor —
    // `keliver-new-editor.sh` emits `<app>-editor.js`, so for every consumer
    // the replace matched nothing, no `?v=` was stamped, and the browser kept
    // running the previously cached loader with its stale baked-in wasm hash.
    // That is the CACHE TRAP in CLAUDE.md, and it was invisible here because
    // web-spike.js is the one name that did match.
    val index = File(tmp, "index.html")
    val text = index.readText()
    val stamp = System.currentTimeMillis()
    val stamped = Regex("""(<script[^>]*\ssrc=")([^"?]+\.js)(\?v=\d+)?(")""")
      .replace(text) { m -> "${m.groupValues[1]}${m.groupValues[2]}?v=$stamp${m.groupValues[4]}" }
    index.writeText(stamped)

    dst.deleteRecursively()
    check(tmp.renameTo(dst)) { "could not promote $tmp to $dst" }
  }

  private fun missingDistributionArtifacts(): List<String> {
    val dist = File(repoDir, config.previewDist)
    if (!dist.isDirectory) return listOf("directory")
    return buildList {
      if (!File(dist, "index.html").isFile) add("index.html")
      if (dist.listFiles()?.none { it.isFile && it.extension == "js" } != false) add("*.js")
      if (dist.listFiles()?.none { it.isFile && it.extension == "wasm" } != false) add("*.wasm")
    }
  }

  private fun CommandResult.errorSummary(): String =
    output.lines().filter { it.isNotBlank() }.takeLast(15).joinToString("\n")

  companion object {
    private fun executeCommand(command: List<String>, cancelled: () -> Boolean): CommandResult {
      val process = ProcessBuilder(command).directory(File(command.first()).parentFile).redirectErrorStream(true).start()
      val output = StringBuilder()
      process.inputStream.bufferedReader().forEachLine { line ->
        output.appendLine(line)
        if (cancelled()) process.destroy()
      }
      return CommandResult(process.waitFor(), output.toString())
    }
  }
}
