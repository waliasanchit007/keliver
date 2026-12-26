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
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a request may name and how much it may send (RelayRequests.kt). */
class RelayRequestsTest {
  private val relaySources = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()

  @Test
  fun everyRequestBodyIsReadWithALimit() {
    val unbounded = relaySources.filter { "requestBody.readBytes()" in it.readText() || "requestBody.readAllBytes()" in it.readText() }
    assertEquals(emptyList(), unbounded.map { it.name })
  }

  @Test
  fun everyProjectARequestNamesPassesTheProjectCheck() {
    val unchecked = relaySources.flatMap { f ->
      Regex("""safe\((q|query\(ex\))\["project"].*""").findAll(f.readText()).map { "${f.name}: ${it.value}" }.toList()
    }
    assertEquals(emptyList(), unchecked)
  }

  @Test
  fun aNameThatIsNotAProjectIsRefusedWithTheReason() {
    for (name in listOf(".", "..", "keys", "KEYS", "bundles", "kotlin", "reports", PublishLogs.DIR)) {
      val refused = assertFailsWith<RefusedRequest>(name) { projectName(name) }
      assertEquals(400, refused.code, name)
      assertTrue("'$name' cannot be a project name" in refused.message.orEmpty(), refused.message)
    }
    assertEquals("default", projectName("default"))
    assertEquals("my.app-2", projectName("my.app-2"))
    assertEquals("a_b", projectName("a/b"))
    assertEquals("keys2", projectName("keys2"))
  }

  @Test
  fun aFileOutsideTheDirectoryIsNotFound() {
    val root = Files.createTempDirectory("inside").toFile()
    try {
      val dir = File(root, "bundles")
      File(dir, "v1").mkdirs()
      val own = File(dir, "v1/a.json").apply { writeText("a") }
      File(root, "bundles-old").mkdirs()
      File(root, "bundles-old/a.json").writeText("b")
      File(root, "keys").writeText("c")
      assertEquals(own.canonicalFile, fileInside(dir, "v1/a.json")?.canonicalFile)
      for (path in listOf("../bundles-old/a.json", "../keys", "v1/../../bundles-old/a.json", "v1", "", "none")) {
        assertNull(fileInside(dir, path), path)
      }
    } finally {
      root.deleteRecursively()
    }
  }

  /** The status and body of a GET whose path is sent as written: a client would resolve its `..` first. */
  private fun rawGet(port: Int, path: String): Pair<Int, String> = Socket("127.0.0.1", port).use { s ->
    s.soTimeout = 5_000
    s.getOutputStream().write("GET $path HTTP/1.1\r\nHost: localhost:$port\r\nConnection: close\r\n\r\n".encodeToByteArray())
    val answer = s.getInputStream().readBytes().decodeToString()
    answer.split(' ')[1].toInt() to answer.substringAfter("\r\n\r\n")
  }

  @Test
  fun bundlesServesNothingOutsideItsDirectory() {
    val root = Files.createTempDirectory("served").toFile()
    val server = HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0)
    try {
      val dir = File(root, "bundles")
      val v1 = File(dir, "v1").apply { mkdirs() }
      File(v1, "a.zipline").writeText("module")
      val outside = File(root, "keys").apply { mkdirs() }
      File(outside, "a").writeText("outside")
      Files.createSymbolicLink(File(v1, "link").toPath(), File(outside, "a").toPath())
      Files.createSymbolicLink(File(dir, "v2").toPath(), outside.toPath())
      serveBundles(server, dir)
      server.start()
      val port = server.address.port
      assertEquals(200 to "module", rawGet(port, "/bundles/v1/a.zipline"))
      for (path in listOf("v1/link", "v2/a", "../keys/a", "%2e%2e/keys/a", "v1/%2E%2E/%2e%2e/keys/a", "..%2fkeys%2fa", "v1%2f..%2f..%2fkeys%2fa")) {
        val (code, body) = rawGet(port, "/bundles/$path")
        assertEquals(404, code, path)
        assertTrue("outside" !in body, path)
      }
    } finally {
      server.stop(0)
      root.deleteRecursively()
    }
  }

  @Test
  fun aRefusalIsAnsweredWithItsCodeAndReason() {
    val server = HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0)
    server.createContext("/x") { ex ->
      handle(ex) {
        projectName(query(ex)["project"] ?: "default")
        val bytes = readBoundedBody(ex, 10).encodeToByteArray()
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
      }
    }
    server.start()
    try {
      fun post(query: String, body: String): Pair<Int, String> {
        val c = URI("http://127.0.0.1:${server.address.port}/x$query").toURL().openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write(body.encodeToByteArray()) }
        val code = c.responseCode
        return code to (if (code < 400) c.inputStream else c.errorStream).use { it.readBytes().decodeToString() }
      }
      assertEquals(200 to "0123456789", post("", "0123456789"))
      val (tooLong, why) = post("", "0123456789a")
      assertEquals(413, tooLong)
      assertTrue("exceeds 10 bytes" in why, why)
      val (reserved, reason) = post("?project=..", "a")
      assertEquals(400, reserved)
      assertTrue("cannot be a project name" in reason, reason)
    } finally {
      server.stop(0)
    }
  }
}
