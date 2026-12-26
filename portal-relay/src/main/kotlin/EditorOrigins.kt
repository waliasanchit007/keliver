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

/**
 * The web pages the relay answers: the editor, on `localhost`, `127.0.0.1` or `[::1]`, at
 * - keliver.portal.json's `editorPort` (default: `port` + 19), where `keliver-portal` serves it;
 * - 8096, where `keliver-dev.sh` serves it whatever `port` is;
 * - the origins listed in `editorOrigins`, and those `httpRecording.allowedOrigins` names as the editor's.
 */
internal class EditorOrigins private constructor(private val listed: Set<String>?) {
  /** Why a page on [origin] is refused, or null when it is the editor. */
  fun refusal(origin: String): String? = when {
    !RelayAccess.originAllowed(origin) -> "requests from a web page on another origin are refused"
    listed == null || normal(origin) in listed -> null
    else ->
      "requests from a web page on ${origin.trim()} are refused: this app's editor is served on " +
        "${describe()}. If the editor is on that port, set editorPort (or list the origin in editorOrigins) " +
        "in keliver.portal.json and restart the relay"
  }

  /** The editor's origins for people: the `localhost` form of each port, and any other listed origin. */
  fun describe(): String =
    listed.orEmpty().filter { o -> LOOPBACK_NAMES.drop(1).none { o.startsWith("http://$it:") } }.joinToString(", ")

  companion object {
    private const val DEV_EDITOR_PORT = 8096
    private val LOOPBACK_NAMES = listOf("localhost", "127.0.0.1", "[::1]")

    /** Every page on this machine: only for a server that has nothing to change (the device proxy). */
    val ANY_LOOPBACK = EditorOrigins(null)

    fun of(config: PortalConfig): EditorOrigins {
      val ports = listOf(config.editorPort ?: (config.port + 19), DEV_EDITOR_PORT)
      val own = ports.flatMap { port -> LOOPBACK_NAMES.map { "http://$it:$port" } }
      val named = config.editorOrigins + config.httpRecording?.allowedOrigins.orEmpty()
      return EditorOrigins((own + named).mapTo(LinkedHashSet(), ::normal))
    }

    /** As a browser sends it: lower case, without the scheme's default port. */
    private fun normal(origin: String): String {
      val o = origin.trim().lowercase()
      return if (o.startsWith("https:")) o.removeSuffix(":443") else o.removeSuffix(":80")
    }
  }
}
