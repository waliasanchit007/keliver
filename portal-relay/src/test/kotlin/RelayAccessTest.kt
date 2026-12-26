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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** KNOWN_BUGS U35 (where the relay listens) and U36 (who may drive it). */
class RelayAccessTest {
  // ── bindAddress ────────────────────────────────────────────────────────

  @Test
  fun unsetOrEmptyBindIsLoopbackAndAllIsEveryInterface() {
    assertEquals(InetAddress.getByName("127.0.0.1"), RelayAccess.bindAddress(null))
    assertEquals(InetAddress.getByName("127.0.0.1"), RelayAccess.bindAddress(""))
    assertEquals(InetAddress.getByName("127.0.0.1"), RelayAccess.bindAddress("  "))
    assertTrue(RelayAccess.bindAddress("all").isAnyLocalAddress)
    assertTrue(RelayAccess.bindAddress(" all ").isAnyLocalAddress)
  }

  @Test
  fun anyOtherBindValueIsRefused() {
    for (v in listOf("ALL", "0.0.0.0", "192.168.1.20", "localhost", "::", "bogus")) {
      val e = assertFailsWith<IllegalArgumentException>(v) { RelayAccess.bindAddress(v) }
      assertTrue("KELIVER_RELAY_BIND" in e.message!!, e.message)
    }
  }

  // ── hostAllowed ────────────────────────────────────────────────────────

  private val loopback = InetAddress.getByName("127.0.0.1")
  private val lan = InetAddress.getByName("192.168.1.20")

  @Test
  fun hostsNamingThisMachineAreAllowed() {
    for (h in listOf(
      "localhost", "localhost:8077", "LOCALHOST:8077", "127.0.0.1", "127.0.0.1:8077", "127.5.6.7:1",
      "[::1]", "[::1]:8077", "10.0.2.2:8077", "10.0.3.2:8077",
    )) {
      assertTrue(RelayAccess.hostAllowed(h, loopback), h)
    }
  }

  @Test
  fun foreignOrMalformedHostsAreRefused() {
    for (h in listOf(
      null, "", " ", "evil.example", "evil.example:8077", "localhost.evil.example", "localhost.evil.example:8077",
      "127.0.0.1.nip.io:8077", "0.0.0.0:8077", "999.1.1.1:8077", "[::1", "::1:8077", "localhost:abc",
      "localhost:8077:1", "user@localhost:8077", "[fe80::1]:8077", "8.8.8.8:8077",
    )) {
      assertFalse(RelayAccess.hostAllowed(h, loopback), h.toString())
    }
  }

  @Test
  fun aLanAddressIsAllowedOnlyWhenTheConnectionArrivedOnIt() {
    assertTrue(RelayAccess.hostAllowed("192.168.1.20:8077", lan))
    // A dual-stack socket reports an IPv4 local address as ::ffff:a.b.c.d.
    assertTrue(RelayAccess.hostAllowed("192.168.1.20:8077", InetAddress.getByName("::ffff:192.168.1.20")))
    assertFalse(RelayAccess.hostAllowed("192.168.1.20:8077", loopback))
    assertFalse(RelayAccess.hostAllowed("192.168.1.21:8077", lan))
    assertFalse(RelayAccess.hostAllowed("192.168.1.20:8077", null))
  }

  // ── originAllowed ──────────────────────────────────────────────────────

  @Test
  fun loopbackOriginsAreAllowed() {
    for (o in listOf(
      "http://localhost",
      "http://localhost:8096",
      "https://localhost:8443",
      "http://127.0.0.1:8096",
      "http://[::1]:8096",
      "HTTP://LOCALHOST:8096",
    )) {
      assertTrue(RelayAccess.originAllowed(o), o)
    }
  }

  @Test
  fun everyOtherOriginIsRefused() {
    for (o in listOf(
      "null", "", "https://evil.example", "http://localhost.evil.example", "http://localhost.evil.example:8096",
      "http://127.0.0.1.nip.io", "http://localhost:8096/path", "http://user@localhost:8096", "file://",
      "http://192.168.1.20:8096", "http://10.0.2.2:8096", "ws://localhost:8096",
    )) {
      assertFalse(RelayAccess.originAllowed(o), o)
    }
  }

  // ── admit, on a real server ────────────────────────────────────────────

  private class Response(val code: Int, val headers: Map<String, List<String>>) {
    fun header(name: String): List<String> = headers[name.lowercase()].orEmpty()
  }

  /** A raw HTTP/1.1 request: HttpURLConnection will not send a chosen Host or Origin. */
  private fun raw(port: Int, method: String, path: String, vararg headers: Pair<String, String>, body: String = ""): Response {
    Socket("127.0.0.1", port).use { s ->
      s.soTimeout = 5_000
      val hasHost = headers.any { it.first.equals("Host", ignoreCase = true) }
      val req = buildString {
        append("$method $path HTTP/1.1\r\n")
        if (!hasHost) append("Host: localhost:$port\r\n")
        headers.forEach { (k, v) -> append("$k: $v\r\n") }
        append("Content-Length: ${body.length}\r\nConnection: close\r\n\r\n")
        append(body)
      }
      s.getOutputStream().apply {
        write(req.encodeToByteArray())
        flush()
      }
      val lines = s.getInputStream().readBytes().decodeToString().substringBefore("\r\n\r\n").split("\r\n")
      val code = lines.first().split(' ')[1].toInt()
      val map = lines.drop(1).groupBy({ it.substringBefore(':').trim().lowercase() }, { it.substringAfter(':').trim() })
      return Response(code, map)
    }
  }

  private fun <T> withServer(
    config: PortalConfig = PortalConfig(port = 18177),
    block: (port: Int, runs: AtomicInteger) -> T,
  ): T {
    val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0), EditorOrigins.of(config))
    val runs = AtomicInteger()
    server.createContext("/x") { ex ->
      runs.incrementAndGet()
      ex.requestBody.readBytes()
      val bytes = "ok".encodeToByteArray()
      ex.sendResponseHeaders(200, bytes.size.toLong())
      ex.responseBody.use { it.write(bytes) }
    }
    server.start()
    try {
      return block(server.address.port, runs)
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun aRequestWithoutAnOriginPassesWithoutCors() = withServer { port, runs ->
    val r = raw(port, "GET", "/x")
    assertEquals(200, r.code)
    assertEquals(1, runs.get())
    assertTrue(r.header("Access-Control-Allow-Origin").isEmpty())
    // An emulator's host names this machine 10.0.2.2.
    assertEquals(200, raw(port, "GET", "/x", "Host" to "10.0.2.2:$port").code)
  }

  @Test
  fun theEditorsOriginPassesAndIsEchoedNeverStar() = withServer { port, runs ->
    for (origin in listOf("http://localhost:18196", "http://127.0.0.1:18196", "http://[::1]:18196")) {
      for (method in listOf("GET", "POST")) {
        val r = raw(port, method, "/x", "Origin" to origin, "Sec-Fetch-Site" to "cross-site", body = "{}")
        assertEquals(200, r.code, "$method $origin")
        assertEquals(listOf(origin), r.header("Access-Control-Allow-Origin"))
        assertEquals(listOf("Origin"), r.header("Vary"))
      }
    }
    assertEquals(6, runs.get())
  }

  /** The browser's page can be served by any program on this machine: only the editor's is answered. */
  @Test
  fun aPageOnAnotherLocalPortIsRefusedWithTheReason() = withServer { port, runs ->
    for (method in listOf("GET", "POST", "PUT", "OPTIONS")) {
      for (origin in listOf("http://localhost:3000", "http://127.0.0.1:18177", "http://localhost", "https://localhost:18196")) {
        val r = raw(port, method, "/x", "Origin" to origin, "Sec-Fetch-Site" to "same-site", body = "{}")
        assertEquals(403, r.code, "$method $origin")
        assertTrue(r.header("Access-Control-Allow-Origin").isEmpty(), "$method $origin")
      }
    }
    assertEquals(0, runs.get())
  }

  @Test
  fun theEditorsOriginsFollowTheConfiguration() {
    fun admits(config: PortalConfig, origin: String) = EditorOrigins.of(config).refusal(origin) == null
    val plain = PortalConfig()
    assertTrue(admits(plain, "http://localhost:8096"))
    assertTrue(admits(plain, "HTTP://127.0.0.1:8096"))
    // Another relay port: the editor is at port + 19, and keliver-dev.sh's stays on 8096.
    val second = PortalConfig(port = 9000)
    assertTrue(admits(second, "http://localhost:9019") && admits(second, "http://localhost:8096"))
    assertFalse(admits(second, "http://localhost:9000"))
    // editorPort replaces port + 19.
    val moved = PortalConfig(port = 9000, editorPort = 9500)
    assertTrue(admits(moved, "http://[::1]:9500"))
    assertFalse(admits(moved, "http://localhost:9019"))
    // More origins: exactly as listed, and the ones recording already names as the editor's.
    val more = PortalConfig(
      editorOrigins = listOf("http://localhost:3000", "https://localhost:443", "http://localhost:80"),
      httpRecording = HttpRecordingConfig(allowedOrigins = listOf("http://localhost:3100")),
    )
    for (o in listOf("http://localhost:3000", "https://localhost", "http://localhost", "http://localhost:3100")) assertTrue(admits(more, o), o)
    for (o in listOf("http://127.0.0.1:3000", "https://localhost:3000", "http://localhost:3001")) assertFalse(admits(more, o), o)
    // The reason names the refused page, the editor's address and the settings.
    val why = EditorOrigins.of(second).refusal("http://localhost:3000").orEmpty()
    for (part in listOf("http://localhost:3000", "http://localhost:9019", "http://localhost:8096", "editorPort", "editorOrigins")) {
      assertTrue(part in why, why)
    }
    assertFalse(admits(more, "https://editor.example"))
  }

  @Test
  fun editorSettingsThatCannotWorkAreRefusedAtStart() {
    for (bad in listOf("https://editor.example.com", "http://localhost:3000/", "localhost:3000", "http://192.168.1.20:3000", "*")) {
      val e = assertFailsWith<IllegalArgumentException>(bad) { PortalConfig(editorOrigins = listOf(bad)) }
      assertTrue("exact loopback origins" in e.message.orEmpty(), e.message)
    }
    for (bad in listOf(0, 65536)) assertFailsWith<IllegalArgumentException>("$bad") { PortalConfig(editorPort = bad) }
  }

  @Test
  fun aForeignOriginIsRefusedBeforeTheHandler() = withServer { port, runs ->
    for (method in listOf("GET", "POST", "PUT", "OPTIONS")) {
      for (origin in listOf("https://evil.example", "http://localhost.evil.example", "null")) {
        val r = raw(port, method, "/x", "Origin" to origin, body = "{}")
        assertEquals(403, r.code, "$method $origin")
        assertTrue(r.header("Access-Control-Allow-Origin").isEmpty(), "$method $origin")
      }
    }
    assertEquals(0, runs.get())
  }

  @Test
  fun aForeignHostIsRefusedBeforeTheHandler() = withServer { port, runs ->
    // DNS rebinding: the page's name now resolves to 127.0.0.1, and its Host says so.
    assertEquals(403, raw(port, "GET", "/x", "Host" to "evil.example:$port").code)
    assertEquals(403, raw(port, "POST", "/x", "Host" to "evil.example:$port", body = "{}").code)
    assertEquals(403, raw(port, "GET", "/x", "Host" to "localhost.evil.example:$port", "Origin" to "http://localhost:$port").code)
    assertEquals(0, runs.get())
  }

  @Test
  fun aPreflightIsAnsweredOnlyForTheEditorsOrigin() = withServer { port, _ ->
    val foreign = raw(
      port,
      "OPTIONS",
      "/x",
      "Origin" to "https://evil.example",
      "Access-Control-Request-Method" to "POST",
    )
    assertEquals(403, foreign.code)
    assertTrue(foreign.header("Access-Control-Allow-Origin").isEmpty())
    val local = raw(
      port,
      "OPTIONS",
      "/x",
      "Origin" to "http://localhost:18196",
      "Access-Control-Request-Method" to "POST",
    )
    assertEquals(listOf("http://localhost:18196"), local.header("Access-Control-Allow-Origin"))
  }

  @Test
  fun aCrossSiteRequestWithoutAnOriginIsRefused() = withServer { port, runs ->
    // What a foreign page's <img src="http://localhost:8077/…"> sends.
    assertEquals(403, raw(port, "GET", "/x", "Sec-Fetch-Site" to "cross-site").code)
    // And what one from another local port sends: the editor's own requests all name their Origin.
    assertEquals(403, raw(port, "GET", "/x", "Sec-Fetch-Site" to "same-site").code)
    assertEquals(0, runs.get())
    // An address typed in the browser, and a page the relay itself serves (/reports/view).
    assertEquals(200, raw(port, "GET", "/x", "Sec-Fetch-Site" to "none").code)
    assertEquals(200, raw(port, "GET", "/x", "Sec-Fetch-Site" to "same-origin").code)
  }

  @Test
  fun contextsRegisteredElsewhereAreGatedToo() {
    val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(RelayAccess.LOOPBACK, 0), 0))
    val reports = HostReports(Files.createTempDirectory("relay-access").toFile())
    HostReports.register(server, reports) { _, block -> block() }
    server.start()
    try {
      val port = server.address.port
      val report = """{"installId":"4f0c2a8e-1b2c-4d5e-8f90-0123456789ab","channel":"stable","hostVersion":1,""" +
        """"sequence":8,"source":"network","outcome":"loaded","reason":"","platform":"android"}"""
      assertEquals(403, raw(port, "POST", "/report", "Origin" to "https://evil.example", body = report).code)
      assertEquals(403, raw(port, "GET", "/reports", "Host" to "evil.example").code)
      assertEquals(0, reports.summary()["total"].toString().toInt())
      assertEquals(204, raw(port, "POST", "/report", body = report).code)
      assertEquals(1, reports.summary()["total"].toString().toInt())
    } finally {
      server.stop(0)
    }
  }

  // ── portTakenBy ────────────────────────────────────────────────────────

  @Test
  fun aListenerOnEitherLoopbackAddressIsFound() {
    ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { s ->
      assertEquals("127.0.0.1", RelayAccess.portTakenBy(s.localPort))
    }
    ServerSocket(0, 50, InetAddress.getByName("::1")).use { s ->
      assertEquals("::1", RelayAccess.portTakenBy(s.localPort))
    }
    val free = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    assertNull(RelayAccess.portTakenBy(free))
  }

  // ── wiring (a source scan: these rules hold only if nobody bypasses them) ─

  private val relaySources = java.io.File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()

  @Test
  fun everyServerTheRelayCreatesIsGated() {
    val creates = relaySources.flatMap { f ->
      Regex("""(\S*)Https?Server\.create\(""").findAll(f.readText()).map { f.name to it.groupValues[1] }.toList()
    }
    assertTrue(creates.isNotEmpty(), "the scan found the relay's server")
    for ((file, prefix) in creates) assertTrue(prefix.endsWith("RelayAccess.gate("), "$file: an ungated HttpServer")
  }

  /**
   * Read-only: they answer every method the same way, and no request can make
   * them change anything. (/doc and /doc-events may materialise an existing
   * screen's store mirror and .kt on first touch: catch-up from state the
   * relay already holds, the same for any request.)
   */
  private val readOnlyContexts = setOf(
    "/devstate", "/capabilities", "/runtime-metadata", "/compose-catalog", "/preview-build", "/components", "/flow",
    "/doc", "/doc-events", "/publickey", "/bundles", "/reports", "/tokens", "/preview-assets",
  )

  @Test
  fun everyOtherContextChecksItsMethod() {
    // A page's GET to http://10.0.2.2 or a LAN address carries no Sec-Fetch-Site
    // (RelayAccess.admit), so a handler that changes state on GET is reachable.
    val seen = mutableSetOf<String>()
    for (f in relaySources.filter { it.name != "RelayAccess.kt" }) { // the gate's own forwarding
      val text = f.readText()
      val starts = Regex("""\b\w+\.createContext\(\s*"([^"]+)"\s*\)""").findAll(text).toList()
      // Any other form (a path in a variable, a handler argument) would hide a context from this scan.
      assertEquals(Regex("""\.createContext\(""").findAll(text).count(), starts.size, "${f.name}: a context this scan cannot read")
      for (m in starts) {
        val path = m.groupValues[1]
        seen += path
        val body = handlerBody(text, m.range.last + 1) ?: error("${f.name}: $path has no handler lambda this scan can read")
        if (path in readOnlyContexts) continue
        assertTrue("requestMethod" in body, "${f.name}: $path changes state? then check the method, or list it as read-only")
      }
    }
    for (p in listOf("/ops", "/undo", "/redo", "/publish")) assertTrue(p in seen, "the scan found $p")
    assertTrue(seen.containsAll(readOnlyContexts), "a read-only context was removed: ${readOnlyContexts - seen}")
  }

  @Test
  fun theMethodScanReadsOnlyTheHandlersOwnBody() {
    // The last context in a file used to run to end-of-file, so a later
    // function naming requestMethod could stand in for a missing check.
    val text = """
      fun install(server: HttpServer) {
        server.createContext("/x") { ex -> // a { in a comment
          val s = "}" + '}' + "${'$'}{ex.requestURI}" + ""${'"'}}""${'"'}
          if (s.isEmpty()) { serve(ex) }
        }
      }
      fun respond(ex: HttpExchange) { if (ex.requestMethod != "GET") return }
    """.trimIndent()
    val start = text.indexOf(")", text.indexOf("createContext(")) + 1
    val body = assertNotNull(handlerBody(text, start))
    assertTrue(body.trimEnd().endsWith("serve(ex) }\n  }"), body)
    assertFalse("requestMethod" in body, body)
    assertNull(handlerBody("server.createContext(\"/y\", handler)", "server.createContext(\"/y\"".length))
  }

  /**
   * The trailing lambda of a `createContext("...")` call whose argument list
   * ends just before [from]: from its `{` to the matching `}`, or null if no
   * `{` follows. Braces in comments, string, char and raw-string literals
   * are skipped; a string's `${...}` template is code again.
   */
  private fun handlerBody(text: String, from: Int): String? {
    var i = from
    while (i < text.length && text[i].isWhitespace()) i++
    if (i >= text.length || text[i] != '{') return null
    return text.substring(i, skipBlock(text, i + 1))
  }

  /** From just inside a `{`, the index after its matching `}`. */
  private fun skipBlock(t: String, start: Int): Int {
    var i = start
    while (i < t.length) {
      when {
        t.startsWith("//", i) -> i = t.indexOf('\n', i).let { if (it < 0) t.length else it }
        t.startsWith("/*", i) -> i = t.indexOf("*/", i + 2).let { if (it < 0) t.length else it + 2 }
        t.startsWith("\"\"\"", i) -> i = skipString(t, i + 3, raw = true)
        t[i] == '"' -> i = skipString(t, i + 1, raw = false)
        t[i] == '\'' -> {
          i++
          while (i < t.length && t[i] != '\'') i += if (t[i] == '\\') 2 else 1
          i++
        }
        t[i] == '{' -> i = skipBlock(t, i + 1)
        t[i] == '}' -> return i + 1
        else -> i++
      }
    }
    return t.length
  }

  /** From just inside a string literal, the index after its closing quote(s). */
  private fun skipString(t: String, start: Int, raw: Boolean): Int {
    var i = start
    while (i < t.length) {
      when {
        t.startsWith("${'$'}{", i) -> i = skipBlock(t, i + 2)
        raw && t.startsWith("\"\"\"", i) -> {
          i += 3
          while (i < t.length && t[i] == '"') i++
          return i
        }
        !raw && t[i] == '\\' -> i += 2
        !raw && t[i] == '"' -> return i + 1
        else -> i++
      }
    }
    return t.length
  }
}
