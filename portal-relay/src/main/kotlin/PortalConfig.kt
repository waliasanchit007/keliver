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
import java.net.URI
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val SAFE_CONFIG_NAME = Regex("[A-Za-z0-9._-]{1,128}")
private val SAFE_HTTP_METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")
private val FORBIDDEN_RECORD_HEADERS = setOf(
  "authorization",
  "proxy-authorization",
  "cookie",
  "set-cookie",
  "host",
  "connection",
  "content-length",
  "transfer-encoding",
  "upgrade",
  "forwarded",
  "x-forwarded-for",
  "x-forwarded-host",
  "x-forwarded-proto",
)

@Serializable
data class AppRuntimeMetadata(
  val keliverVersion: String,
  val widgetVersion: Int,
) {
  init {
    require(keliverVersion.isNotBlank()) { "appRuntime.keliverVersion must not be blank" }
    require(widgetVersion > 0) { "appRuntime.widgetVersion must be positive" }
  }
}

@Serializable
data class HttpRecordingUpstream(
  val baseUrl: String,
  val allowedMethods: List<String> = listOf("GET"),
  val forwardHeaders: List<String> = listOf("accept", "content-type"),
  val authEnv: String? = null,
  val authHeader: String = "Authorization",
  val authPrefix: String = "Bearer ",
) {
  init {
    val uri = runCatching { URI(baseUrl) }.getOrNull()
    require(
      uri != null &&
        uri.isAbsolute &&
        uri.scheme.equals("https", ignoreCase = true) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null &&
        uri.rawQuery == null &&
        uri.rawFragment == null,
    ) {
      "httpRecording upstream baseUrl must be an absolute HTTPS URL without user-info, query, or fragment"
    }
    val host = uri!!.host
    val ipv4Literal = host.split('.').size == 4 &&
      host.split('.').all {
        it.toIntOrNull() in 0..255
      }
    require(':' !in host && !ipv4Literal) {
      "httpRecording upstream baseUrl must use a DNS hostname, not an IP literal"
    }
    require(allowedMethods.isNotEmpty()) { "httpRecording allowedMethods must not be empty" }
    require(allowedMethods.all { it == it.uppercase() && it in SAFE_HTTP_METHODS }) {
      "httpRecording allowedMethods may contain only ${SAFE_HTTP_METHODS.sorted()}"
    }
    require(allowedMethods.distinct().size == allowedMethods.size) {
      "httpRecording allowedMethods must be unique"
    }
    require(forwardHeaders.all { it == it.lowercase() && it !in FORBIDDEN_RECORD_HEADERS }) {
      "httpRecording forwardHeaders must be lowercase and non-sensitive"
    }
    require(forwardHeaders.distinct().size == forwardHeaders.size) {
      "httpRecording forwardHeaders must be unique"
    }
    require(authEnv == null || SAFE_CONFIG_NAME.matches(authEnv)) {
      "httpRecording authEnv must be a simple environment-variable name"
    }
    require(authHeader.isNotBlank() && authHeader.lowercase() !in FORBIDDEN_RECORD_HEADERS - "authorization") {
      "httpRecording authHeader is invalid"
    }
    require(authHeader.lowercase() in setOf("authorization", "x-api-key", "x-auth-token")) {
      "httpRecording authHeader must be Authorization, X-Api-Key, or X-Auth-Token"
    }
    require('\r' !in authPrefix && '\n' !in authPrefix) {
      "httpRecording authPrefix must not contain line breaks"
    }
  }
}

@Serializable
data class HttpRecordingConfig(
  val allowedOrigins: List<String> = emptyList(),
  val fixtureTtlDays: Int = 30,
  val additionalSensitiveKeys: List<String> = emptyList(),
  val upstreams: Map<String, HttpRecordingUpstream> = emptyMap(),
) {
  init {
    require(fixtureTtlDays in 1..365) { "httpRecording.fixtureTtlDays must be in 1..365" }
    require(allowedOrigins.distinct().size == allowedOrigins.size) {
      "httpRecording.allowedOrigins must be unique"
    }
    allowedOrigins.forEach { origin ->
      val uri = runCatching { URI(origin) }.getOrNull()
      require(
        uri != null &&
          uri.isAbsolute &&
          uri.scheme in setOf("http", "https") &&
          uri.host in setOf("localhost", "127.0.0.1", "::1") &&
          uri.rawPath.isNullOrEmpty() &&
          uri.rawQuery == null &&
          uri.rawFragment == null,
      ) {
        "httpRecording.allowedOrigins must be exact loopback HTTP(S) origins"
      }
    }
    require(
      additionalSensitiveKeys.all {
        it.isNotBlank() && it == it.lowercase() && it.matches(Regex("[a-z0-9_-]{1,64}"))
      },
    ) {
      "httpRecording.additionalSensitiveKeys must be lowercase key names"
    }
    require(additionalSensitiveKeys.distinct().size == additionalSensitiveKeys.size) {
      "httpRecording.additionalSensitiveKeys must be unique"
    }
    require(upstreams.keys.all(SAFE_CONFIG_NAME::matches)) {
      "httpRecording upstream IDs must use letters, digits, '.', '_', or '-'"
    }
  }
}

/**
 * Compiled component preview: the generated adapters file. [out] is a `.kt`
 * path inside the per-app editor's wasm sources, relative to the repo (it
 * must stay inside it); [packageName] its package ("" = the root package);
 * [valName] the `Map<String, CompiledComponent>` the app's AppPreviewEntry
 * returns from `compiledComponents`. [sameModule] = the components compile in
 * the editor's own module, so `internal` ones can be called too.
 */
@Serializable
data class CompiledComponentsConfig(
  val out: String,
  val packageName: String = "",
  val valName: String = "AppCompiledComponents",
  val sameModule: Boolean = false,
) {
  init {
    require(out.endsWith(".kt")) { "compiledComponents.out must be a .kt file: $out" }
    require(valName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "compiledComponents.valName must be a Kotlin identifier: $valName" }
    require(packageName.isEmpty() || packageName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*"))) {
      "compiledComponents.packageName must be a Kotlin package name: $packageName"
    }
  }
}

/**
 * MS4-28: the app's generated `@ScreenState` registry (`dev.keliver.nav.ScreenStateRegistry`).
 * [out] is a `.kt` path relative to the repo (it must stay inside it), in the module that
 * compiles the screens, so `internal` state functions can be called, and outside every directory
 * the relay watches (screens, components, flows, tokens, logic); [packageName] its package,
 * required (a public registry in the root package would clash with any other); [valName] the
 * registry's name.
 */
@Serializable
data class ScreenStateRegistryConfig(
  val out: String,
  val packageName: String,
  val valName: String = "AppScreenStates",
) {
  init {
    require(out.endsWith(".kt")) { "screenStateRegistry.out must be a .kt file: $out" }
    require(valName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "screenStateRegistry.valName must be a Kotlin identifier: $valName" }
    require(packageName.isNotBlank()) {
      "screenStateRegistry.packageName is required: the generated registry's package (for example \"app.generated\")"
    }
    require(packageName.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*"))) {
      "screenStateRegistry.packageName must be a Kotlin package name: $packageName"
    }
  }
}

/**
 * NF2: one more engine's compile of the app's bundle ([PortalConfig.engineTargets]): the Gradle
 * task that compiles and signs it (with the same signing block, which names the engine in the
 * signed manifest from the modules' bytecode), and the directory it writes, relative to the repo.
 */
@Serializable
data class EngineTarget(
  val publishTask: String,
  val publishOutput: String,
) {
  init {
    require(publishTask.isNotBlank() && publishOutput.isNotBlank()) { "an engineTargets entry needs a publishTask and a publishOutput" }
    require(!publishOutput.startsWith("/") && publishOutput.split('/').none { it == ".." }) {
      "an engineTargets publishOutput must be inside the repository: $publishOutput"
    }
  }
}

@Serializable
private data class RuntimeMetadataResponse(
  val appRuntime: AppRuntimeMetadata?,
)

/**
 * Separability groundwork: everything the portal-server needs to know about
 * the app repo it serves, read from keliver.portal.json at the repo root.
 * Every field defaults to this repo's layout, so the file is optional here
 * and REQUIRED only for a future split-out app repo.
 */
@Serializable
data class PortalConfig(
  val port: Int = 8077,
  val screensDir: String = "portal-app-lib/src/jsMain/kotlin/screens",
  /**
   * C1: app-owned reusable components ("molecules"). Null = a `components`
   * directory that is a SIBLING of [screensDir] (so old config files stay valid
   * and new repos get it for free). Set explicitly to relocate.
   */
  val componentsDir: String? = null,
  val publishTask: String = ":portal-published-guest:compileDevelopmentZipline",
  val publishOutput: String = "portal-published-guest/build/zipline/Development",
  /**
   * Document store location. **Null (the default) means "one store per app,
   * derived from the repo path"** — see [storeDir].
   *
   * It used to default to the literal `~/.keliver-portal`, a MACHINE-GLOBAL
   * directory shared by every app on the machine. Two apps then shared one
   * store, and both of the store's own invariants turned destructive:
   *
   *   * `bootScan` retires store mirrors whose `.kt` is missing from THIS
   *     app's screens dir, so starting app B deleted app A's documents;
   *   * with both running, app B's `/screens` listed app A's screens, and
   *     opening one materialised app A's screen as a `.kt` (plus its
   *     `Compiled_*.kt`) inside app B's source tree.
   *
   * An explicit value is still honoured — it is the supported way to place the
   * store — but a store records the repo that owns it and refuses to serve a
   * different one.
   */
  val store: String? = null,
  /**
   * P3-12 live-presenter preview: logic dirs to watch (null = a `logic` sibling
   * of screensDir), the gradle task that rebuilds the per-app editor, where its
   * dist lands, and where SUCCESSFUL builds are promoted for serving (the
   * last-known-good copy an http server should serve).
   */
  val logicDirs: List<String>? = null,
  /** #13 F1: flow declarations (flow{} DSL). Null = a `flows` sibling of [screensDir]. */
  val flowsDir: String? = null,
  /**
   * K2: EXTRA directories (scanned recursively) holding design-token
   * constants (`object C { const val Ink = … }`). The screens and components
   * dirs are always scanned; null/empty = only those.
   */
  val tokensDirs: List<String>? = null,
  /**
   * The per-app editor build. EMPTY = this app has no editor of its own, so
   * the relay does not attempt a preview build at all and the bundled generic
   * editor is served instead.
   *
   * These used to default to `:web-spike:…` — THIS repo's dogfood editor.
   * Every consumer inherited that, and since `web-spike` does not exist in
   * their build, the relay reported `project 'web-spike' not found` and a red
   * "preview build failed" chip from the first second of their first run.
   * Keliver's own `keliver.portal.json` now sets these explicitly; the default
   * is the case a consumer is actually in.
   */
  val previewBuildTask: String = "",
  val previewDist: String = "",
  val previewServeDir: String = "build/portal-editor-live",
  /**
   * #16 H1: app-owned, reviewed HTTP replay fixtures. The resolved directory
   * must stay inside the repository and the relay never writes it in replay
   * mode.
   */
  val httpFixturesDir: String = "portal-fixtures/http",
  /** #16 H2: reviewed outbound targets. Still inert without PORTAL_HTTP_RECORD=1. */
  val httpRecording: HttpRecordingConfig? = null,
  /**
   * K4: explicit version of the app/device runtime this editor is previewing.
   * Never infer this from Gradle: catalogs, BOMs, and composite substitution
   * can make the editor's resolved version differ from the app's target.
   */
  val appRuntime: AppRuntimeMetadata? = null,
  /**
   * K5: image hosts the editor canvas may load through the relay's
   * `/preview-asset` pass-through (exact host names, e.g. `img.example.com`;
   * no scheme, port, path or wildcard). Empty = off. Preview only — devices
   * load images themselves.
   *
   * Refused: `localhost` and `*.localhost`, single-label names, IP literals in
   * any form (IPv6; IPv4 dotted, short-dotted, decimal, octal or hex — by the
   * WHATWG URL rule, any name whose last label is all digits or `0x` hex), so
   * no entry names the relay's own machine or network by address. A numeric
   * label elsewhere is fine (`1.bp.blogspot.com`, `0.gravatar.com`). What a listed name resolves to in DNS
   * is trusted, not checked: listing a host says its DNS is trusted.
   */
  val previewAssetHosts: List<String> = emptyList(),
  /**
   * Compiled component preview (docs/COMPILED_COMPONENT_PREVIEW.md): where the
   * relay writes the per-app editor's generated component adapters before
   * each preview build. Null = off (opaque components preview as placeholders).
   */
  val compiledComponents: CompiledComponentsConfig? = null,
  /**
   * MS4-28 (docs/PORTAL_USAGE.md, "Named states"): where the relay writes the app's generated
   * `@ScreenState` registry before each preview build; `ScreenStateRegistryKt <app-dir> --check`
   * fails when the checked-in file is stale. Null = off.
   */
  val screenStateRegistry: ScreenStateRegistryConfig? = null,
  /**
   * NF2 (docs/DEVICE_HOST.md, "Engines"): more compile outputs for each release, one per QuickJS
   * engine other than the one [publishTask] compiles for (QuickJS bytecode loads only on the engine
   * that compiled it). `keliver-publish` builds [publishTask] and then each of these, all signed for
   * the same sequence, and publishes them as one release: a `v<N>/` and an index entry per engine,
   * each entry naming its engine, so each host takes the one its engine loads. Empty: one bundle.
   * The relay's own /publish (development) publishes [publishOutput] only.
   */
  val engineTargets: List<EngineTarget> = emptyList(),
  /**
   * MS4-53 slice 2 (owner decision 7): the generated groups this app ships (`core`, `coil`, `values`,
   * `icons-core`, and `material3-pickers` / `material3-overlays` when its hosts were scaffolded with
   * `--pickers` / `--overlays`, which write this entry). `GET /compose-catalog` serves only these groups'
   * editor metadata, so the editor offers no widget the app's hosts cannot draw. Null: the default set
   * (`ComposeCatalog.DEFAULT_APP_GROUPS`: core, coil, values, icons-core).
   */
  val composeGroups: List<String>? = null,
  /** The port `keliver-portal` serves the editor on; null: [port] + 19 (8096 beside 8077). */
  val editorPort: Int? = null,
  /**
   * More pages on this machine that may use the relay, by exact origin (`http://localhost:3000`): the
   * relay answers a web page only when it is the editor ([EditorOrigins]). For an editor served some
   * other way than by `keliver-portal` or `keliver-dev.sh`. Loopback origins only.
   */
  val editorOrigins: List<String> = emptyList(),
) {
  init {
    require(editorPort == null || editorPort in 1..65535) { "editorPort must be a port number (1-65535), not $editorPort" }
    editorOrigins.forEach { origin ->
      require(RelayAccess.originAllowed(origin)) {
        "editorOrigins entries must be exact loopback origins, like http://localhost:3000 (no path): $origin"
      }
    }
    composeGroups?.let { groups ->
      require(groups.none { it.isBlank() } && groups.distinct().size == groups.size) { "composeGroups must be distinct group names: $groups" }
    }
    require(engineTargets.map { it.publishOutput }.distinct().size == engineTargets.size && engineTargets.none { it.publishOutput == publishOutput }) {
      "engineTargets must each have a publishOutput of their own, other than publishOutput's"
    }
    previewAssetHosts.forEach { host ->
      require(isPreviewAssetHost(host)) {
        "previewAssetHosts entries must be lowercase multi-label DNS host names (no scheme, port, path, " +
          "wildcard, IP literal, numeric or hex last label, or localhost): $host"
      }
    }
    require(previewAssetHosts.distinct().size == previewAssetHosts.size) { "previewAssetHosts must be unique" }
  }
}

private val PREVIEW_ASSET_HOST = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$")

private val HEX_LABEL = Regex("^0x[0-9a-f]*$")

/**
 * A [PortalConfig.previewAssetHosts] entry: a lowercase DNS name of at least
 * two labels that no URL parser reads as an IP address and that is not
 * `localhost`. The IPv4 test is the WHATWG URL standard's ("ends in a
 * number"): a host whose last label is all digits (`127.1`, `2130706433`,
 * `0177.0.0.1`) or `0x` hex (`0x7f.0.0.0x1`) is parsed as IPv4 by browsers
 * and refused here; one with a numeric label anywhere else is a name
 * (`1.bp.blogspot.com`, `0.gravatar.com`). An all-numeric name (`10.0.0.1`)
 * fails on its last label. `:`/`[` (IPv6) never match [PREVIEW_ASSET_HOST].
 */
internal fun isPreviewAssetHost(host: String): Boolean {
  if (!PREVIEW_ASSET_HOST.matches(host) || ':' in host) return false
  val labels = host.split('.')
  if (labels.size < 2) return false
  if (host == "localhost" || host.endsWith(".localhost")) return false
  val last = labels.last()
  if (last.all { it.isDigit() } || HEX_LABEL.matches(last)) return false
  return true
}

fun PortalConfig.resolvedLogicDirs(): List<String> =
  logicDirs ?: listOf(
    screensDir.substringBeforeLast('/', "").let { if (it.isEmpty()) "logic" else "$it/logic" },
  )

/** The resolved components dir: explicit [componentsDir], else a `components` sibling of screens. */
fun PortalConfig.resolvedComponentsDir(): String =
  componentsDir ?: (screensDir.substringBeforeLast('/', "").let { if (it.isEmpty()) "components" else "$it/components" })

/** K2: the extra token dirs ([PortalConfig.tokensDirs]); the screens and components dirs are scanned anyway. */
fun PortalConfig.resolvedTokensDirs(): List<String> = tokensDirs.orEmpty().filter { it.isNotBlank() }

/** The resolved flows dir: explicit [flowsDir], else a `flows` sibling of screens. */
fun PortalConfig.resolvedFlowsDir(): String =
  flowsDir ?: (screensDir.substringBeforeLast('/', "").let { if (it.isEmpty()) "flows" else "$it/flows" })

/** Resolve replay fixtures and reject paths that escape the app repository. */
fun PortalConfig.resolvedHttpFixturesDir(repoDir: File): File {
  val repo = repoDir.canonicalFile
  val fixtures = File(repo, httpFixturesDir).canonicalFile
  require(fixtures.toPath().startsWith(repo.toPath())) {
    "httpFixturesDir must stay inside the app repository: $httpFixturesDir"
  }
  return fixtures
}

fun loadPortalConfig(repoDir: File): PortalConfig {
  val f = File(repoDir, "keliver.portal.json")
  if (!f.exists()) return PortalConfig()
  return Json { ignoreUnknownKeys = true }.decodeFromString(PortalConfig.serializer(), f.readText())
}

/** The global root that per-app stores live under. */
private fun portalHome(): File = File(System.getProperty("user.home"), ".keliver-portal")

/**
 * Refusals that mean "I will not guess which store is yours".
 *
 * [IllegalStateException] so that callers written against the original
 * `claimStoreFor` contract keep working; the relay catches this one to print
 * the message instead of a stack trace.
 */
class StoreOwnershipException(message: String) : IllegalStateException(message)

/**
 * The readable half of a default store directory name.
 *
 * Defined over the basename's **UTF-8 bytes**, not its characters, because
 * three languages have to produce the same answer. Kotlin's old regex mapped
 * each UTF-16 code *unit*, Python's `isalnum()` is Unicode-aware and maps each
 * code *point*, so `café-☕` slugged as `caf----` in Kotlin and `café---` in
 * the shell mirror — the same app, two store directories. Bytes, ASCII
 * lowercasing, and collapsed runs leave nothing for them to disagree about.
 */
internal fun storeSlug(name: String): String {
  val sb = StringBuilder()
  for (byte in name.toByteArray(Charsets.UTF_8)) {
    val c = (byte.toInt() and 0xff).toChar()
    val lower = if (c in 'A'..'Z') (c.code + 32).toChar() else c
    sb.append(
      if (lower in 'a'..'z' || lower in '0'..'9' || lower == '.' || lower == '_' || lower == '-') lower else '-',
    )
  }
  val slug = sb.toString().replace(Regex("-+"), "-").trim('-')
  // "." and ".." are directory names the store root must never be given.
  return if (slug.isEmpty() || slug == "." || slug == "..") "app" else slug
}

/**
 * The hash half: 8 hex digits of SHA-256 over the app's CANONICAL path, so a
 * symlink and the real path hash identically. This half was already canonical
 * before the U25.1 fix; the slug was not.
 */
internal fun appStoreHash(repoDir: File): String {
  val abs = repoDir.absoluteFile.canonicalFile.path
  val digest = java.security.MessageDigest.getInstance("SHA-256").digest(abs.toByteArray())
  return digest.take(4).joinToString("") { "%02x".format(it) }
}

/** Stable, readable per-repo directory name: `<slug>-<8 hex of the canonical path>`. */
internal fun appStoreName(repoDir: File): String =
  "${storeSlug(repoDir.absoluteFile.canonicalFile.name)}-${appStoreHash(repoDir)}"

/** The app-side half of the binding: machine-local, uncommitted, `.gradle` is gitignored. */
internal fun storePointerFile(repoDir: File): File = File(File(repoDir, ".gradle"), "keliver-store-path")

/**
 * The app-side lock, shared with `keliver-store-recover.sh`.
 *
 * Claiming a store and writing the pointer are two writes, and the relay is not
 * the only writer: the recovery command performs the same two-sided update. A
 * lock held only by recovery commands would not serialize against a relay
 * starting at that moment, which is how a store can end up owned by an app
 * whose pointer names a different one. `mkdir` is the atomic create, so the
 * shell and the JVM can hold the same lock.
 */
internal fun storeLockDir(repoDir: File): File = File(File(repoDir, ".gradle"), "keliver-store.lock")

/**
 * Run [block] holding the app lock.
 *
 * EVERYTHING that decides or records the binding belongs inside [block] —
 * resolution included. Resolving first and locking afterwards means the store
 * this process claims can be the one a recovery replaced while it waited, and
 * it then writes that stale answer back into the pointer, undoing the recovery.
 *
 * Waits [waitMillis] for a recovery in flight, then gives up rather than
 * proceeding — a bounded wait is the point; two writers is the failure.
 *
 * THERE IS NO UNLOCKED PATH. [block] runs only while this process holds the
 * lock and has recorded its own pid in it. Every other outcome calls
 * [onUnavailable] or [onBusy], both of which return [Nothing]. An earlier
 * version ran the block anyway when the lock could not be created — which is
 * the single-writer guarantee being announced and then waived, and it waived it
 * exactly when the filesystem was behaving unusually. A missing lock directory
 * after a failed `mkdir` is a reason to TRY AGAIN (the holder released it
 * between the two syscalls), never permission to proceed.
 *
 * A read-only app tree therefore refuses to start rather than starting
 * unsynchronised. If a genuinely read-only startup is ever wanted it has to be
 * its own path that cannot claim a store or write a pointer; an unrestricted
 * fallback is not that.
 */
internal fun <T> withStoreLock(
  repoDir: File,
  waitMillis: Long = 20_000,
  onTakeover: (String) -> Unit = {},
  onWaiting: (File) -> Unit = {},
  onUnavailable: (File, String) -> Nothing,
  onBusy: (File) -> Nothing,
  afterFailedCreate: () -> Unit = {},
  afterAcquire: () -> Unit = {},
  block: () -> T,
): T {
  val lock = storeLockDir(repoDir)
  if (!runCatching {
      lock.parentFile.mkdirs()
      lock.parentFile.isDirectory
    }.getOrDefault(false)
  ) {
    onUnavailable(lock, "${lock.parentFile} could not be created, so the store lock cannot be taken")
  }
  val deadline = System.currentTimeMillis() + waitMillis
  // `mkdir` failed and the directory is not there: either the holder released
  // it in the microseconds between those two syscalls, or it cannot be created
  // at all. The first resolves on the next attempt; the second does not, so a
  // run of them is what tells the two apart.
  var vanished = 0
  var announcedWait = false
  while (true) {
    if (runCatching { lock.mkdir() }.getOrDefault(false)) break
    // Seam, no-op in production: StoreLockTest uses it to release the lock
    // between the failed mkdir and the exists() check below, which is the
    // interleaving that used to be read as "cannot create it".
    afterFailedCreate()
    if (!lock.exists()) {
      if (++vanished > 20) {
        onUnavailable(lock, "$lock cannot be created (it keeps disappearing rather than being held)")
      }
      Thread.sleep(50)
      continue
    }
    vanished = 0
    if (claimStaleLock(lock)) {
      onTakeover("portal-server: taking over $lock — the process that held it is gone")
      continue
    }
    // Say it once, the first time this start actually blocks. A process that
    // may sit here for twenty seconds should not do it silently, and it gives
    // anything driving this an observable boundary that belongs to THIS
    // process rather than to whatever JVMs happen to be on the machine.
    if (!announcedWait) {
      announcedWait = true
      onWaiting(lock)
    }
    if (System.currentTimeMillis() >= deadline) onBusy(lock)
    Thread.sleep(200)
  }

  // The marker identifies the holder. Without it nobody — including this
  // process's own cleanup — can tell whose lock this is, so a failure to write
  // it is a failure to acquire.
  // Seam, no-op in production: the marker write can only fail once the
  // directory is ours, which nothing outside the process can arrange.
  afterAcquire()

  val me = ProcessHandle.current().pid().toString()
  val pidFile = File(lock, "pid")
  // trimEnd('\n'), matching the shell's `$(cat …)`. This is an IDENTITY
  // comparison — "is this marker mine?" — not a liveness verdict, but it must
  // still agree with the shell about what the file says, or the two disagree
  // about who holds the lock. `.trim()` here would have called a
  // whitespace-padded marker ours when `lock_is_ours` would not.
  val marked = runCatching {
    pidFile.writeText(me + "\n")
    pidFile.readText().trimEnd('\n') == me
  }.getOrDefault(false)
  if (!marked) {
    runCatching {
      pidFile.delete()
      lock.delete()
    }
    onUnavailable(lock, "the holder marker in $lock could not be written")
  }

  // Release ONLY while the marker still says this process. A lock taken over
  // after a hard kill belongs to its new holder; deleting it here would be the
  // two-writers failure the lock exists to prevent.
  fun release() {
    runCatching {
      // Identity again, not liveness: release only what this process marked.
      if (pidFile.readText().trimEnd('\n') == me) {
        pidFile.delete()
        lock.delete()
      }
    }
  }
  // Best effort for a hard kill; the ordinary path releases in the finally.
  val hook = Thread { release() }
  Runtime.getRuntime().addShutdownHook(hook)
  try {
    return block()
  } finally {
    release()
    runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
  }
}

/**
 * Clear a lock whose holder is gone, so that the caller can retry `mkdir`.
 *
 * The naive form — read the pid, see it is dead, delete the directory — can
 * delete a lock a DIFFERENT contender acquired between those two steps, and
 * then there are two writers. So the takeover is CLAIMED: the `pid` file is
 * renamed aside, which exactly one contender can do, and the claim is checked
 * to still hold the dead pid that was inspected. A live holder always writes
 * its `pid` before doing anything, and a new holder can only exist after this
 * same rename removed the old marker — so a successful, content-checked claim
 * proves this is not somebody else's live lock.
 *
 * The liveness question itself is [lockHolderState]: only a positively
 * established absence returns true here. The cost of waiting is a message, the
 * cost of stealing is two writers.
 *
 * `keliver-store-recover.sh` implements the same protocol, so the shell and
 * the JVM contend correctly with each other.
 */
/**
 * What the holder marker says about its process, in three values.
 *
 * Only [HolderState.GONE] permits a takeover. An unreadable marker, a pid
 * outside the range a pid can occupy, an inspector that cannot answer, or a
 * process this one is not permitted to signal are all uncertainty — and
 * uncertainty leaves the lock alone. `keliver-store-recover.sh`'s
 * `lock_holder_state` implements the same three values on the same inputs, and
 * `StoreLockTest.theShellAndTheJvmAgreeOnEveryMarkerShape` asserts they agree.
 */
internal enum class HolderState { ALIVE, GONE, UNKNOWN }

/**
 * [selfVisible] is the inspector's own sanity probe: one that cannot find THIS
 * process cannot say anything about another, and reading its failure as "no
 * such process" is how a live holder's lock gets stolen. Injectable so the
 * "inspector cannot answer" branch is reachable on a machine where it can.
 */
internal fun lockHolderState(
  recorded: String?,
  // The probe is pid 1 AND this process. A JVM can always see its own process,
  // so probing only with it would certify an inspector that cannot see anyone
  // else's — and then read their absence as death. Under hidepid=1 that is
  // exactly what happens: /proc/<other> exists but its contents are not
  // readable, so ProcessHandle.of returns empty for a LIVE holder.
  selfVisible: Boolean = runCatching {
    ProcessHandle.of(ProcessHandle.current().pid()).isPresent && ProcessHandle.of(1L).isPresent
  }.getOrDefault(false),
): HolderState {
  // NOT trimmed. The shell reads the marker with `$(cat …)`, which strips only
  // trailing newlines, and rejects anything else non-numeric — so trimming here
  // laundered " 7 " into a pid the shell calls UNKNOWN, and if that pid were
  // absent the JVM would have taken the lock over while the shell left it
  // alone. Both sides now accept exactly [1-9][0-9]{0,9}.
  val text = recorded.orEmpty()
  if (text.isEmpty() || !text.all { it in '0'..'9' }) return HolderState.UNKNOWN
  if (text[0] == '0') return HolderState.UNKNOWN // our writer never emits one
  if (text.length > 10) return HolderState.UNKNOWN
  val pid = text.toLongOrNull() ?: return HolderState.UNKNOWN
  // A pid cannot exceed the platform's pid_t. Above that there is no process to
  // find and no way to tell "absent" from "unaskable", so it is neither.
  if (pid < 1L || pid > Int.MAX_VALUE.toLong()) return HolderState.UNKNOWN
  if (!selfVisible) return HolderState.UNKNOWN
  val handle = runCatching { ProcessHandle.of(pid) }.getOrNull() ?: return HolderState.UNKNOWN
  return if (handle.isPresent) HolderState.ALIVE else HolderState.GONE
}

internal fun claimStaleLock(lock: File, betweenCheckAndClaim: () -> Unit = {}): Boolean {
  val pidFile = File(lock, "pid")
  // trimEnd('\n') is exactly what `$(cat …)` does in the shell; anything more
  // would accept markers the shell rejects.
  val recorded = runCatching { pidFile.readText().trimEnd('\n') }.getOrNull()
    ?.takeIf { it.isNotEmpty() } ?: return false
  if (lockHolderState(recorded) != HolderState.GONE) return false

  // A seam, no-op in production: the window between deciding the holder is
  // dead and claiming the marker is exactly where a racing contender can slip
  // in, and StoreLockTest drives that interleaving through here rather than
  // hoping to hit it by timing.
  betweenCheckAndClaim()

  val claim = File(lock, "pid.stale.${ProcessHandle.current().pid()}")
  if (!runCatching { pidFile.renameTo(claim) }.getOrDefault(false)) return false
  // trimEnd('\n'), the same reader as above: two different trims of one marker
  // is the shape that produced the padded-marker divergence.
  if (runCatching { claim.readText().trimEnd('\n') }.getOrNull() != recorded) {
    // Not the marker that was inspected: put it back and wait rather than delete.
    runCatching { claim.renameTo(pidFile) }
    return false
  }
  runCatching { lock.listFiles()?.forEach { it.delete() } }
  return runCatching { lock.delete() }.getOrDefault(false)
}

/**
 * Step 4 of the contract: the first-boot default, plus the compatibility scan
 * that keeps an app that already has a store from being handed a new one.
 *
 * The hash was canonical before this change and still is, so an existing store
 * directory can differ from the name computed today only in its SLUG — an
 * app-v2/current symlink split (U25.1), or the older Kotlin/Python slug rules.
 * Rather than mint a second identity, look for any `apps` entry whose name
 * ends in `-<hash>`:
 *
 *   * none — this really is a first boot;
 *   * one  — that is this app's store whatever it is called; use it and say so;
 *   * more — the split already happened. Picking one silently is the bug being
 *     fixed, so refuse and name them.
 */
internal fun defaultStoreDir(repoDir: File, notify: (String) -> Unit = {}): File {
  val apps = File(portalHome(), "apps")
  val hash = appStoreHash(repoDir)
  val preferred = File(apps, "${storeSlug(repoDir.absoluteFile.canonicalFile.name)}-$hash")

  // The scan runs even when `preferred` exists. Returning it on sight would
  // hide exactly the case this is for: after a symlink split BOTH names exist,
  // and one of them is the canonical one — so a short-circuit would silently
  // pick it and leave the other identity, which published bundles may verify
  // against, unmentioned.
  val existing = (apps.listFiles() ?: emptyArray())
    .filter { it.isDirectory && it.name.endsWith("-$hash") }
    .sortedBy { it.name }
  return when {
    existing.isEmpty() -> preferred
    existing.size == 1 && existing.single().name == preferred.name -> preferred
    existing.size == 1 -> existing.single().also {
      notify("portal-server: using this app's existing store $it (recorded under an older name; the default is now ${preferred.name})")
    }
    else -> throw StoreOwnershipException(
      buildString {
        appendLine("portal store split: ${existing.size} stores exist for this app.")
        // FULL paths, not basenames: this message names a command whose
        // --store argument is a directory, and an operator who copies a
        // basename out of it gets "no store at one-13aa30ce". The shell
        // resolver prints realpaths for the same reason.
        existing.forEach {
          // absolutePath, not canonicalPath: the latter throws on a symlink
          // loop, and throwing from inside the constructor of the refusal would
          // replace the actionable message with a stack trace. These live
          // directly under apps/, so the two agree.
          appendLine("  - ${it.absolutePath}   identity ${publicKeyFingerprint(it)}")
        }
        appendLine("  app: ${repoDir.absoluteFile.canonicalFile.path}")
        appendLine("  the name a first boot would choose today is ${preferred.name}")
        appendLine("This happens when one app was launched through more than one path — a")
        appendLine("symlink and the real directory resolved different store names before the")
        appendLine("slug was canonicalised. Nothing has been deleted.")
        appendLine("Fix: choose the store to keep (its identity is the one your published")
        appendLine("bundles verify against) and bind this app to it:")
        appendLine("  keliver-store-recover.sh ${repoDir.absoluteFile.canonicalFile.path} --store <one of the above>")
      },
    )
  }
}

/**
 * A store's identity, safe to print: SHA-256 of the PUBLIC key, first 16 hex.
 * `keys/ed25519.priv` is never read here or anywhere that reports a conflict.
 */
internal fun publicKeyFingerprint(storeDir: File): String {
  val pub = File(storeDir, "keys/ed25519.pub")
  if (!pub.isFile) return "none yet"
  val bytes = runCatching { pub.readBytes() }.getOrElse { return "unreadable" }
  val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
  return digest.take(8).joinToString("") { "%02x".format(it) }
}

/**
 * Where this repo's documents live. The contract is docs/STORE_IDENTITY.md:
 *
 *   1. PORTAL_STORE                        (the relay handles this one)
 *   2. "store" in keliver.portal.json
 *   3. <app>/.gradle/keliver-store-path    (the binding pointer)
 *   4. ~/.keliver-portal/apps/<slug>-<hash>
 *
 * Step 3 is new here. `scripts/keliver-store-path.sh` has always documented and
 * implemented it — this function, the authority it claims to mirror, did not —
 * and that gap is U23: the pointer moves with a renamed directory, so reading
 * it is what lets a moved app still find its own identity instead of minting a
 * fresh one. Whether it may then USE it is [claimStoreFor]'s decision.
 */
fun PortalConfig.storeDir(repoDir: File, notify: (String) -> Unit = {}): File {
  // A BLANK value means "not set", exactly as `if store:` does in the mirror.
  // Without this, `{"store": ""}` took the relative-path branch and resolved to
  // `File(repoDir, "")` — the app's own source tree — while every Gradle
  // consumer went on reading ~/.keliver-portal/apps/…: one identity signing and
  // another verifying, which is the failure this contract exists to prevent.
  store?.takeIf { it.isNotBlank() }?.let { s ->
    return when {
      s.startsWith("~/") -> File(System.getProperty("user.home"), s.removePrefix("~/"))
      File(s).isAbsolute -> File(s)
      else -> File(repoDir, s)
    }
  }
  val pointer = storePointerFile(repoDir)
  if (pointer.isFile) {
    val pointed = runCatching { pointer.readText().trim() }.getOrDefault("")
    if (pointed.isNotEmpty()) return File(pointed)
  }
  return defaultStoreDir(repoDir, notify)
}

/**
 * A store belongs to one repo. The marker is created on first use and checked
 * on every start: sharing a store between repos is the defect this closes
 * (U17), so it fails fast and says how to fix it rather than silently serving
 * the wrong documents.
 *
 * Acquisition is ATOMIC. This used to be `exists()` then `writeText()`, and two
 * relays starting together against an unowned store both saw "no owner" and
 * both proceeded — a race that handed them the shared store the marker exists
 * to prevent. A concurrency test showed 16 of 16 simultaneous claimants
 * winning. `CREATE_NEW` lets exactly one create the file.
 */
fun claimStoreFor(storeDir: File, repoDir: File) {
  storeDir.mkdirs()
  val owner = File(storeDir, "owner").toPath()
  val me = repoDir.absoluteFile.canonicalFile.path

  try {
    java.nio.file.Files.newByteChannel(
      owner,
      java.nio.file.StandardOpenOption.CREATE_NEW,
      java.nio.file.StandardOpenOption.WRITE,
    ).use { it.write(java.nio.ByteBuffer.wrap((me + "\n").toByteArray())) }
    return
  } catch (_: java.nio.file.FileAlreadyExistsException) {
    // Someone owns it — possibly a winner still writing its own name.
  }

  // The winner creates the marker and writes into it as two steps, so a loser
  // can briefly observe an empty file. Wait out that window rather than
  // reporting a conflict with a blank owner.
  var theirs = ""
  repeat(40) {
    theirs = runCatching { java.nio.file.Files.readString(owner).trim() }.getOrDefault("")
    if (theirs.isNotEmpty()) return@repeat
    Thread.sleep(5)
  }

  if (theirs == me) return

  // Which refusal this is depends on how we got here. If this app's own
  // pointer names this store, the app moved (or was copied); if not, two
  // different apps are aiming at one store. Both refuse — the pointer cannot
  // tell a move from a `cp -a`, so adopting on sight would hand a copy someone
  // else's signing key — but the instruction differs, and the old one sent
  // people into U24: it told them to point "store" at the directory holding
  // their identity, which is exactly the claim being refused here.
  val pointed = runCatching {
    val f = storePointerFile(repoDir)
    f.isFile && File(f.readText().trim()).absoluteFile.canonicalFile == storeDir.absoluteFile.canonicalFile
  }.getOrDefault(false)
  val ownerExists = theirs.isNotEmpty() && File(theirs).isDirectory

  throw StoreOwnershipException(
    buildString {
      if (pointed) {
        appendLine("portal store: this app has moved.")
        appendLine("  store: $storeDir")
        appendLine("  identity: ${publicKeyFingerprint(storeDir)}")
        appendLine("  it is recorded as belonging to: ${theirs.ifEmpty { "(unknown — the marker is empty)" }}")
        appendLine("  this app is now at:             $me")
        appendLine("Nothing has been deleted, and no new signing identity has been created.")
        appendLine("The store above still holds this app's keys, documents and bundles.")
        appendLine("If this app was MOVED or RENAMED, rebind it — keys and documents are")
        appendLine("preserved and nothing is copied:")
        appendLine("  keliver-store-recover.sh $me")
        appendLine("If this is a COPY of that app and should be independent, drop the")
        appendLine("pointer it inherited and it will start its own store:")
        appendLine("  rm ${storePointerFile(repoDir)}")
      } else {
        appendLine("portal store conflict: $storeDir already belongs to another app.")
        appendLine("  owner: ${theirs.ifEmpty { "(unknown — the marker exists but is empty)" }}")
        appendLine("  this:  $me")
        appendLine("Two apps must not share one document store — the boot scan retires")
        appendLine("mirrors that do not match the app it is serving, which would delete the")
        appendLine("other app's documents, and opening a foreign screen writes its .kt into")
        appendLine("this app's source tree.")
        if (ownerExists) {
          appendLine("The recorded owner still exists on disk, so these are two live apps.")
          appendLine("Fix: remove \"store\" from this app's keliver.portal.json and let it take")
          appendLine("a store of its own, or point it at a directory this app alone uses.")
        } else {
          appendLine("The recorded owner is not on disk — but an absent path is not proof that")
          appendLine("this app is the one that left it, so the store is not reclaimed for you.")
          appendLine("If this IS that app under a new path, rebind it explicitly:")
          appendLine("  keliver-store-recover.sh $me --store $storeDir")
          appendLine("Otherwise remove \"store\" from keliver.portal.json to get a store of its own.")
        }
      }
    },
  )
}

/**
 * What a pre-relocation `~/.keliver-portal` still holds.
 *
 * Before per-app stores, everything lived in one global directory. Moving the
 * default must not make a developer's signing identity, published bundles or
 * documents look deleted — they are still on disk, just no longer the store
 * this repo uses. The relay reports them and points at the adopt route; it
 * does NOT copy them, because a global store cannot be attributed to one repo
 * without being told which.
 */
class LegacyStoreContents(val root: File) {
  val hasKeys: Boolean = File(root, "keys/ed25519.priv").isFile
  val bundles: Int = File(root, "bundles").listFiles()?.count { it.isDirectory } ?: 0
  val projects: List<String> = root.listFiles()
    ?.filter { it.isDirectory && it.name !in setOf("apps", "bundles", "keys", "kotlin") }
    ?.filter { p -> p.listFiles()?.any { it.name.endsWith(".json") } == true }
    ?.map { it.name }?.sorted() ?: emptyList()
  val anything: Boolean get() = hasKeys || bundles > 0 || projects.isNotEmpty()

  fun describe(): String = buildString {
    appendLine("portal-server: NOTE — the legacy shared store at $root still holds:")
    if (hasKeys) appendLine("    - a signing identity (keys/)")
    if (bundles > 0) appendLine("    - $bundles published bundle(s)")
    if (projects.isNotEmpty()) appendLine("    - documents for project(s): ${projects.joinToString(", ")}")
    appendLine("  This app now uses its own store, so it does not see them. Nothing was")
    appendLine("  moved or deleted. To keep using that identity and history for THIS app:")
    appendLine("    scripts/keliver-adopt-legacy-store.sh <app-dir>")
    append("  or set \"store\" in keliver.portal.json to the legacy path for the one app that owns it.")
  }
}

/** Legacy contents, or null when the store in use IS the legacy directory. */
fun legacyStoreOrNull(storeInUse: File): LegacyStoreContents? {
  val legacy = portalHome()
  if (storeInUse.canonicalFile == legacy.canonicalFile) return null
  if (!legacy.isDirectory) return null
  return LegacyStoreContents(legacy).takeIf { it.anything }
}

fun PortalConfig.runtimeMetadataJson(): String =
  Json.encodeToString(
    RuntimeMetadataResponse.serializer(),
    RuntimeMetadataResponse(appRuntime),
  )
