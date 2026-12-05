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
import java.nio.charset.StandardCharsets

internal object GeneratedComposeCatalogRelay {
  private const val CATALOG_RESOURCE = "/compose-editor/catalog.json"

  /** [resource] is the packaged catalog; a test points it at a missing one to reach the error path. */
  fun register(server: HttpServer, resource: String = CATALOG_RESOURCE, handle: (HttpExchange, () -> Unit) -> Unit) {
    server.createContext("/compose-catalog") { exchange ->
      handle(exchange) {
        if (exchange.requestMethod != "GET") {
          exchange.sendResponseHeaders(405, -1)
        } else {
          val body = catalogJson(resource).toByteArray(StandardCharsets.UTF_8)
          exchange.responseHeaders.add("Content-Type", "application/json")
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
