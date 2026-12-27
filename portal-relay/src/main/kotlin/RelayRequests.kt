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
import com.sun.net.httpserver.HttpExchange
import java.io.File
import java.net.URLDecoder

// Request helpers shared by Relay.kt and the routes that register themselves on its
// server (ScreenStatesIndex). Kept out of Relay.kt so a route can be tested on its own
// server without initialising the relay's top-level state (its store, config, services).

/** project/screen names are path segments — restrict to a safe charset. */
internal fun safe(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "unnamed" }

/** A request the relay refuses for what it asks: `handle` answers [code] with the message as the reason. */
internal class RefusedRequest(val code: Int, message: String) : IllegalArgumentException(message)

/**
 * Is [name] a directory of the store root that is not a project: the relay's own ([RESERVED_ROOT_DIRS],
 * in any case: macOS and Windows file systems ignore it), the root itself (`.`) or its parent (`..`)?
 */
internal fun isReservedProject(name: String): Boolean =
  name == "." || name == ".." || name.lowercase() in RESERVED_ROOT_DIRS

/** The store directory of the project a request names: [safe], and never one that is not a project. */
internal fun projectName(name: String): String = safe(name).also {
  if (isReservedProject(it)) {
    throw RefusedRequest(
      400,
      "'$it' cannot be a project name: the names . and .. and the relay's own directories " +
        "(${RESERVED_ROOT_DIRS.sorted().joinToString(", ")}) are reserved. Use another name.",
    )
  }
}

/** The body of a request that sends one project or screen name. */
internal const val MAX_NAME_BODY = 4 * 1024

/** The body of a request that sends a document, a tree or a batch of edits. */
internal const val MAX_DOCUMENT_BODY = 16 * 1024 * 1024

/** The request's body as text; a longer one than [maxBytes] is refused (413) without being held in memory. */
internal fun readBoundedBody(ex: HttpExchange, maxBytes: Int): String {
  val bytes = ex.requestBody.readNBytes(maxBytes + 1)
  if (bytes.size > maxBytes) throw RefusedRequest(413, "request body exceeds $maxBytes bytes, the most ${ex.requestURI.path} takes")
  return bytes.decodeToString()
}

/** The file [path] names under [dir], or null: not a regular file, or outside [dir] once links are followed. */
internal fun fileInside(dir: File, path: String): File? =
  File(dir, path).takeIf { it.canonicalFile.toPath().startsWith(dir.canonicalFile.toPath()) && it.isFile }

internal fun query(ex: HttpExchange): Map<String, String> =
  (ex.requestURI.rawQuery ?: "").split('&').filter { '=' in it }.associate {
    val (k, v) = it.split('=', limit = 2)
    k to URLDecoder.decode(v, "UTF-8")
  }
