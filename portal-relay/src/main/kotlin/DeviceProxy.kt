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
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The device proxy (PLAN_2026-11 ED3): a second, read-only server that lets a
 * debug host on the emulator or a phone load the bundles the relay stores,
 * while the relay itself stays on loopback (KNOWN_BUGS U35).
 *
 * - Off unless `KELIVER_DEVICE_PROXY` is set: `loopback` (127.0.0.1, for the
 *   emulator's 10.0.2.2 and `adb reverse`), `all` (every interface, for a phone
 *   on the same network) or one of this machine's IP literals.
 * - Its own port (`KELIVER_DEVICE_PROXY_PORT`, default the relay's port + 1).
 * - It has no route to the relay: it reads the bundle store's files itself, and
 *   answers only `GET` on `/bundles/index.json`, `/bundles/events` and
 *   `/bundles/v<N>/<file>`, where the file is the manifest or a module it lists.
 *   Every other method is 405, every other path 404, before anything touches the disk.
 * - It is created through [RelayAccess.gate], so the relay's Host / Origin
 *   checks (DNS rebinding, cross-site pages) apply to it too. They restrain
 *   browsers on this machine only: a LAN client is not authenticated and can
 *   read everything this proxy serves.
 * - Its event streams come from its own [BundleEvents] ([MAX_LISTENERS], at most
 *   [MAX_LISTENERS_PER_IP] per non-loopback remote address: [listenerKey]), so LAN
 *   clients never take the relay's.
 */
internal class DeviceProxy(private val bundlesDir: File, private val events: BundleEvents?) {
  sealed interface Route {
    data object Index : Route
    data object Events : Route
    data class BundleFile(val version: Int, val name: String) : Route
    data object MethodNotAllowed : Route
    data object NotFound : Route
  }

  /** Starts it on [address]:[port]; the caller stops it. */
  fun start(address: InetAddress, port: Int): HttpServer {
    val server = RelayAccess.gate(HttpServer.create(InetSocketAddress(address, port), 0), EditorOrigins.ANY_LOOPBACK)
    server.createContext("/") { ex ->
      try {
        when (val r = route(ex.requestMethod, ex.requestURI.rawPath)) {
          Route.MethodNotAllowed -> {
            ex.responseHeaders.set("Allow", "GET")
            empty(ex, 405)
          }
          Route.NotFound -> empty(ex, 404)
          Route.Index -> {
            ex.responseHeaders.add("Cache-Control", "no-cache")
            send(ex, relayIndexJson(bundlesDir).encodeToByteArray(), "application/json")
          }
          Route.Events -> {
            val e = events
            if (e == null) {
              empty(ex, 404)
              return@createContext
            }
            val remote = listenerKey(ex.remoteAddress)
            // The slot is taken BEFORE the 200 goes out (subscribe's `start`), so a peer that reads
            // the 200 and connects again always finds the slot counted, and a 200 is never
            // answered and then taken back.
            e.subscribe(
              ex.responseBody,
              remote,
              refused = { empty(ex, 503) },
              start = {
                ex.responseHeaders.add("Content-Type", "text/event-stream")
                ex.responseHeaders.add("Cache-Control", "no-cache")
                ex.responseHeaders.add("X-Content-Type-Options", "nosniff")
                ex.sendResponseHeaders(200, 0)
              },
            ) { ex.close() } // the stream stays open
          }
          is Route.BundleFile -> {
            val f = bundleFile(r) ?: run {
              empty(ex, 404)
              return@createContext
            }
            sendFile(ex, f, if (r.name.endsWith(".json")) "application/json" else "application/octet-stream")
          }
        }
      } catch (t: Throwable) {
        println("portal-server: device proxy ${ex.requestURI.rawPath} failed: $t")
        runCatching { empty(ex, 500) }
      }
    }
    // Its own small pool: a slow phone never holds the relay's thread, and the
    // event streams (bounded by the proxy's own BundleEvents) do not hold a thread at all,
    // and a file send that stalls is cut off (sendFile).
    server.executor = Executors.newFixedThreadPool(4) { r -> Thread(r, "device-proxy").apply { isDaemon = true } }
    server.start()
    return server
  }

  /**
   * The file [r] names, if it is a regular file inside the store, not reached through a link,
   * and part of the bundle: the manifest itself or a module its `modules.*.url` lists. Nothing
   * else the compile output or the relay left in `v<N>` (meta.json, source maps) is served.
   */
  internal fun bundleFile(r: Route.BundleFile): File? {
    val dir = File(bundlesDir, "v${r.version}")
    val f = File(dir, r.name)
    val root = bundlesDir.canonicalFile
    if (!f.canonicalFile.path.startsWith(root.path + File.separator)) return null
    if (Files.isSymbolicLink(dir.toPath()) || Files.isSymbolicLink(f.toPath())) return null
    if (!Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
    if (r.name == MANIFEST) return f
    val manifest = File(dir, MANIFEST)
    if (Files.isSymbolicLink(manifest.toPath()) || !Files.isRegularFile(manifest.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
    return f.takeIf { r.name in moduleFiles(manifest.readText()) }
  }

  /**
   * Streams [f]; a send not finished [sendDeadlineMs] after it started is cut off, whether the
   * client stopped reading or reads too slowly: the thread blocked in the socket channel's write
   * is interrupted, which closes that channel.
   */
  private fun sendFile(ex: HttpExchange, f: File, type: String) {
    val size = Files.size(f.toPath())
    ex.responseHeaders.add("Content-Type", type)
    ex.responseHeaders.add("X-Content-Type-Options", "nosniff")
    ex.sendResponseHeaders(200, size)
    val thread = Thread.currentThread()
    val lock = Any()
    var done = false
    val cut = watchdog.schedule({ synchronized(lock) { if (!done) thread.interrupt() } }, sendDeadlineMs(size), TimeUnit.MILLISECONDS)
    try {
      ex.responseBody.use { out -> Files.copy(f.toPath(), out) }
    } finally {
      synchronized(lock) { done = true }
      cut.cancel(false)
      Thread.interrupted() // never leave the pool thread interrupted
      ex.close()
    }
  }

  private fun send(ex: HttpExchange, bytes: ByteArray, type: String) {
    ex.responseHeaders.add("Content-Type", type)
    ex.responseHeaders.add("X-Content-Type-Options", "nosniff")
    ex.sendResponseHeaders(200, bytes.size.toLong())
    ex.responseBody.use { it.write(bytes) }
  }

  private fun empty(ex: HttpExchange, code: Int) {
    ex.sendResponseHeaders(code, -1)
    ex.close()
  }

  companion object {
    const val ENV = "KELIVER_DEVICE_PROXY"
    const val PORT_ENV = "KELIVER_DEVICE_PROXY_PORT"
    private const val MANIFEST = "manifest.zipline.json"

    /** The proxy's own event-stream quota: never the relay's slots (BundleEvents is per server). */
    const val MAX_LISTENERS = 8

    /** Per non-loopback remote address ([listenerKey]); loopback peers share only [MAX_LISTENERS]. */
    const val MAX_LISTENERS_PER_IP = 2

    /**
     * The per-address limit's key for a connection from [remote]: its IP, or null for a loopback
     * peer, which only the proxy's [MAX_LISTENERS] limits. The Android emulator (10.0.2.2),
     * Genymotion (10.0.3.2), the iOS simulator and `adb reverse` all arrive from 127.0.0.1, so a
     * per-address limit there would cap every local device together.
     */
    internal fun listenerKey(remote: InetSocketAddress?): String? {
      val a = remote?.address ?: return "?"
      return if (a.isLoopbackAddress) null else a.hostAddress
    }

    /** How long any file may take to send, plus one second per [sendFloorBytesPerSecond] of it. */
    internal var sendLimitMs = 60_000L

    /** The slowest average rate at which a file is sent in full (16 KiB/s, about 128 kbit/s). */
    internal var sendFloorBytesPerSecond = 16L * 1024

    /** When a send of [size] bytes is cut off, counted from its start (not from its last progress). */
    internal fun sendDeadlineMs(size: Long): Long = sendLimitMs + size * 1000 / sendFloorBytesPerSecond

    /** One thread; a send that finishes cancels its cut, and a cancelled cut leaves the queue at once. */
    private val watchdog = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "device-proxy-watchdog").apply { isDaemon = true } }
      .apply { removeOnCancelPolicy = true }

    /** The cuts still queued (tests). */
    internal val watchdogQueued: Int get() = watchdog.queue.size

    /** The file names [manifestJson]'s modules list (plain names only; anything else is not served). */
    fun moduleFiles(manifestJson: String): Set<String> = runCatching {
      (Json.parseToJsonElement(manifestJson).jsonObject["modules"] as JsonObject).values
        .mapNotNull { (it as? JsonObject)?.get("url")?.jsonPrimitive?.content }.toSet()
    }.getOrDefault(emptySet())

    /** [s] as a JSON string literal. */
    internal fun jsonString(s: String): String = buildString {
      append('"')
      for (c in s) {
        when {
          c == '"' -> append("\\\"")
          c == '\\' -> append("\\\\")
          c < ' ' || c == ' ' || c == ' ' -> append("\\u%04x".format(c.code))
          else -> append(c)
        }
      }
      append('"')
    }

    private val FILE = Regex("""^/bundles/v([1-9]\d{0,8})/([A-Za-z0-9_-][A-Za-z0-9._-]{0,127})$""")

    /**
     * What [method] on [rawPath] (undecoded, without the query) reaches. Pure:
     * the whole allow-list. Anything escaped, doubled or dotted is not on it.
     */
    fun route(method: String, rawPath: String?): Route {
      if (method != "GET") return Route.MethodNotAllowed
      val p = rawPath ?: return Route.NotFound
      if ('%' in p || '\\' in p || "//" in p || "/." in p) return Route.NotFound
      return when (p) {
        "/bundles/$INDEX_FILE" -> Route.Index
        "/bundles/events" -> Route.Events
        else -> FILE.matchEntire(p)?.let { Route.BundleFile(it.groupValues[1].toInt(), it.groupValues[2]) } ?: Route.NotFound
      }
    }

    /** `KELIVER_DEVICE_PROXY`: unset or empty is off (null); `loopback`, `all`, or one of [local]'s IP literals. */
    fun bindAddress(value: String?, local: () -> Set<InetAddress> = ::localAddresses): InetAddress? {
      val v = value?.trim().orEmpty()
      return when {
        v.isEmpty() -> null
        v == "loopback" -> RelayAccess.LOOPBACK
        v == "all" -> RelayAccess.WILDCARD
        else -> {
          val literal = v.takeIf { Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(it) || (':' in it && Regex("""^[0-9A-Fa-f:.]+$""").matches(it)) }
          val address = literal?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }
          require(address != null && address in local()) {
            "$ENV=$v is not supported: leave it unset (off), or set it to 'loopback' (the emulator), " +
              "'all' (every interface, for a phone on the same network) or one of this machine's IP addresses"
          }
          address
        }
      }
    }

    /** `KELIVER_DEVICE_PROXY_PORT`, or [relayPort] + 1. */
    fun port(value: String?, relayPort: Int): Int {
      val v = value?.trim().orEmpty()
      if (v.isEmpty()) return relayPort + 1
      val p = v.toIntOrNull()
      require(p != null && p in 1..65535 && p != relayPort) { "$PORT_ENV=$v must be a port other than the relay's ($relayPort)" }
      return p
    }

    fun localAddresses(): Set<InetAddress> = runCatching {
      NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.toSet()
    }.getOrDefault(emptySet())

    /**
     * The bundle server URLs a debug host can use for a proxy on [bound]:[port]:
     * the emulator's alias for loopback, and each LAN IPv4 address when it is
     * bound to every interface or to one.
     */
    fun urls(bound: InetAddress, port: Int, local: () -> Set<InetAddress> = ::localAddresses): List<String> {
      val hosts = when {
        bound.isLoopbackAddress -> listOf("10.0.2.2", "127.0.0.1")
        bound.isAnyLocalAddress ->
          listOf("10.0.2.2") + local().filter { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            .map { it.hostAddress }.sorted()
        bound is Inet4Address -> listOf(bound.hostAddress)
        else -> listOf("[${bound.hostAddress.substringBefore('%')}]")
      }
      return hosts.map { "http://$it:$port" }
    }

    /**
     * The relay's `GET /device-proxy` answer: off, or each URL with its debug link ([debugLink] with
     * [linkScheme]; null without one), the QR code of that link, or of the bare URL when there is no
     * link (an SVG made here), and how many event streams the proxy holds ([listening]; the relay's
     * own are its devices count).
     */
    fun statusJson(urls: List<String>?, listening: Int = 0, linkScheme: String? = null): String {
      if (urls == null) return "{\"enabled\":false,\"env\":${jsonString(ENV)}}"
      val items = urls.joinToString(",") { u ->
        val link = linkScheme?.let { debugLink(it, u) }
        val qr = runCatching { jsonString(QrCode.encode(link ?: u).toSvg()) }.getOrDefault("null") // too long: text only
        "{\"url\":${jsonString(u)},\"link\":${link?.let(::jsonString) ?: "null"},\"qrSvg\":$qr}"
      }
      return "{\"enabled\":true,\"urls\":[$items],\"listening\":$listening}"
    }

    /** The host link scheme's own grammar: `keliver-` and a package, as keliver-new-*-host.sh writes it. */
    private val LINK_SCHEME = Regex("""^keliver-[a-z][a-z0-9.-]{0,99}$""")

    /** The package rule both host scaffolders use: every screen declares one `<package>.screens`. */
    private val PACKAGE_LINE = Regex("""^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)\s*$""", RegexOption.MULTILINE)

    /**
     * The debug link scheme of the app whose screens are [screenSources] (their texts): `keliver-`
     * and the app's package (its screens' one `<package>.screens`, less `.screens`), lower case,
     * `_` as `-` — what keliver-new-production-host.sh and keliver-new-ios-host.sh build into a
     * debug host. Null unless every screen declares that same package.
     */
    fun linkScheme(screenSources: List<String>): String? {
      val pkgs = screenSources.map { PACKAGE_LINE.find(it)?.groupValues?.get(1) }.toSet()
      // Every screen: one package, and none without one (a null in the set).
      val root = pkgs.singleOrNull()?.takeIf { it.endsWith(".screens") }?.removeSuffix(".screens")
      if (screenSources.isEmpty() || root.isNullOrEmpty()) return null
      return "keliver-${root.lowercase().replace('_', '-')}".takeIf { LINK_SCHEME.matches(it) }
    }

    /**
     * ED3: the debug link a debug host opens to load bundles from [url] (a proxy URL of [urls]):
     * `<scheme>://keliver-debug/bundles?server=<url, percent-encoded>`, the shape the hosts'
     * DebugBundleLink accepts. Null for a scheme or URL not of the shapes this relay makes.
     */
    fun debugLink(scheme: String, url: String): String? {
      val m = PROXY_URL.matchEntire(url)
      if (!LINK_SCHEME.matches(scheme) || m == null) return null
      if (!linkAddress(m.groupValues[1]) || m.groupValues[2].toInt() !in 1024..65535) return null
      val encoded = url.replace(":", "%3A").replace("/", "%2F").replace("[", "%5B").replace("]", "%5D")
      return "$scheme://keliver-debug/bundles?server=$encoded"
    }

    /** What [urls] makes: http, an IPv4 or bracketed IPv6 literal, a port. */
    private val PROXY_URL = Regex("""^http://(\d{1,3}(?:\.\d{1,3}){3}|\[[0-9a-fA-F:]+]):(\d{1,5})$""")

    /**
     * Whether a debug host takes a link to [host] (a literal of [PROXY_URL]): loopback, private,
     * link-local or shared (100.64.0.0/10) IPv4, or `::1`, fc00::/7 or fe80::/10, the ranges of the
     * hosts' DebugBundleLink. A relay on a public address shows its bare URL only, with no link.
     */
    private fun linkAddress(host: String): Boolean {
      if (host.startsWith("[")) {
        // A bracketed literal is parsed, never looked up; an invalid one throws.
        val a = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        val b = a.address
        return b.size == 16 && (a.isLoopbackAddress || (b[0].toInt() and 0xfe) == 0xfc || a.isLinkLocalAddress)
      }
      val o = host.split('.').map { it.toInt() }
      if (o.any { it > 255 }) return false
      return when (o[0]) {
        127, 10 -> true
        172 -> o[1] in 16..31
        192 -> o[1] == 168
        169 -> o[1] == 254
        100 -> o[1] in 64..127
        else -> false
      }
    }
  }
}
