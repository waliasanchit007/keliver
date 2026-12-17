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
import com.sun.net.httpserver.HttpServer
import dev.keliver.portal.ingest.ComposeCatalog
import java.nio.charset.StandardCharsets

/**
 * `GET /compose-catalog`: the editor metadata of the app's own generated groups (MS4-53 slice 2), a
 * JSON array of `<group>.editor.json` documents that `dev.keliver.portal.ComposeWidgetCatalog.parseCatalog`
 * reads. The set is `keliver.portal.json`'s `composeGroups` (null: core, coil, values, icons-core), so an
 * app scaffolded without `--pickers` is not offered `TimeInput`. The whole set, the groups without
 * metadata (values, icons) included, rides in the `X-Keliver-Compose-Groups` header (comma-separated).
 */
internal object GeneratedComposeCatalogRelay {
  private const val CATALOG_RESOURCE = "/compose-editor/catalog.json"

  /** The response header naming the app's whole group set. */
  const val GROUPS_HEADER = "X-Keliver-Compose-Groups"

  /** [resource] is the packaged catalog; a test points it at a missing one to reach the error path. */
  fun register(
    server: HttpServer,
    groups: List<String>?,
    resource: String = CATALOG_RESOURCE,
    handle: (HttpExchange, () -> Unit) -> Unit,
  ) {
    // Refused at boot: an unknown group name, a repeated one or a set without `core` would otherwise be a 500
    // on every request. (A packaged catalog missing from the classpath stays a per-request error, below.)
    GeneratedComposeCatalogRelay::class.java.getResourceAsStream(resource)?.bufferedReader(StandardCharsets.UTF_8)?.use { ComposeCatalog.appGroupDocuments(it.readText(), groups) }
    server.createContext("/compose-catalog") { exchange ->
      handle(exchange) {
        if (exchange.requestMethod != "GET") {
          exchange.sendResponseHeaders(405, -1)
        } else {
          val body = ComposeCatalog.appGroupDocuments(catalogJson(resource), groups).toByteArray(StandardCharsets.UTF_8)
          exchange.responseHeaders.add("Content-Type", "application/json")
          exchange.responseHeaders.add(GROUPS_HEADER, (groups ?: ComposeCatalog.DEFAULT_APP_GROUPS).joinToString(","))
          exchange.sendResponseHeaders(200, body.size.toLong())
          exchange.responseBody.use { it.write(body) }
        }
      }
    }
  }

  private fun catalogJson(resource: String): String {
    val stream = GeneratedComposeCatalogRelay::class.java.getResourceAsStream(resource)
      ?: error("generated Compose catalog is missing from the portal-relay classpath")
    return stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
  }
}
