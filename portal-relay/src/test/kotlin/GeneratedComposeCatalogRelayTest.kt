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
import dev.keliver.portal.ComposeWidgetCatalog
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GeneratedComposeCatalogRelayTest {
  private val timeInput = "dev.keliver.compose.material3.TimeInput"

  private class Served(val status: Int, val body: String, val groupsHeader: String?, val exposed: String? = null)

  private fun serve(groups: List<String>?, resource: String? = null, origin: String? = null): Served {
    val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0))
    if (resource == null) {
      GeneratedComposeCatalogRelay.register(server, groups) { ex, block -> handle(ex, block) }
    } else {
      GeneratedComposeCatalogRelay.register(server, groups, resource) { ex, block -> handle(ex, block) }
    }
    server.start()
    try {
      val url = URI("http://127.0.0.1:${server.address.port}/compose-catalog")
      if (origin != null) {
        // HttpURLConnection will not send a chosen Origin; java.net.http will.
        val request = java.net.http.HttpRequest.newBuilder(url).header("Origin", origin).GET().build()
        val response = java.net.http.HttpClient.newHttpClient().send(request, java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        val headers = response.headers()
        return Served(response.statusCode(), response.body(), headers.firstValue(GeneratedComposeCatalogRelay.GROUPS_HEADER).orElse(null), headers.firstValue("Access-Control-Expose-Headers").orElse(null))
      }
      val connection = url.toURL().openConnection() as HttpURLConnection
      val status = connection.responseCode
      val stream = if (status < 400) connection.inputStream else connection.errorStream
      val body = stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
      return Served(status, body, connection.getHeaderField(GeneratedComposeCatalogRelay.GROUPS_HEADER), connection.getHeaderField("Access-Control-Expose-Headers"))
    } finally {
      server.stop(0)
    }
  }

  private fun groupsOf(body: String) = Json.parseToJsonElement(body).jsonArray.map { it.jsonObject["group"]!!.jsonPrimitive.content }

  @Test fun theRootsGroupsArePackagedAndAnAppNamingThemAllGetsThemAll() {
    val all = listOf("core", "coil", "values", "icons-core", "material3-pickers", "material3-overlays")
    val served = serve(all)
    assertEquals(200, served.status)
    val actualGroups = groupsOf(served.body)
    val root = resourceJson("/compose-editor/root.json")
    val expected = root.jsonObject["dependencies"]!!.jsonArray.map {
      it.jsonObject["type"]!!.jsonPrimitive.content.substringAfter("dev.keliver.compose.").substringBefore('.')
    }.toSet()
    // A group name may carry hyphens its package segment drops (material3-pickers / material3pickers),
    // the optional pickers and overlays groups included.
    assertEquals(expected, actualGroups.map { it.replace("-", "") }.toSet())
    assertEquals(setOf("core", "coil", "material3-pickers", "material3-overlays"), actualGroups.toSet())
    assertEquals(all.joinToString(","), served.groupsHeader)
    assertNotNull(ComposeWidgetCatalog.parseCatalog(served.body).widgets.firstOrNull { it.type.startsWith("$timeInput#") })
  }

  /** MS4-53 slice 2 (owner decision 7): an app whose keliver.portal.json names no group set gets core, coil, values, icons-core. */
  @Test fun anAppWithoutPickersIsNotOfferedTimeInput() {
    val served = serve(null)
    assertEquals(200, served.status)
    assertEquals(listOf("core", "coil"), groupsOf(served.body), "values and icons-core carry no widget metadata")
    assertEquals("core,coil,values,icons-core", served.groupsHeader)
    val catalog = ComposeWidgetCatalog.parseCatalog(served.body)
    assertNull(catalog.widgets.firstOrNull { it.type.startsWith("$timeInput#") }, "TimeInput is the pickers group's")
    assertTrue(catalog.widgets.any { it.type.startsWith("dev.keliver.compose.material3.Text#") })
    // --pickers alone: TimeInput, and still no overlays.
    val pickers = serve(listOf("core", "coil", "values", "icons-core", "material3-pickers"))
    assertEquals(listOf("core", "coil", "material3-pickers"), groupsOf(pickers.body))
    assertNotNull(ComposeWidgetCatalog.parseCatalog(pickers.body).widgets.firstOrNull { it.type.startsWith("$timeInput#") })
  }

  /** L1: a bad set is refused when the relay starts (registering the route), not as a 500 on every request. */
  @Test fun anUnknownGroupOrASetWithoutCoreIsRefusedAtBoot() {
    fun refused(groups: List<String>): String {
      val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0))
      return assertFailsWith<IllegalArgumentException> { GeneratedComposeCatalogRelay.register(server, groups) { ex, block -> handle(ex, block) } }.message.orEmpty()
    }
    assertTrue("`material3-pikers`, which this relay does not know" in refused(listOf("core", "material3-pikers")))
    assertTrue("must name `core`" in refused(listOf("coil")))
    assertTrue("names a group twice" in refused(listOf("core", "core")))
    // icons-extended carries no metadata: the relay accepts it (the scaffolders refuse to write it, no flag ships it).
    assertEquals(listOf("core"), groupsOf(serve(listOf("core", "icons-extended")).body))
  }

  /** M1: a page on the editor's port reads the header cross-origin only when the relay exposes it. */
  @Test fun theGroupsHeaderIsExposedToAnAllowedOrigin() {
    val served = serve(null, origin = "http://localhost:8096")
    assertEquals(200, served.status)
    val exposed = served.exposed.orEmpty().split(",").map { it.trim() }
    assertTrue(GeneratedComposeCatalogRelay.GROUPS_HEADER in exposed, "Access-Control-Expose-Headers: ${served.exposed}")
    assertTrue("X-Undo-Depth" in exposed && "X-Redo-Depth" in exposed, "the editor's undo depths stay exposed: ${served.exposed}")
    assertNull(serve(null).exposed, "no Origin: no CORS headers")
  }

  @Test fun keliverPortalJsonCarriesTheGroupSet() {
    val dir = createTempDirectory("compose-groups").toFile()
    try {
      File(dir, "keliver.portal.json").writeText("""{"composeGroups": ["core", "coil", "material3-pickers"]}""")
      assertEquals(listOf("core", "coil", "material3-pickers"), loadPortalConfig(dir).composeGroups)
      File(dir, "keliver.portal.json").writeText("""{"port": 8077}""")
      assertNull(loadPortalConfig(dir).composeGroups)
      File(dir, "keliver.portal.json").writeText("""{"composeGroups": ["core", "core"]}""")
      assertFailsWith<IllegalArgumentException> { loadPortalConfig(dir) }
    } finally {
      dir.deleteRecursively()
    }
  }

  /** L4: through the relay's real `handle`, a catalog missing from the classpath is a 500 with the message, not a hang. */
  @Test fun aMissingCatalogIsAnErrorResponseThroughTheRelaysWrapper() {
    val served = serve(null, resource = "/compose-editor/does-not-exist.json")
    assertEquals(500, served.status)
    val error = Json.parseToJsonElement(served.body).jsonObject["error"]!!.jsonPrimitive.content
    assertEquals("generated Compose catalog is missing from the portal-relay classpath", error)
  }

  private fun resourceJson(path: String): kotlinx.serialization.json.JsonElement {
    val resource = javaClass.getResourceAsStream(path) ?: error("missing packaged resource: $path")
    return resource.bufferedReader(StandardCharsets.UTF_8).use { Json.parseToJsonElement(it.readText()) }
  }
}
