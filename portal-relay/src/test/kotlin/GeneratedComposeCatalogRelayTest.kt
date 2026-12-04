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
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GeneratedComposeCatalogRelayTest {
  @Test fun endpointServesEveryGroupDeclaredByTheGeneratedRoot() {
    val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0))
    GeneratedComposeCatalogRelay.register(server) { _, block -> block() }
    server.start()
    try {
      val response = URI("http://127.0.0.1:${server.address.port}/compose-catalog").toURL()
        .openStream().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
      val catalog = Json.parseToJsonElement(response).jsonArray
      val root = resourceJson("/compose-editor/root.json")
      val expected = root.jsonObject["dependencies"]!!.jsonArray.map {
        it.jsonObject["type"]!!.jsonPrimitive.content.substringAfter("dev.keliver.compose.").substringBefore('.')
      }.toSet()
      // A group name may carry hyphens its package segment drops (material3-pickers / material3pickers),
      // the optional pickers and overlays groups included.
      val actualGroups = catalog.map { it.jsonObject["group"]!!.jsonPrimitive.content }
      assertEquals(expected, actualGroups.map { it.replace("-", "") }.toSet())
      assertEquals(setOf("core", "coil", "material3-pickers", "material3-overlays"), actualGroups.toSet())
    } finally {
      server.stop(0)
    }
  }

  /** L4: through the relay's real `handle`, a catalog missing from the classpath is a 500 with the message, not a hang. */
  @Test fun aMissingCatalogIsAnErrorResponseThroughTheRelaysWrapper() {
    val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0))
    GeneratedComposeCatalogRelay.register(server, resource = "/compose-editor/does-not-exist.json") { ex, block -> handle(ex, block) }
    server.start()
    try {
      val connection = URI("http://127.0.0.1:${server.address.port}/compose-catalog").toURL().openConnection() as java.net.HttpURLConnection
      assertEquals(500, connection.responseCode)
      val body = connection.errorStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
      val error = Json.parseToJsonElement(body).jsonObject["error"]!!.jsonPrimitive.content
      assertEquals("generated Compose catalog is missing from the portal-relay classpath", error)
    } finally {
      server.stop(0)
    }
  }

  private fun resourceJson(path: String): kotlinx.serialization.json.JsonElement {
    val resource = javaClass.getResourceAsStream(path) ?: error("missing packaged resource: $path")
    return resource.bufferedReader(StandardCharsets.UTF_8).use { Json.parseToJsonElement(it.readText()) }
  }
}
