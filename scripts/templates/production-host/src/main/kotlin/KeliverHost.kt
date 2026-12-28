/*
 * This app's production Keliver host: everything but the screen. Scaffolded by
 * keliver-new-production-host.sh from Keliver's portal-device-android host,
 * reworked for production. Build ONE per process (the app's Application owns
 * it) and show it with KeliverScreen or KeliverView.
 *
 * - Production ONLY. Every bundle's manifest must verify against the key in
 *   src/main/assets/keliver/portal_ed25519.pub, which the build checks and
 *   compiles into BuildConfig.KELIVER_PUBLIC_KEY_HEX; the host reads that, never
 *   the merged assets (an app's or another library's asset of the same name
 *   would win the merge). Without a valid key nothing is fetched at all.
 *   There is no development path: use the tools bundle's generic development
 *   host for that (it refuses production).
 * - The bundle server and the API base are build settings (gradle.properties),
 *   not emulator addresses.
 * - HostHttp is real HTTP to YOUR API base, bound only when one is configured.
 * - The bundle lookup runs FIRST, with a short timeout, and the Treehouse app is
 *   created only once its answer is known, so there is no load attempt on an
 *   empty URL (Keliver's U28). The lookup reads <server>/bundles/index.json
 *   (BundleIndex.kt), which keliver-publish writes for any static server or
 *   CDN and the relay serves; only when that is a 404 (a relay from tools 0.3.7
 *   or earlier) does it ask the relay's /bundles/latest instead.
 *   - lookup answers: load the newest compatible bundle from the network, its
 *     manifest held to the sha256 the index gives. Once it has loaded, Zipline
 *     pins it in its cache.
 *   - lookup fails, and a bundle loaded before: start from Zipline's cache. In
 *     Zipline 1.22 the cache is used ONLY before the network and only when the
 *     FreshnessChecker accepts it; there is no fallback after a network failure.
 *     So this start, and only this one, accepts the cached bundle as fresh. That
 *     bundle is the last one that loaded from the network, and its manifest is
 *     verified again against the key before it runs. It stays in use until the
 *     next launch; the app does not move to a newer bundle while it runs.
 *   - otherwise: a "No bundle" screen.
 *   That is the network-first start policy. The default is parallel (the cached bundle loads
 *   during the lookup, shown once the lookup confirms it); KeliverConfig.startPolicy
 *   (keliver.startPolicy) can choose network-first or cache-first (the cached bundle at once; a newer one the background lookup finds at the
 *   next start, or as an update on resume or live), and a release
 *   owner can override it per channel in the index, from the next start, unless the app says
 *   keliver.startPolicyOverride=none (StartPolicy.kt; docs/DEVICE_HOST.md, "Start policy"). Under
 *   either, a start from the cache still takes updates: each loads in a new app, swapped in once it
 *   has loaded. Each start logs a `start policy:` line.
 * - The manifest must come from the bundle server's own origin.
 *
 * Rollback protection (W4, BundleIndex.kt): the host keeps the highest signed
 * sequence it has run for this key and refuses a manifest below it, or one
 * without a sequence once it has run a sequenced one, from the network and from
 * the cache. The floor rises only after a load succeeded. A reinstall or
 * "clear data" resets it, so set keliver.minSequence too: the lowest sequence
 * this build runs at all. A manifest signed for another channel, or one that
 * requires a check this host does not know, is refused as well.
 *
 * Crash rollback (WS6, CrashRollback.kt): a bundle newer than the last one that
 * proved healthy on this install is on trial until screens have shown it for
 * KeliverConfig.crashWindowMillis with no failure. A failure of its code to
 * load (not a download's), an uncaught guest exception, or the process
 * crashing while a screen shows it loading or on trial counts against it; at
 * KeliverConfig.crashThreshold failures it is set aside
 * (skipped until a newer sequence arrives) and the host goes back to the last
 * bundle that proved healthy here, from its own copy of that manifest: the one
 * bundle allowed below the floor, and only then. With none, it shows the app's
 * own view (onUnavailable, outcome crash-rollback). Reported as crash-rollback.
 *
 * Lifecycle (W2): the host owns its coroutine scope, its one Treehouse app and
 * Zipline, its SQL and HTTP hosts and its image loader, for the life of the
 * process. start() is idempotent: the first screen calls it, and the
 * Application may call it earlier to warm up: the lookup, then the code load,
 * start then (M3), before any screen asks. Screens only observe [state], so
 * a configuration change, or a second screen, never repeats the lookup or the
 * load. Once a bundle is loading, it is the one this process runs: a newer
 * bundle is picked up on the next process start. A start that created nothing
 * ("No bundle": the lookup failed and nothing was cached) is retried by the
 * next screen to call start(), by a screen that comes back to the front
 * (screenShown) and by the default unavailable screen's Try again (an app's
 * own unavailable screen calls start() itself); before it says "No bundle", a
 * lookup with nothing cached asks again after a stall (askAgain), at most
 * twice within its budget. A first load that fails falls back to the last
 * good bundle, or shows "Bundle did not load"; the same retries as for "No
 * bundle", and the next update check (a live event, a resume with on-resume
 * or live updates, or the app's own [checkForUpdate]), then look up and load
 * again in the same process.
 *
 * Updates (W5): checkForUpdate() looks up again and, after a network start,
 * applies a newer bundle in place (Zipline loads it while the old code runs;
 * a failure leaves the old one). With keliver.updates=on-resume, resumed() does
 * that when the app comes back to the foreground. With keliver.updates=live (by
 * default in a debug build; a debug build only) it also listens to the bundle
 * server's /bundles/events while a KeliverScreen is on show, so a publish
 * reaches an open app. currentBundle and events say what runs and what
 * happened. A debug build also checks when told to from adb
 * ([DEBUG_CHECK_FOR_UPDATE]).
 *
 * Reports (W6): every outcome (loaded, fell back, update applied or failed,
 * not loaded, no bundle, refused) is a KeliverReport on [reports], for the
 * app's own analytics or crash keys; with keliver.reportUrl the host also
 * POSTs it there as JSON, best effort. Nothing leaves the device otherwise.
 */
@file:OptIn(dev.keliver.leaks.RedwoodLeakApi::class)

package @@PACKAGE@@

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.cash.zipline.Call as ZiplineCall
import app.cash.zipline.CallResult
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.ZiplineService
import app.cash.zipline.loader.DefaultFreshnessCheckerNotFresh
import app.cash.zipline.loader.FreshnessChecker
import app.cash.zipline.loader.ManifestVerifier
import coil3.ImageLoader
import dev.keliver.http.HostHttpProvider
import dev.keliver.leaks.LeakDetector
import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.MemoryStateStore
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseAppFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.EmptySerializersModule
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.ByteString.Companion.decodeHex

internal const val TAG = "KeliverHost"

/** This file's logcat lines: in a release build none names a URL ([urlsForLog]). */
private object Log {
  private fun line(text: String) = urlsForLog(text, BuildConfig.DEBUG)

  fun d(tag: String, text: String) = android.util.Log.d(tag, line(text))
  fun i(tag: String, text: String) = android.util.Log.i(tag, line(text))
  fun w(tag: String, text: String) = android.util.Log.w(tag, line(text))
  fun e(tag: String, text: String) = android.util.Log.e(tag, line(text))

  /** With [e]'s stack, which prints every cause's message: for a debug build only. */
  fun e(tag: String, text: String, e: Throwable) = if (BuildConfig.DEBUG) android.util.Log.e(tag, text, e) else e(tag, text)
}

private const val PREFS = "keliver-host"
/**
 * An update in a new app: screens draw the app it replaced until the new app's content has its
 * first changes, and that app is closed once no screen draws it; but neither waits longer than this
 * (a screen that does not recompose, a content that never gets changes).
 */
internal const val SWAP_LIMIT_MILLIS = 10_000L

/** DEBUG builds only: where a bundle server set on the device is read from, under filesDir (KeliverConfig.fromBuild). */
const val DEBUG_BUNDLE_SERVER_FILE = "keliver/bundle-server"

/**
 * DEBUG builds only: "check for an update now", from the computer, without leaving the app:
 *
 *   adb shell am broadcast -a dev.keliver.debug.CHECK_FOR_UPDATE -p <applicationId>
 *
 * It runs [KeliverHost.checkForUpdate] (applying a newer bundle), not held to the 30 s between
 * on-resume checks. The receiver is registered at run time by this module's debug variant in a
 * debuggable app, never by a release build, and only a sender holding android.permission.DUMP
 * reaches it: adb's shell holds it, an installed app does not (unless someone grants it one with
 * adb shell pm grant). Every rule of an update still holds
 * (the index, the channel, the constraints, the floor, the signature).
 */
const val DEBUG_CHECK_FOR_UPDATE = "dev.keliver.debug.CHECK_FOR_UPDATE"
/** One Zipline cache per key, and one rollback floor and last-good URL with it. */
private fun cacheNameFor(publicKeyHex: String) = "keliver-production-${publicKeyHex.lowercase().take(16)}"
/** The highest signed sequence this host has run, per key (the rollback floor). */
private fun floorKey(cacheName: String) = "highestSequence-$cacheName"
/** The stored floor; a value of the wrong type (only tampering writes one) reads as unreadable, i.e. refuse all. */
private fun SharedPreferences.floor(cacheName: String): Long =
  runCatching { getLong(floorKey(cacheName), 0L) }.getOrDefault(Long.MAX_VALUE)
/** W8: the floor across every trusted key's own floor ([cacheNames]: one per key), so a rotation never lowers it. */
private fun SharedPreferences.floor(cacheNames: List<String>): Long = floorAcross(cacheNames.map { floor(it) })
/**
 * Writes [sequence] as the floor under every key in [cacheNames] that holds a
 * lower one. commit(), not apply(): a floor write lost to a kill would let an
 * older sequence run again. An unreadable floor (Long.MAX_VALUE) is never copied.
 */
private fun SharedPreferences.raiseFloor(cacheNames: List<String>, sequence: Long) {
  if (sequence == Long.MAX_VALUE) return
  val lower = cacheNames.filter { floor(it) < sequence }
  if (lower.isEmpty() && floorWritten) return
  floorWritten = edit().apply { lower.forEach { putLong(floorKey(it), sequence) } }.commit()
  if (!floorWritten) Log.w(TAG, "the rollback floor could not be written; it is written again at the next chance")
}
/** False while a raised floor is in memory only (a full disk, say): this process keeps to it, and writes it again ([raiseFloor], [writeFloorAgain]). */
@Volatile private var floorWritten = true
/** When a screen shows or hides. A commit() with nothing new still writes what an earlier one could not. */
private fun SharedPreferences.writeFloorAgain() {
  if (!floorWritten) floorWritten = edit().commit()
}
/** Start policy (StartPolicy.kt): the index's override for this host's channel, kept from the last index read, per key. */
private fun startOverrideKey(cacheName: String) = "startPolicyOverride-$cacheName"
/** Start policy: the sequence the last recorded lookup named, and the channel it was for, per key. */
private fun newestSeenKey(cacheName: String) = "newestSeenSequence-$cacheName"
private fun checkedChannelKey(cacheName: String) = "checkedChannel-$cacheName"
/** Start policy: the starts in a row that ran a stored release and ended before their lookup did ([UnfinishedStarts]), per key. */
private fun startUnfinishedKey(cacheName: String) = "startUnfinished-$cacheName"
private fun SharedPreferences.unfinishedStarts(cacheName: String) = UnfinishedStarts.decode(stringOrNull(startUnfinishedKey(cacheName)))
/** In memory now, on the disk (after whatever was applied before it) when the job ends: no start waits for it but the first guest code ([awaitStartWrite]). */
private fun SharedPreferences.writeUnfinishedStarts(cacheName: String, starts: UnfinishedStarts?, scope: CoroutineScope): Job {
  edit().putString(startUnfinishedKey(cacheName), starts?.encode()).apply()
  return scope.launch(Dispatchers.IO) {
    if (!edit().commit()) Log.w(TAG, "start policy: whether this start finished could not be written")
  }
}
/** The lookup has ended: no start in a row is unfinished. Nothing waits for the write; if the process ends first, this start counts as unfinished. */
private fun SharedPreferences.startFinished(cacheName: String, scope: CoroutineScope) {
  if (contains(startUnfinishedKey(cacheName))) writeUnfinishedStarts(cacheName, null, scope)
}
/** The write that counts this start as unfinished, until its lookup ends. */
@Volatile private var startWrite: Job? = null
/** On Zipline's thread, before a load's first guest code, which may end the process: practically always the write is long done. */
private fun awaitStartWrite() {
  startWrite?.takeUnless { it.isCompleted }?.let { runBlocking { it.join() } }
}
/** A stored value of the wrong type (only tampering writes one) reads as none. */
private fun SharedPreferences.stringOrNull(key: String): String? = runCatching { getString(key, null) }.getOrNull()
private fun SharedPreferences.longOrNull(key: String): Long? = runCatching { if (contains(key)) getLong(key, 0L) else null }.getOrNull()
/** The sequence of the last good release as recorded (null: none), read when the cache is judged: an app may start again after a newer one was recorded. */
private fun SharedPreferences.recordedSequence(cacheName: String): () -> Long? = { longOrNull(lastGoodSequenceKey(cacheName)) }
/** W6: the report URL's client: 10 s in all, nothing retried, no redirect followed. */
internal fun reportHttpClient(): OkHttpClient =
  OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).retryOnConnectionFailure(false)
    .followRedirects(false).followSslRedirects(false).build()

/**
 * W6: POSTs one report ([json]) to [url] with [client] (reportHttpClient), in the background;
 * [notSent] gets why it was not. On a connection of its own (`Connection: close`): with nothing
 * retried, a report sent on a kept connection the collector had already closed (an HTTP/1.0
 * server, or a keep-alive that ran out) was lost, and reports come in bursts (WS6's rollback
 * sends `screen-failed` and `crash-rollback` at once, moments after `loaded`).
 */
internal fun postReport(client: OkHttpClient, url: String, json: String, notSent: (String?) -> Unit) {
  runCatching {
    val request = Request.Builder().url(url).header("Connection", "close")
      .post(json.toRequestBody("application/json".toMediaType())).build()
    client.newCall(request).enqueue(object : Callback {
      override fun onFailure(call: Call, e: java.io.IOException) = notSent(e.message)
      override fun onResponse(call: Call, response: Response) = response.close()
    })
  }.onFailure { notSent(it.message) }
}

/**
 * This install's random id, for staged rollouts (W4.5): made once, kept here.
 * It leaves the device only in reports, and only when a report URL is set (W6).
 */
private const val INSTALL_ID = "installId"
private fun SharedPreferences.installId(): String =
  runCatching { getString(INSTALL_ID, null) }.getOrNull()
    // One that cannot be stored would re-roll this install's buckets every launch, and it
    // would end up in every partial rollout: use a fixed id instead (one shared bucket).
    ?: java.util.UUID.randomUUID().toString().let { if (edit().putString(INSTALL_ID, it).commit()) it else "unstored" }

/**
 * What a host is built with. [fromBuild] reads this module's build settings and
 * its checked key, both from BuildConfig: use it. A config built by hand skips
 * the build's checks of the key and of https:// in release builds; the key is
 * still decided before anything is fetched.
 * [hostVersion] is what index `minHostVersion`/`maxHostVersion` gates compare
 * with: by default the app's versionCode.
 */
class KeliverConfig(
  val bundleServer: String,
  val publicKeyHex: String?,
  val channel: String = "stable",
  val apiBaseUrl: String? = null,
  val hostVersion: Long? = null,
  val updates: KeliverUpdates = KeliverUpdates.NEXT_LAUNCH,
  val reportUrl: String? = null,
  /** W8: the NEXT signing key's public half, trusted too while a rotation is under way (docs/KEY_ROTATION.md). */
  val nextPublicKeyHex: String? = null,
  /** What guests' HostHttp requests may reach (K1); null allows every path under [apiBaseUrl]. */
  val requestPolicy: RequestPolicy? = null,
  /**
   * B1: YOUR app's own OkHttpClient (its authentication interceptor, its certificate pinning)
   * for guests' HostHttp requests, in place of a plain client. It is used for nothing else:
   * bundles, the update stream and reports never go through it. It needs a [requestPolicy]
   * (an authenticated client with no allow-list would let a guest call any path under the API
   * base as the user), checked before your interceptors and again on the wire; redirects are
   * never followed; a guest's own `Authorization`, `Proxy-Authorization` and `Cookie` headers are
   * dropped and a response's `Set-Cookie` is not handed back. Other credentials (a query
   * parameter, an API-key header) are your interceptor's to set with `header()` or to remove.
   * Without [apiBaseUrl] there is no HostHttp, and this client is unused.
   */
  val httpClient: OkHttpClient? = null,
  /**
   * B5: YOUR app's generated action bridges (Bridges.kt; docs/BRIDGE_CODEGEN_DESIGN.md), served
   * to guests. They are declared here, before the host's first lookup, so the bundle gate (B4)
   * knows which bundles this host can run, and bound before the host's own services each time
   * code loads. A list the host must not serve (a bad name, version or shape, a name twice, or
   * one of the host's own services) is refused here, as an IllegalArgumentException. The list
   * is copied: the host gates on, and binds, the bridges as they were here.
   */
  bridges: List<KeliverBridgeBinding> = emptyList(),
  /**
   * WS6, crash rollback: how many failures of one bundle on this install set it aside (a
   * code-load failure, an uncaught guest exception, or the process ending, before it proved
   * healthy); then the host goes back to the last bundle that proved healthy here, or to the
   * app's own view. 0 turns crash rollback off.
   */
  val crashThreshold: Int = DEFAULT_CRASH_THRESHOLD,
  /** WS6: how long screens show a new bundle, with no failure, before it proves healthy. */
  val crashWindowMillis: Long = DEFAULT_CRASH_WINDOW_MILLIS,
  /**
   * How this host starts (StartPolicy.kt; docs/DEVICE_HOST.md, "Start policy"): NETWORK_FIRST,
   * PARALLEL or CACHE_FIRST; null is [DEFAULT_START_POLICY]. A release owner's override in the
   * index (`keliver-publish --set-start-policy`) takes its place from the next start, unless
   * [startPolicyOverrideAllowed] is false.
   */
  val startPolicy: KeliverStartPolicy? = null,
  /** Whether the index's start policy override may change [startPolicy] (keliver.startPolicyOverride: any, or none). */
  val startPolicyOverrideAllowed: Boolean = true,
  /**
   * NF4 (cold start): GETs your first screen makes as soon as it shows, sent by the host when a
   * started process creates its first activity, so the screen's identical request finds its
   * response (HostPrefetch.kt has the rules: same request, once, within 5 s of the answer, 2xx
   * only; any non-GET or [KeliverHost.discardPrefetched] drops it). Your credentials must be ready
   * before [KeliverHost.start]. Empty: nothing is prefetched. Needs [apiBaseUrl].
   */
  prefetch: List<KeliverPrefetch> = emptyList(),
  /**
   * The lowest sequence this build of the app runs (keliver.minSequence); 0: none. A new install, or
   * one whose data was cleared, has run nothing yet, so without it any older bundle your key signed
   * would run there. Set it to the newest sequence you have published when you build a release.
   */
  val minSequence: Long = 0,
) {
  val bridges: List<KeliverBridgeBinding> = bridges.toList()
  val prefetch: List<KeliverPrefetch> = prefetch.toList()

  init {
    require(httpClient == null || requestPolicy != null) {
      "KeliverConfig: an app's own httpClient needs a requestPolicy (the paths guests may call with it)"
    }
    require(crashThreshold >= 0) { "KeliverConfig.crashThreshold: $crashThreshold is below 0 (0 turns crash rollback off)" }
    require(crashWindowMillis > 0) { "KeliverConfig.crashWindowMillis: $crashWindowMillis is not a positive duration" }
    require(minSequence >= 0) { "KeliverConfig.minSequence: $minSequence is below 0 (0: no minimum)" }
    try {
      servedBridgesOf(bridges.map { it.declared })
    } catch (e: IllegalArgumentException) {
      throw IllegalArgumentException("KeliverConfig.bridges: ${e.message}", e)
    }
  }

  companion object {
    fun fromBuild(
      context: Context,
      requestPolicy: RequestPolicy? = null,
      httpClient: OkHttpClient? = null,
      bridges: List<KeliverBridgeBinding> = emptyList(),
      crashThreshold: Int = DEFAULT_CRASH_THRESHOLD,
      crashWindowMillis: Long = DEFAULT_CRASH_WINDOW_MILLIS,
      /** keliver.startPolicy (gradle.properties) unless given here. */
      startPolicy: KeliverStartPolicy? = KeliverStartPolicy.parse(BuildConfig.KELIVER_START_POLICY),
      /** keliver.startPolicyOverride (gradle.properties) unless given here. */
      startPolicyOverrideAllowed: Boolean = parseStartPolicyOverride(BuildConfig.KELIVER_START_POLICY_OVERRIDE) ?: true,
      /** NF4: the first screen's requests to send at start (HostPrefetch.kt). */
      prefetch: List<KeliverPrefetch> = emptyList(),
      /** keliver.minSequence (gradle.properties) unless given here. */
      minSequence: Long = buildValue(context, BuildConfig.KELIVER_MIN_SEQUENCE, BuildConfig.KELIVER_RELEASE_MIN_SEQUENCE),
    ): KeliverConfig = KeliverConfig(
      bundleServer = debugBundleServer(context) ?: BuildConfig.KELIVER_BUNDLE_SERVER,
      publicKeyHex = buildValue(context, BuildConfig.KELIVER_PUBLIC_KEY_HEX, BuildConfig.KELIVER_RELEASE_PUBLIC_KEY_HEX).takeIf { it.isNotBlank() },
      channel = BuildConfig.KELIVER_CHANNEL,
      apiBaseUrl = BuildConfig.KELIVER_API_BASE_URL.takeIf { it.isNotBlank() },
      updates = when (BuildConfig.KELIVER_UPDATES) {
        "live" -> KeliverUpdates.LIVE
        "on-resume" -> KeliverUpdates.ON_RESUME
        else -> KeliverUpdates.NEXT_LAUNCH
      },
      reportUrl = BuildConfig.KELIVER_REPORT_URL.takeIf { it.isNotBlank() },
      nextPublicKeyHex = buildValue(context, BuildConfig.KELIVER_NEXT_PUBLIC_KEY_HEX, BuildConfig.KELIVER_RELEASE_NEXT_PUBLIC_KEY_HEX).takeIf { it.isNotBlank() },
      requestPolicy = requestPolicy,
      httpClient = httpClient,
      bridges = bridges,
      crashThreshold = crashThreshold,
      crashWindowMillis = crashWindowMillis,
      startPolicy = startPolicy,
      startPolicyOverrideAllowed = startPolicyOverrideAllowed,
      prefetch = prefetch,
      minSequence = minSequence,
    )
  }
}

/** WS6: crash rollback's ledger in the host's preferences, written with commit(): a lost marker would miss a crash. */
private class PrefsCrashStore(private val prefs: SharedPreferences) : CrashStore {
  // A value of the wrong type (only tampering writes one) reads as none: the empty ledger, the safe side.
  override fun read(key: String): String? = runCatching { prefs.getString(key, null) }.getOrNull()

  override fun write(values: Map<String, String?>): Boolean =
    prefs.edit().apply { values.forEach { (k, v) -> if (v == null) remove(k) else putString(k, v) } }.commit()

  override fun <T> locked(block: () -> T): T = synchronized(this) { block() }
}

/**
 * DEBUG builds only: a bundle server set on the device takes the place of keliver.bundleServer,
 * so a tunnel's new URL needs no rebuild:
 *
 *   adb shell run-as <applicationId> sh -c 'mkdir -p files/keliver && echo https://… > files/keliver/bundle-server'
 *
 * then `adb shell am force-stop <applicationId>` and start it again; delete the file to go back. It is
 * read only by this module's debug variant in a debuggable app (run-as needs one too), never by a
 * release build. It moves only where bundles come from: every
 * manifest still verifies against the embedded key, the rollback floor still holds, and the cached
 * last good bundle is used only on the origin it came from. A plain http:// server also needs a
 * build whose own server is http:// (debug cleartext is allowed only then).
 */
/**
 * A lookup request that failed because a connection STALLED or BROKE (askAgain's "stalled"): a
 * connect or read timeout (also the call's own, an InterruptedIOException), a connection refused
 * or reset (a SocketException, NoRouteToHostException included), or one closed before a response.
 * Not a TLS failure (SSLException), cleartext not permitted (UnknownServiceException), a name that
 * does not resolve, or any other error: those are the app's setup, and another try changes nothing.
 */
internal fun lookupStalled(e: Throwable): Boolean = when {
  e is javax.net.ssl.SSLException || e is java.net.UnknownServiceException || e is java.net.UnknownHostException -> false
  e is java.io.InterruptedIOException || e is java.net.SocketException || e is java.io.EOFException -> true
  e is java.io.IOException -> e.message?.startsWith("unexpected end of stream") == true
  else -> false
}

/**
 * A value of this build's BuildConfig: [debugValue] (the build type's own), except in this module's debug variant inside an app
 * that is not debuggable, where it is [releaseValue]. An app build type that falls back to the module's debug variant (a staging
 * type, matchingFallbacks) would otherwise run with the debug type's minimum sequence 0 and its development key.
 */
private fun <T> buildValue(context: Context, debugValue: T, releaseValue: T): T =
  if (debugVariantOutsideDebuggableApp(BuildConfig.DEBUG, (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)) {
    releaseValue
  } else {
    debugValue
  }

/** This module's debug variant ([debugVariant]) in an app that is not debuggable: it takes the release values ([buildValue]). */
internal fun debugVariantOutsideDebuggableApp(debugVariant: Boolean, debuggableApp: Boolean): Boolean = debugVariant && !debuggableApp

private fun debugBundleServer(context: Context): String? {
  // Both: this module's debug variant (an app build type that falls back to it, a staging build,
  // say, would have it too) AND a debuggable app, which run-as also needs.
  if (!BuildConfig.DEBUG) return null
  if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return null
  val file = java.io.File(context.filesDir, DEBUG_BUNDLE_SERVER_FILE)
  val value = runCatching { file.takeIf { it.isFile && it.length() <= 2048 }?.readText()?.trim()?.trimEnd('/') }.getOrNull()
  if (value.isNullOrEmpty()) return null
  Log.i(TAG, "bundle server from files/$DEBUG_BUNDLE_SERVER_FILE (a debug build): $value")
  return value
}

/** When a running host looks for a newer bundle by itself (W5; keliver.updates). */
enum class KeliverUpdates {
  /** Only when the process starts (the default). */
  NEXT_LAUNCH,

  /** Also when the app comes back to the foreground ([KeliverHost.resumed]), applying a newer bundle at once. */
  ON_RESUME,

  /**
   * DEBUG builds only: ON_RESUME, and also while a [KeliverScreen] is on show the
   * host listens to the bundle server's `/bundles/events` and checks on each
   * event, so a publish reaches an open app (the screen's state may restart with
   * the new code). Each update is verified as any other. A server without the
   * stream (a static one) leaves it ON_RESUME. Outside a debuggable debug build
   * it is ON_RESUME.
   */
  LIVE,
}

/** The bundle a host runs (W5): its signed sequence, and whether it came from Zipline's cache rather than the network. */
data class KeliverBundle(val sequence: Long?, val fromCache: Boolean)

/** What [KeliverHost.checkForUpdate] found. */
sealed interface KeliverUpdateCheck {
  data class UpToDate(val sequence: Long?) : KeliverUpdateCheck

  /** [applying]: loading it now; false: it applies when the process next starts. */
  data class Available(val sequence: Long, val applying: Boolean) : KeliverUpdateCheck

  data class Failed(val reason: String) : KeliverUpdateCheck
}

/**
 * One outcome, as the host reports it (W6). [outcome] is loaded, fell-back,
 * update-applied, update-failed, not-loaded, no-bundle, refused, screen-failed
 * or crash-rollback (WS6: [sequence] was set aside for failing on this install),
 * or schema-mismatch (MS4-04: [sequence] used a tag this host's schema lacks, once
 * per tag; the host ignored it);
 * [source] is network or cache (or null). [reason] is a fixed category
 * (sha256-mismatch, below-floor, set-aside, bridge-missing, bridge-shape, bridge-bind,
 * channel, app, requires, engine, too-large, malformed, signature, lookup-failed, network, config, exception, no-answer, memory-limit, other; for crash-rollback
 * what runs instead: previous-good, newer-bundle or app-view; for schema-mismatch,
 * schema-mismatch, with the tag in [detail]); [detail] is
 * the full message, for the app only: it can hold addresses, paths or URLs, so
 * [toJson], what a report URL receives, leaves it out. [installId] is the
 * random id made on the device for rollouts.
 */
data class KeliverReport(
  val installId: String,
  val channel: String,
  val hostVersion: Long?,
  val sequence: Long?,
  val source: String?,
  val outcome: String,
  val reason: String,
  val detail: String,
  val platform: String = "android",
) {
  fun toJson(): String = buildJsonObject {
    put("installId", installId)
    put("channel", channel)
    put("hostVersion", hostVersion)
    put("sequence", sequence)
    put("source", source)
    put("outcome", outcome)
    put("reason", reason)
    put("platform", platform)
  }.toString()
}

/** What happened to the bundle the host runs (W5). */
sealed interface KeliverUpdateEvent {
  /** A newer bundle loaded in place of the running one. */
  data class Applied(val sequence: Long?) : KeliverUpdateEvent

  /** A newer bundle did not load; the running one stays. */
  data class Failed(val sequence: Long, val reason: String) : KeliverUpdateEvent

  /** The newest bundle did not load at the start; the host fell back to the cached last good one. */
  data class FellBack(val reason: String) : KeliverUpdateEvent
}

/**
 * What a screen shows. Observe [KeliverHost.state] to hide the app's own chrome
 * while [Running], or to open what a screen replaced when it is [Unavailable]
 * ([KeliverScreen]'s `onUnavailable` does that for one screen).
 */
sealed interface KeliverHostState {
  /** Looking up and loading the first bundle. */
  data object Loading : KeliverHostState

  /**
   * The host cannot show a screen. [outcome] is the report's (W6): `no-bundle`
   * (the lookup failed and nothing is cached; the next screen to open looks
   * again), `refused` (the build's key or bundle server is unusable),
   * `not-loaded` (the bundle did not load, and no last good one did either;
   * the next screen to open, or the next update check, loads again),
   * `crash-rollback` (WS6: the bundle was
   * set aside for failing on this install, and none proved healthy here before
   * it; the next screen to open looks for a newer one),
   * or `screen-failed` (the code threw while screens showed it: Treehouse
   * stops it, every screen showing it and every screen opened afterwards calls
   * its `onUnavailable`, one report per screen on show; [KeliverHost.state]
   * stays [Running] until code loads again, as an update does).
   * [reason] is the report's fixed category. [title] and [message] say what
   * happened for a developer: they can name addresses and paths, so a release
   * build's [KeliverScreen] does not show them. [attempt] numbers the host's
   * unavailable outcomes in this process, so the same failure on a retry is a
   * new state, and `onUnavailable` is called for it again.
   */
  data class Unavailable(val outcome: String, val reason: String, val title: String, val message: String, val attempt: Int = 0) : KeliverHostState {
    /**
     * Whether another try can change it, so that the default screen offers Try again and a return
     * to the front tries by itself: the network or the server failed ("no bundle"), or the bundle
     * did not arrive whole ("not loaded").
     */
    internal val canTryAgain: Boolean get() = outcome == "no-bundle" || outcome == "not-loaded"
  }

  /** The bundle is running; screens show it. */
  class Running internal constructor(internal val app: TreehouseApp<PortalPresenter>) : KeliverHostState
}

class KeliverHost private constructor(context: Context, private val config: KeliverConfig) {
  private val context = context.applicationContext

  /** B5: the bridges this host serves (its app's, checked in KeliverConfig), for its own lookups and loads. */
  private val servedBridges: Map<String, HostBridge> = servedBridgesOf(config.bridges.map { it.declared })

  /** What every signed manifest is held to, whatever the index said: this build's channel and lowest sequence. */
  private val audience = BundleAudience(config.channel, config.minSequence)

  /**
   * NF2: the engine this host's Zipline links (Zipline's QuickJS release, a constant of its build:
   * reading it starts no engine, though it loads Zipline's native library, so it is read at the
   * first lookup or load, not when the host is made). Lookups take only bundles for it; loads
   * refuse any other.
   */
  @OptIn(app.cash.zipline.EngineApi::class)
  private val hostEngine: String by lazy { engineOfQuickJsVersion(app.cash.zipline.QuickJs.version) }

  /** B5: a bridge's log (the guard's failures, a binding that threw), in debug builds only. */
  private fun bridgeDebugLog(message: String) {
    if (BuildConfig.DEBUG) Log.w(TAG, "bridge: $message")
  }

  init {
    KeliverTiming.start(this.context) // debug and benchmark builds only (M0); nothing elsewhere
    if (BuildConfig.DEBUG) KeliverRoute.onDropped = { Log.w(TAG, it) }
  }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val started = AtomicBoolean(false)
  private val loaded = AtomicBoolean(false)
  private val mutableState = MutableStateFlow<KeliverHostState>(KeliverHostState.Loading)

  /** What screens show; they only observe it. */
  val state: StateFlow<KeliverHostState> = mutableState.asStateFlow()

  private val mutableResumeCheck = MutableStateFlow(false)

  /**
   * True while a check [resumed] started runs — until it finds nothing newer, or the update it
   * found is applied or fails. A screen created meanwhile waits for it ([KeliverScreen]): bound to
   * the running code first, it was drawn, then drawn again by the update (a reopen from recents
   * after the system had destroyed the screen showed the old bundle, then the new one).
   */
  val resumeCheckRunning: StateFlow<Boolean> = mutableResumeCheck.asStateFlow()

  private val mutableBundle = MutableStateFlow<KeliverBundle?>(null)

  /** The bundle running now, or null before any has loaded (W5). */
  val currentBundle: StateFlow<KeliverBundle?> = mutableBundle.asStateFlow()

  private val mutableEvents = MutableSharedFlow<KeliverUpdateEvent>(extraBufferCapacity = 16)

  /** Updates applied or failed, and fall-backs (W5). */
  val events: SharedFlow<KeliverUpdateEvent> = mutableEvents.asSharedFlow()

  private val mutableReports = MutableSharedFlow<KeliverReport>(replay = 1, extraBufferCapacity = 16)

  /** Every outcome, for the app's analytics or crash keys (W6); the newest is replayed to a new collector. */
  val reports: SharedFlow<KeliverReport> = mutableReports.asSharedFlow()

  /** For reports only (reportHttpClient). */
  private val reportClient by lazy { reportHttpClient() }
  // Read once, off the per-report path.
  private val reportInstallId by lazy { runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).installId() }.getOrDefault("unknown") }
  private val reportHostVersion by lazy { config.hostVersion ?: appVersionCode() }
  private var reportedNoBundle = false
  private val unavailableAttempts = java.util.concurrent.atomic.AtomicInteger()

  /** The host cannot show a screen: says so on [state] (W6's [outcome] and its reason) and reports it. */
  private fun unavailable(outcome: String, title: String, message: String, detail: String, sequence: Long? = null, report: Boolean = true) {
    mutableState.value = KeliverHostState.Unavailable(outcome, reportReason(outcome, detail), title, message, unavailableAttempts.incrementAndGet())
    if (!report) return
    // A retried start reports its first crash-rollback to the app's view only, as it does "no bundle".
    if (outcome == CRASH_ROLLBACK_OUTCOME) { if (reportedCrashView) return; reportedCrashView = true }
    report(outcome, sequence, detail = detail)
  }
  private var reportedCrashView = false

  /**
   * K1's routes: [app]'s UI for [route] through `launchRoute`, which can close itself through
   * [onClose] (called on the main thread); without a route, or for a guest from before K1
   * (Zipline says it has no such function), `launch()` as before.
   */
  internal fun launch(
    app: PortalPresenter,
    treehouseApp: TreehouseApp<PortalPresenter>,
    route: KeliverRoute?,
    onClose: () -> Unit,
  ): dev.keliver.treehouse.ZiplineTreehouseUi {
    val code = treehouseApp.zipline.value
    if (route == null || (code != null && code === noRouteCode)) return app.launch()
    return try {
      app.launchRoute(route.encode(), ScreenHost(onClose))
    } catch (e: app.cash.zipline.ZiplineApiMismatchException) {
      // This loaded code is not asked again (each try leaves its ScreenHost bound). Keyed on its
      // Zipline: each screen gets its own scoped proxy of the presenter, and new code is a new
      // Zipline, so nothing needs clearing when it loads.
      noRouteCode = code
      Log.w(TAG, "this bundle's guest takes no route (scaffolded before the host kit): showing its default screen")
      app.launch()
    }
  }

  /** The loaded code (its Zipline) whose guest has no launchRoute, if any. */
  @Volatile private var noRouteCode: app.cash.zipline.Zipline? = null

  private inner class ScreenHost(private val onClose: () -> Unit) : dev.keliver.hostkit.KeliverScreenHost {
    // Zipline calls in on its own dispatcher; the app's onClose runs on the main thread.
    override fun closeScreen() {
      scope.launch { runCatching(onClose).onFailure { Log.w(TAG, "onClose threw: ${failureForLog(it, BuildConfig.DEBUG)}") } }
    }
  }

  /**
   * Set when the running code threw (K1's `screen-failed`): Treehouse stops it, so a screen
   * opened afterwards would wait for code that never comes. It shows this instead, and calls its
   * onUnavailable. Cleared when code loads again (an update). Main thread.
   */
  internal val crashed = MutableStateFlow<KeliverHostState.Unavailable?>(null)

  /**
   * K1's `screen-failed`: a screen's code threw while it showed. Reported (W6), and returned as
   * that screen's state for its `onUnavailable`; [state] stays [KeliverHostState.Running], since
   * the next code load (an update) replaces the failed code. Main thread.
   */
  internal fun screenFailed(exception: Throwable): KeliverHostState.Unavailable {
    val detail = exception.message ?: exception::class.simpleName ?: "unknown error"
    val running = mutableBundle.value
    report("screen-failed", running?.sequence, running?.let { if (it.fromCache) "cache" else "network" }, detail)
    return KeliverHostState.Unavailable(
      "screen-failed", reportReason("screen-failed", detail), "This screen stopped", detail.take(300),
      unavailableAttempts.incrementAndGet(),
    ).also { crashed.value = it }
  }

  /** WS6: crash rollback's ledger for the key this host runs; set when it starts. */
  @Volatile private var crash: CrashGuard? = null

  /** WS6: the sequence of the code that loaded last, and the crash window running for it. Main thread. */
  private var codeSequence: Long? = null
  private var crashWindow: Job? = null

  /** WS6: says what a failure did. Debug builds log it loudly: a developer must not miss a set-aside bundle. */
  private fun crashLog(step: CrashStep) {
    val line = when (step) {
      CrashStep.None -> return
      is CrashStep.Counted -> "sequence ${step.sequence} failed on this install (${step.kind.text}): " +
        "${step.failures} of ${config.crashThreshold}; at ${config.crashThreshold} it is set aside"
      is CrashStep.SetAside -> "sequence ${step.sequence} SET ASIDE after ${step.failures} failures on this install " +
        "(the last: ${step.kind.text}); it runs again only when a newer sequence is published"
    }
    if (BuildConfig.DEBUG) {
      Log.e(TAG, "!!!!!!!! CRASH ROLLBACK !!!!!!!!")
      Log.e(TAG, "crash rollback: $line")
    } else {
      Log.w(TAG, "crash rollback: $line")
    }
  }

  /** WS6: reports [step] (a bundle set aside) with what runs in its place ([instead]). */
  private fun reportSetAside(step: CrashStep, instead: String) {
    if (step !is CrashStep.SetAside) return
    val detail = crashRollbackDetail(step, config.crashThreshold, instead)
    if (BuildConfig.DEBUG) Log.e(TAG, detail) else Log.w(TAG, detail)
    report(CRASH_ROLLBACK_OUTCOME, step.sequence, null, detail)
  }

  /**
   * WS6, the crash window: open while code on trial has loaded and a screen shows it. When it has
   * stayed open for crashWindowMillis with no failure, that bundle proved healthy. A screen going
   * away closes it (and clears the "not yet healthy" marker); the next screen starts it again.
   * Main thread.
   */
  private fun syncCrashWindow() {
    val guard = crash ?: return
    val sequence = codeSequence
    val open = screensShown > 0 && !codeFailed && guard.onTrial(sequence)
    if (open && crashWindow?.isActive != true) {
      guard.windowOpened(sequence)
      Log.i(TAG, "crash rollback: sequence $sequence is on trial: shown; it proves healthy after ${config.crashWindowMillis} ms on show with no failure")
      crashWindow = scope.launch {
        delay(config.crashWindowMillis)
        // A task on the guest's thread: it runs once the guest's code has returned, or was ended (then its failure is here first).
        val proved = guard.healthyOnceItAnswers(
          sequence, guestAnswers = { session?.run { withContext(app.dispatchers.zipline) {} } },
          stillRuns = { codeSequence == sequence && !codeFailed },
        )
        if (proved) {
          Log.i(TAG, "crash rollback: sequence $sequence proved healthy on this install (${config.crashWindowMillis} ms on show, no failure)")
        }
      }
    } else if (!open && crashWindow?.isActive == true) {
      crashWindow?.cancel()
      crashWindow = null
      guard.windowClosed(sequence)
    }
  }

  /** WS6: the running code threw; it never proves healthy. Cleared when code loads again. Main thread. */
  private var codeFailed = false

  /** WS6: [sequence]'s code loaded ([failed]: no, the running code threw): a window that ran was for other code. Main thread. */
  private fun resetCrashWindow(sequence: Long?, failed: Boolean = false) {
    crashWindow?.cancel()
    crashWindow = null
    codeSequence = sequence
    codeFailed = failed
    syncCrashWindow()
  }

  /**
   * Hands [outcome] to [reports] and, with a report URL, POSTs it there. Best
   * effort: a report that cannot be sent is dropped; it never blocks or fails
   * anything else.
   */
  private fun report(outcome: String, sequence: Long? = null, source: String? = null, detail: String = "") {
    // A retried start reports its first "no bundle" only.
    if (outcome == "no-bundle") { if (reportedNoBundle) return; reportedNoBundle = true }
    val r = KeliverReport(
      installId = reportInstallId,
      channel = config.channel,
      hostVersion = reportHostVersion,
      sequence = sequence,
      source = source,
      outcome = outcome,
      reason = reportReason(outcome, detail),
      detail = detail.take(300),
    )
    mutableReports.tryEmit(r)
    val url = config.reportUrl ?: return
    // Not the URL: it is the app's, and may carry what logcat should not.
    Log.d(TAG, "report: $outcome sequence=${sequence ?: "none"} reason=${r.reason.ifEmpty { "-" }}")
    postReport(reportClient, url, r.toJson()) { Log.d(TAG, "report not sent: ${refusalForLog("$it", BuildConfig.DEBUG)}") }
  }

  /** What a running app needs to look up and apply a newer bundle. Main thread only. */
  private class Session(
    val app: TreehouseApp<PortalPresenter>,
    val pinning: ManifestPinningHttpClient,
    val manifestUrls: MutableStateFlow<String>,
    val lookup: LookupContext,
    var fromCache: Boolean,
    /** Loads a manifest URL (and its index sha256) into [app] again, from the network: [loadAgain]. */
    val reload: (String, String?) -> Unit,
    /**
     * Start policy PARALLEL or CACHE_FIRST, after a start from the cache: loads an update (its
     * manifest URL and sha256) in a new app, swapped in for this one once it has loaded (Zipline
     * takes no further manifest into [app]). Null: updates go to [manifestUrls].
     */
    val loadInNewApp: ((String, String?) -> Unit)?,
    /** [app]'s events: dropped when another app takes its place. */
    val fence: LoadFence,
  ) {
    /** The first load failed, and nothing runs: the next update check loads again. */
    var notLoaded = false
    private var failedUrl: String? = null
    private var failedSha256: String? = null
    private var unloadable = false
    /** The report's reason for the load that failed. */
    var failedReason = ""
      private set

    /**
     * The first load failed for [reason]: remembers what did not load, and whether the bundle
     * itself cannot load whatever the link does. Only the floor's own refusal and Zipline's
     * signature failure count, by their exact messages: a TLS error can say "verified", and a
     * sha256 mismatch can be a stale CDN copy that refreshes.
     */
    fun markNotLoaded(reason: String) {
      notLoaded = true
      failedUrl = manifestUrls.value
      failedSha256 = failedUrl?.let(pinning::pinnedSha256)
      failedReason = reportReason("not-loaded", reason)
      unloadable = "rollback refused:" in reason || "bridge refused:" in reason || "engine refused:" in reason ||
        "compose refused:" in reason || "channel refused:" in reason || "requires refused:" in reason || "app refused:" in reason || SET_ASIDE_REFUSED in reason || ("manifest signature for key" in reason && "did not verify" in reason)
    }

    /**
     * The index still names exactly what failed (the same manifest and sha256), and the bundle
     * itself cannot load (below the floor, or its signature did not verify): fetching it again
     * cannot help, and would report the failure again. Without a sha256 (the relay's legacy
     * lookup) the bytes at that URL may have changed, so it is fetched again.
     */
    fun sameUnloadable(url: String, sha256: String?): Boolean =
      unloadable && failedSha256 != null && url == failedUrl && sha256 == failedSha256
  }
  private class LookupContext(
    val server: HttpUrl,
    val capabilities: List<String>,
    val client: OkHttpClient,
    val prefs: SharedPreferences,
    val floor: () -> Long,
    /** The key's cache name: the start policy's records are kept under it. */
    val cacheName: String,
  )

  /**
   * Start policy: what one index read says about this channel's override ([indexJson]; null: the
   * server serves no index), kept for the next start. Only a policy the host knows is kept; any
   * other value, or none, means the app's own setting.
   */
  private fun recordStartOverride(prefs: SharedPreferences, cacheName: String, indexJson: String?) {
    val override = indexJson?.let { indexStartPolicy(it, config.channel) }?.let(KeliverStartPolicy::parse)?.wireName
    if (override == prefs.stringOrNull(startOverrideKey(cacheName))) return
    prefs.edit().apply { if (override == null) remove(startOverrideKey(cacheName)) else putString(startOverrideKey(cacheName), override) }.apply()
    Log.i(TAG, "start policy: the index's override for channel ${config.channel} is now ${override ?: "none (the app's own setting)"}; it applies from the next start")
  }

  /** Start policy: the sequence a lookup named (from the index; the relay's legacy lookup names none), for the next start. */
  private fun recordSeen(prefs: SharedPreferences, cacheName: String, latest: Lookup?) {
    val sequence = latest?.sequence ?: return
    prefs.edit().putLong(newestSeenKey(cacheName), sequence).putString(checkedChannelKey(cacheName), config.channel).apply()
  }
  private var session: Session? = null
  /** The update handed to Zipline and not yet reported back: its index sequence, manifest URL, and when. */
  private class Pending(val sequence: Long, val url: String, val at: Long)
  private var pending: Pending? = null
  /** The update loading in a new app ([Session.loadInNewApp]), until it reports back: one at a time. Main thread. */
  private var updateInNewApp: AppLoad? = null
  /** Manifest URLs that failed to load as updates in this process: not tried again until the next start. */
  private val failedUpdates = mutableSetOf<String>()
  private var lastLookupAt = 0L

  private val debugReceiverRegistered = AtomicBoolean(false)

  /** Registers the debug build's [DEBUG_CHECK_FOR_UPDATE] receiver, once (a start that found nothing runs again). */
  private fun registerDebugCheckForUpdate() {
    // Both, as for the bundle server set on the device: this module's debug variant AND a debuggable app.
    if (!BuildConfig.DEBUG) return
    if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
    if (!debugReceiverRegistered.compareAndSet(false, true)) return
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(c: Context, intent: Intent) {
        Log.d(TAG, "update check requested from adb (a debug build)")
        scope.launch { checkForUpdate() }
      }
    }
    ContextCompat.registerReceiver(
      context, receiver, IntentFilter(DEBUG_CHECK_FOR_UPDATE),
      "android.permission.DUMP", null, ContextCompat.RECEIVER_EXPORTED,
    )
  }

  /** One image loader, one SQL host per host (not per composition, not per code load). */
  internal val imageLoader: ImageLoader by lazy { ImageLoader.Builder(this.context).build() }
  private val sqlHost by lazy { AndroidSqlHost(this.context) }

  /**
   * Looks up and loads the bundle, once per process; later calls do nothing, except after
   * "no bundle" or "not loaded", when the next call tries again. From any thread.
   */
  fun start() {
    registerDebugCheckForUpdate()
    watchForUiStart()
    if (!started.compareAndSet(false, true)) {
      scope.launch { tryNotLoadedAgain() } // at once on the main thread
      return
    }
    // A retried start (after "no bundle") is loading again: a screen must not act on the old failure.
    mutableState.value = KeliverHostState.Loading
    scope.launch { run() }
  }

  /** A later [start] after "not loaded" ([loadNotLoadedAgain], StartPolicy.kt). Main thread. */
  private suspend fun tryNotLoadedAgain() {
    val s = session ?: return
    loadNotLoadedAgain<KeliverHostState, KeliverHostState.Unavailable>(
      notLoaded = { s.notLoaded },
      state = { mutableState.value },
      setState = { mutableState.value = it },
      loading = KeliverHostState.Loading,
      failure = { state -> (state as? KeliverHostState.Unavailable)?.takeIf { it.canTryAgain } },
      nextAttempt = { it.copy(attempt = unavailableAttempts.incrementAndGet()) },
      onThrown = { Log.w(TAG, "trying again: ${loadFailureForLog(it, BuildConfig.DEBUG)}") },
      loadAgain = { loadAgain(s) },
    )
  }

  /**
   * Whether screens may show the host's own text (it can name addresses and paths): this
   * module's debug variant AND a debuggable app. An app build type that falls back to the
   * module's debug variant (a staging build, say) is not enough.
   */
  val showsDeveloperText: Boolean =
    BuildConfig.DEBUG && (this.context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

  private suspend fun run() {
    // Decided BEFORE any fetch: no valid key, no network, no bundle.
    val trust = decideProductionTrust(config.publicKeyHex, config.nextPublicKeyHex)
    if (trust is ProductionTrust.Refused) {
      Log.e(TAG, "refusing to load: ${trust.message}")
      unavailable("refused", "Refusing to load", trust.message, detail = trust.message)
      return
    }
    trust as ProductionTrust.Verified
    // Only a debug build's BuildConfig can hold that key (build.gradle).
    if (BuildConfig.KELIVER_DEBUG_KEY && config.publicKeyHex == BuildConfig.KELIVER_PUBLIC_KEY_HEX) {
      Log.w(TAG, "a debug build: it trusts the key in src/debug/keliver/portal_ed25519.pub, not this app's key")
    }
    Log.d(TAG, "verifying manifests with portal-ed25519 ${trust.publicKeyHex.take(8)}…${trust.publicKeysHex.getOrNull(1)?.let { " and the next key ${it.take(8)}…" } ?: ""}; updates ${config.updates.name.lowercase().replace('_', '-')}")
    // Each key under its own name, and the first under portal-ed25519 too (W8,
    // BundleIndex.kt: trustedSignatures).
    val verifier = ManifestVerifier.Builder().apply {
      trustedSignatures(trust.publicKeysHex).forEach { (name, key) -> addEd25519(name, key.decodeHex()) }
    }.build()
    // One Zipline cache per key. Zipline verifies its pinned manifest before it
    // tries the network, and throws if that fails; a cache shared across a key
    // change would hold a manifest the new key cannot verify, and no bundle
    // would load, online or not. The old key's cache stays on disk, unused.
    // (Claimed in create(), so a second host for this key fails there.)
    val cacheName = cacheNameFor(trust.publicKeyHex)
    // The rollback floor is kept under every trusted key, and read as the highest
    // (W8): a host that trusts the next key carries the floor over to it.
    val floorNames = trust.publicKeysHex.map(::cacheNameFor)

    val okhttp = OkHttpClient()
    // A server with a user, query or fragment is refused too: the host appends its own paths, and a
    // config built by hand (or a debug override) skipped the build's checks.
    val server = config.bundleServer.toHttpUrlOrNull()
      ?.takeIf { it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }
    if (server == null) {
      Log.w(TAG, "refusing to load: the bundle server '${config.bundleServer}' is not an http(s) URL without a user, query or fragment")
      unavailable("refused", "Refusing to load", "The bundle server '${config.bundleServer}' is not a URL.", detail = "the bundle server is not a URL")
      return
    }
    val apiBase = config.apiBaseUrl?.takeIf { it.isNotBlank() }?.toHttpUrlOrNull()
    // NF4: the guests' HostHttp, one for the process; the app's declared first requests go out
    // through it at the first activity's creation (watchForUiStart), while the bundle loads
    // (HostPrefetch.kt).
    if (apiBase != null) hostHttp(okhttp, apiBase).startPrefetch(scope)
    else if (config.prefetch.isNotEmpty()) Log.w(TAG, "KeliverConfig.prefetch is set but there is no API base: nothing is prefetched")
    // Advertise only what this host really provides: the bundle lookup uses it
    // to pick a compatible bundle.
    val capabilities = buildList {
      add(dev.keliver.portal.sql.HOST_SQL_CAPABILITY)
      if (apiBase != null) add(dev.keliver.capabilities.HOST_HTTP_CAPABILITY)
    }

    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    // Before anything reads the last good release's record: an older version of the app may have written since (LastGoodStore.kt).
    prefs.dropForeignLastGoodParts(cacheName)
    // Set once a bundle has loaded from the network, so it says Zipline's cache
    // holds one. Only a saved URL on the CURRENT bundle server's origin counts;
    // after an update that moved the server, the old one is ignored.
    // NF2: and only one this host's engine loaded (an app update to another engine keeps the old
    // cache, which it would refuse): otherwise nothing is cached, and the start is network-first.
    // Nor one this build is too new for (keliver.minSequence is above everything this install ran).
    val lastGood = lastGoodForMinimum(
      lastGoodForEngine(
        prefs.getString(lastGoodKey(cacheName), null)?.takeIf { sameOrigin(it.toHttpUrlOrNull(), server) },
        prefs.stringOrNull(lastGoodEngineKey(cacheName)),
        hostEngine,
      ) { Log.i(TAG, it) },
      prefs.floor(floorNames),
      audience.minSequence,
    ) { Log.i(TAG, it) }
    // Read when each manifest arrives, not once here: a restart after a crash
    // must see a floor raised since this host started.
    val floor = { prefs.floor(floorNames) }
    prefs.raiseFloor(floorNames, floor())
    // WS6: crash rollback's ledger, per key as the floor is. A "not yet healthy" marker the last
    // process left set means it ended while a new bundle loaded or showed: one more failure.
    val crash = CrashGuard(PrefsCrashStore(prefs), cacheName, config.crashThreshold, android.os.Process.myPid(), System::currentTimeMillis) { Log.w(TAG, it) }
    this.crash = crash
    crash.screens(screensShown > 0) // main thread: a screen may already be waiting for code
    val startStep = crash.atStart(::lastExitCrashed)
    crashLog(startStep)
    // Short timeouts: offline, this decides how long the app waits before it
    // starts from the cache. Each lookup gives its calls only what is left of
    // LOOKUP_BUDGET_MILLIS (lookupBundle).
    val lookupClient = okhttp.newBuilder()
      .connectTimeout(5, TimeUnit.SECONDS)
      .callTimeout(LOOKUP_BUDGET_MILLIS, TimeUnit.MILLISECONDS)
      .build()
    // What the index's constraints are checked against (W4.5), and what is set aside (WS6).
    val facts = HostFacts(prefs.installId(), config.hostVersion ?: appVersionCode(), floor(), servedBridges, setAside = crash.setAside(), engine = hostEngine)
    val lookup = LookupContext(server, capabilities, lookupClient, prefs, floor, cacheName)
    lastLookupAt = SystemClock.elapsedRealtime()
    // WS6: the floor's own bundle is set aside, so go back to the newest that proved healthy here.
    // Known before the lookup: a kept rollback bundle is something to start from, so that start does not wait.
    val back = keptForEngine(crash.rollbackTo(floor()), hostEngine, audience) { Log.w(TAG, it) }
    val lookUp = suspend {
      // Nothing cached and nothing kept: a lookup that stalls is "No bundle", so it asks again within its budget.
      withContext(Dispatchers.IO) { lookupBundle(lookupClient, server, capabilities, facts, onIndex = { recordStartOverride(prefs, cacheName, it) }, nothingCached = lastGood == null && back == null) }
        .also { recordSeen(prefs, cacheName, it) }
    }
    // Start policy (StartPolicy.kt): decided before the lookup, from what earlier lookups left.
    val policy = effectiveStartPolicy(config.startPolicy, prefs.stringOrNull(startOverrideKey(cacheName)), config.startPolicyOverrideAllowed)
    val rollbackWhy = crashRollbackReason(crash, startStep, floor())
    val earlier = prefs.unfinishedStarts(cacheName).atStart(::lastExitCrashed)
    val unfinished = earlier.askFirst
    val choice = chooseStart(
      StartFacts(
        policy, cached = lastGood != null, crashRollback = rollbackWhy != null, channel = config.channel,
        checkedChannel = prefs.stringOrNull(checkedChannelKey(cacheName)), newestSeen = prefs.longOrNull(newestSeenKey(cacheName)), floor = floor(),
        crashRollbackWhy = rollbackWhy, storedSequence = prefs.longOrNull(lastGoodSequenceKey(cacheName)),
        unfinished = unfinished,
      ),
    )
    Log.i(TAG, choice.logLine(policy))
    if (lastGood != null && choice.mode != KeliverStartPolicy.NETWORK_FIRST) {
      Log.d(TAG, "starting from the cached bundle (last loaded from $lastGood); rollback floor ${floor()}")
      // Beside the load, which begins at once: only its first guest code waits for the write (awaitStartWrite).
      startWrite = prefs.writeUnfinishedStarts(cacheName, earlier.oneMore(android.os.Process.myPid(), System.currentTimeMillis()), scope)
      // As the "lookup failed" start below: the cached bundle, held to the key, the floor and set-aside
      // sequences; and, when Zipline's cache misses or refuses it and Zipline fetches its manifest from
      // the network, to the sha256 recorded when it last loaded (null: not recorded, the floor only).
      // A PARALLEL start confirms the cache against that same sha256, so what it shows is what it
      // compared with the index; a cache-first start shows nothing other than the recorded bytes either.
      val recordedSha256 = prefs.stringOrNull(lastGoodShaKey(cacheName))
      val http = ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), lastGood, recordedSha256, floor, crash, hostEngine, audience = audience) { servedBridges }
      // One factory (so one Zipline cache) for this start's apps: the cached one, and each one a
      // newer release loads in (the one a PARALLEL lookup names, or an update).
      val factory = appFactory(verifier, cacheName, http)
      val cached = AcceptCachedBundle(floor, crash, servedBridges, hostEngine, audience, expected = prefs.recordedSequence(cacheName))
      // After a start from the cache, Zipline takes no further manifest into that app: an update
      // (on resume, live, checkForUpdate) loads in a new app, swapped in once it has loaded; when it
      // fails, the running one stays (checkForUpdate).
      val loadInNewApp = { url: String, sha256: String? ->
        http.pin(url, sha256)
        var update: AppLoad? = null
        update = startTreehouse(
          prefs, factory, cacheName, floorNames, okhttp, http, apiBase, url, DefaultFreshnessCheckerNotFresh, lookup, fallback = null,
          held = true,
          besideALiveApp = true,
          onKept = { loaded ->
            val u = checkNotNull(update)
            if (updateInNewApp === u) updateInNewApp = null
            if (loaded) {
              swapIn(u)
            } else {
              u.settle() // the update's failure, as checkForUpdate reports one
              u.drop()
            }
          },
        )
        updateInNewApp = update
      }
      if (choice.mode == KeliverStartPolicy.CACHE_FIRST) {
        startTreehouse(prefs, factory, cacheName, floorNames, okhttp, http, apiBase, lastGood, cached, lookup, fallback = null, loadInNewApp = loadInNewApp)
        // In the background: what it finds applies from the next start (or as an update, on resume or live).
        val latest = lookUp()
        prefs.startFinished(cacheName, scope)
        val newer = latest?.sequence?.takeIf { it > floor() }
        Log.i(TAG, "start policy: cache-first: the background lookup " + if (newer != null) "found sequence $newer; it loads at the next start" else "found nothing newer")
        return
      }
      // PARALLEL: the cached release loads now, in an app of its own, shown once the lookup confirms
      // it or fails (with no fall-back, as network-first's start from the cache has none).
      val held = checkNotNull(
        startTreehouse(prefs, factory, cacheName, floorNames, okhttp, http, apiBase, lastGood, cached, lookup, fallback = null, held = true, loadInNewApp = loadInNewApp),
      )
      val latest = lookUp()
      prefs.startFinished(cacheName, scope)
      latest?.let { http.indexNamed(it.manifestUrl, it.manifestSha256, it.sequence) }
      val (step, why) = afterParallelLookup(latest?.manifestUrl, latest?.manifestSha256, lastGood, recordedSha256)
      // What the lookup named and why it may run here (index sequence, channel, host version), as
      // network-first's "loading" line says it: a confirmed cache loads nothing more to say it.
      val named = if (step == ParallelStep.SHOW_CACHED && latest != null) ": ${latest.manifestUrl} (${latest.source})" else ""
      Log.i(TAG, "start policy: parallel: $why$named")
      when (step) {
        ParallelStep.SHOW_CACHED -> {
          // If the shown load fails before any code ran (its refetched manifest refused on the
          // recorded sha256, say), the named release loads from the network, as network-first's would.
          held.retryFromNetwork(retryAfterShownCache(step, latest?.manifestUrl, latest?.manifestSha256))
          held.show()
        }
        ParallelStep.LOAD_NAMED -> {
          // Closed: nothing of it shows, and nothing it did counts (LoadFence). The named release
          // loads in a new app, as network-first loads it, with the W5 fall-back to the cached bundle.
          held.drop()
          val named = checkNotNull(latest)
          Log.d(TAG, "loading ${named.manifestUrl} (${named.source}); rollback floor ${floor()}")
          http.pin(named.manifestUrl, named.manifestSha256)
          startTreehouse(prefs, factory, cacheName, floorNames, okhttp, http, apiBase, named.manifestUrl, DefaultFreshnessCheckerNotFresh, lookup, fallback = lastGood)
        }
      }
      return
    }
    val latest = lookUp()
    prefs.startFinished(cacheName, scope)
    when {
      latest != null -> {
        Log.d(TAG, "loading ${latest.manifestUrl} (${latest.source}); rollback floor ${floor()}")
        reportSetAside(startStep, CRASH_TO_NEWER)
        val http = ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), latest.manifestUrl, latest.manifestSha256, floor, crash, hostEngine, indexSequence = latest.sequence, audience = audience) { servedBridges }
        // A failed load falls back to the cached last good bundle, if there is one (W5).
        startTreehouse(prefs, appFactory(verifier, cacheName, http), cacheName, floorNames, okhttp, http, apiBase, latest.manifestUrl, DefaultFreshnessCheckerNotFresh, lookup, fallback = lastGood)
      }
      back != null -> {
        Log.w(TAG, "crash rollback: sequence ${crash.setAside()} is set aside; starting from sequence ${back.sequence}, the newest that proved healthy on this install (its kept manifest)")
        reportSetAside(startStep, crashGoingBackTo(back.sequence))
        // From Zipline's cache when it holds that very bundle; otherwise from the kept manifest, never the network.
        val http = ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), back.manifestUrl, null, floor, crash, hostEngine, audience = audience) { servedBridges }
        http.pinLocal(back)
        startTreehouse(prefs, appFactory(verifier, cacheName, http), cacheName, floorNames, okhttp, http, apiBase, back.manifestUrl, AcceptCachedBundle(floor, crash, servedBridges, hostEngine, audience, expected = { back.sequence }), lookup, fallback = null)
      }
      crash.floorSetAside(floor()) -> {
        // Nothing this install ran before the set-aside bundle is left: the app's own view.
        // Reported only when the bundle was set aside at this start (L1): the start that set it
        // aside reported it, so a release owner counts one report per set-aside, not one per start.
        val setAsideNow = startStep as? CrashStep.SetAside
        val detail = setAsideNow?.let { crashRollbackDetail(it, config.crashThreshold, CRASH_TO_APP_VIEW) }
          ?: "crash rollback: sequence ${crash.setAside()} is set aside on this install; $CRASH_TO_APP_VIEW"
        Log.w(TAG, detail)
        unavailable(CRASH_ROLLBACK_OUTCOME, "Set aside", detail.take(300), detail = detail, sequence = crash.setAside(), report = setAsideNow != null)
        // Nothing was created: the next screen to start() looks for a newer bundle.
        started.set(false)
      }
      lastGood != null -> {
        Log.d(TAG, "lookup failed; starting from the cached bundle (last loaded from $lastGood); rollback floor ${floor()}")
        reportSetAside(startStep, crashGoingBackTo(null))
        // Guarded too: when the cache is refused or empty, Zipline goes on to fetch
        // lastGood from the network, and a lookup that failed proves nothing about
        // that server (it may have failed the lookup on purpose).
        val http = ManifestPinningHttpClient(BoundedZiplineHttpClient(okhttp), lastGood, null, floor, crash, hostEngine, audience = audience) { servedBridges }
        startTreehouse(prefs, appFactory(verifier, cacheName, http), cacheName, floorNames, okhttp, http, apiBase, lastGood, AcceptCachedBundle(floor, crash, servedBridges, hostEngine, audience, expected = prefs.recordedSequence(cacheName)), lookup, fallback = null)
      }
      else -> {
        reportSetAside(startStep, CRASH_TO_APP_VIEW)
        unavailable("no-bundle", "No bundle", "No compatible bundle at $server, and none loaded before.", detail = "the lookup failed and nothing is cached")
        // Nothing was created, so the next screen to start() may look again.
        started.set(false)
      }
    }
  }

  /**
   * WS6: whether the process [pid], which set the "not yet healthy" marker (or was counted as an
   * unfinished start, [UnfinishedStarts]) at [markedAt] (epoch ms), ended in a crash, from the system's record of exactly that process (Android 11+,
   * ApplicationExitInfo, matched by pid and, unless the clock was set back, not older than the
   * marker: [exitOfTheMarked]): a Java or native crash,
   * an ANR or a failed start count, and so does a low-memory kill while it was in the foreground
   * (the marker is only set while a screen shows, and a foreground app is the last the system
   * kills for memory, so that is most likely the bundle's own memory; iOS counts its jetsam kills
   * too). A force-stop, a user's swipe or a low-memory kill in the background do not. Null when
   * the system cannot say (before Android 11, a marker without a pid, or no record of that
   * process, as after a reboot): the marker alone counts then.
   */
  private fun lastExitCrashed(pid: Int, markedAt: Long): Boolean? {
    if (Build.VERSION.SDK_INT < 30 || pid <= 0) return null
    return runCatching {
      val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return null
      val me = android.app.Application.getProcessName()
      val exits = am.getHistoricalProcessExitReasons(context.packageName, pid, 4).filter { it.pid == pid && it.processName == me }
      val exit = exitOfTheMarked(exits, markedAt) { it.timestamp } ?: return null
      when (exit.reason) {
        android.app.ApplicationExitInfo.REASON_CRASH,
        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
        android.app.ApplicationExitInfo.REASON_ANR,
        android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        -> true
        android.app.ApplicationExitInfo.REASON_LOW_MEMORY ->
          exit.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        else -> false
      }
    }.getOrNull()
  }

  /** This app's versionCode, for host-version gates (a library's BuildConfig has none). */
  private fun appVersionCode(): Long? = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
  }.getOrNull()

  /** The bundle to load: its manifest URL, the sha256 the index holds it to (null from the relay's legacy lookup), and where it came from. */
  private class Lookup(val manifestUrl: String, val manifestSha256: String?, val source: String, val sequence: Long? = null)

  /**
   * The newest compatible bundle on the bundle server, or null. Reads
   * bundles/index.json; on a 404 for it, asks the relay's bundles/latest.
   * Either way the manifest must be on the bundle server's own origin. Both
   * requests share one deadline, LOOKUP_BUDGET_MILLIS from now, and neither
   * answer is read past MAX_INDEX_BYTES.
   */
  private fun lookupBundle(
    okhttp: OkHttpClient,
    server: HttpUrl,
    capabilities: List<String>,
    facts: HostFacts,
    /** The index's text, each time one is read (null: the server serves none), for the start policy's override. */
    onIndex: (String?) -> Unit = {},
    /** A start with nothing cached: a request that got no answer is asked again within the budget (lookupAgainAfter). */
    nothingCached: Boolean = false,
  ): Lookup? = runCatching {
    val deadline = SystemClock.elapsedRealtime() + LOOKUP_BUDGET_MILLIS
    val indexUrl = server.newBuilder().addPathSegments("bundles/index.json").build()
    val request = Request.Builder().url(indexUrl).header("Cache-Control", "no-cache").build()
    val asked = askAgain(
      nothingCached, deadline, { SystemClock.elapsedRealtime() }, { Thread.sleep(it) }, { noActiveNetwork() }, { lookupStalled(it) },
      onAskAgain = { attempt, pause, e ->
        Log.w(TAG, "bundle lookup: no answer from $server (${if (BuildConfig.DEBUG) "${e.javaClass.simpleName}: ${e.message}" else loadFailureForLog(e, false)}); nothing is cached, so asking again in $pause ms (attempt $attempt, within the lookup's $LOOKUP_BUDGET_MILLIS ms)")
      },
    ) { okhttp.newCall(request).within(deadline).execute() }
    if (asked.asked > 1) Log.i(TAG, "bundle lookup: the bundle server answered at attempt ${asked.asked}")
    asked.value.use { response ->
      if (response.code == 404) {
        Log.d(TAG, "no bundles/index.json at $server; asking bundles/latest (a relay from tools 0.3.7 or earlier)")
        onIndex(null)
        return@runCatching legacyLatest(okhttp, server, capabilities, deadline)
      }
      val body = response.boundedBody()
      if (!response.isSuccessful) {
        Log.e(TAG, "bundle index: HTTP ${response.code}")
        return@runCatching null
      }
      onIndex(body)
      val pick = pickFromIndex(body, capabilities, channel = config.channel, facts = facts).getOrElse {
        Log.e(TAG, "bundle index: ${loadFailureForLog(it, BuildConfig.DEBUG)}")
        return@runCatching null
      }
      val url = server.newBuilder().addPathSegments("bundles/${pick.manifestPath}").build()
      if (!sameOrigin(url, server)) {
        Log.e(TAG, "refusing a manifest URL off the bundle server's origin${answerForLog(": ", pick.manifestPath, BuildConfig.DEBUG)}")
        return@runCatching null
      }
      Lookup(
        url.toString(),
        pick.manifestSha256,
        "index sequence ${pick.sequence}, channel ${pick.channel} (host: ${config.channel}), host version ${facts.hostVersion}, " +
          "manifest sha256 ${pick.manifestSha256.take(12)}…",
        pick.sequence,
      )
    }
  }.onFailure {
    if (BuildConfig.DEBUG) Log.e(TAG, "bundle lookup failed", it) else Log.e(TAG, "bundle lookup failed: ${loadFailureForLog(it, false)}")
  }.getOrNull()

  /** True when the device has no active network at all (airplane mode, no route): nothing to ask again for. */
  private fun noActiveNetwork(): Boolean = runCatching {
    context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork == null
  }.getOrDefault(false)

  /** The relay's /bundles/latest, for relays that serve no index. */
  private fun legacyLatest(okhttp: OkHttpClient, server: HttpUrl, capabilities: List<String>, deadline: Long): Lookup? {
    val lookup = server.newBuilder().addPathSegments("bundles/latest")
      .addQueryParameter("widgetVersion", HOST_WIDGET_VERSION.toString())
      .addQueryParameter("caps", capabilities.joinToString(","))
      .build()
    okhttp.newCall(Request.Builder().url(lookup).build()).within(deadline).execute().use { response ->
      val body = response.boundedBody()
      if (!response.isSuccessful) {
        Log.e(TAG, "bundle lookup: HTTP ${response.code}${answerForLog(" (", body, BuildConfig.DEBUG, ")")}")
        return null
      }
      val path = parseServed(body).jsonObject["manifestUrl"]?.jsonPrimitive?.content
      if (path == null) {
        Log.e(TAG, "no compatible bundle${answerForLog(" (", body, BuildConfig.DEBUG, ")")}")
        return null
      }
      val url = server.resolve(path)
      if (!sameOrigin(url, server)) {
        Log.e(TAG, "refusing a manifest URL off the bundle server's origin${answerForLog(": ", path, BuildConfig.DEBUG)}")
        return null
      }
      return Lookup(url.toString(), null, "relay bundles/latest")
    }
  }

  /** This call, given only what is left until the lookup's [deadline] (elapsedRealtime). */
  private fun Call.within(deadline: Long): Call = apply {
    val left = deadline - SystemClock.elapsedRealtime()
    if (left <= 0) throw java.io.IOException("the bundle lookup used up its $LOOKUP_BUDGET_MILLIS ms")
    timeout().timeout(left, TimeUnit.MILLISECONDS)
  }

  /** The body as text, refused past MAX_INDEX_BYTES: at its Content-Length, or as soon as more arrives. */
  private fun Response.boundedBody(): String {
    val body = body ?: return ""
    if (body.contentLength() > MAX_INDEX_BYTES) {
      throw java.io.IOException("the answer is larger than $MAX_INDEX_BYTES bytes (Content-Length ${body.contentLength()})")
    }
    val source = body.source()
    if (source.request(MAX_INDEX_BYTES + 1)) throw java.io.IOException("the answer is larger than $MAX_INDEX_BYTES bytes")
    // JSON is UTF-8; skip a byte order mark, as ResponseBody.string() did.
    if (source.buffer.size >= 3 && source.buffer[0] == 0xEF.toByte() && source.buffer[1] == 0xBB.toByte() && source.buffer[2] == 0xBF.toByte()) {
      source.buffer.skip(3)
    }
    return source.buffer.readUtf8()
  }

  private fun sameOrigin(url: HttpUrl?, server: HttpUrl): Boolean =
    url != null && url.scheme == server.scheme && url.host == server.host && url.port == server.port

  /** NF4: the app's declared first requests (HostPrefetch.kt); null when it declared none. */
  private val prefetched: PrefetchedRequests? = config.prefetch.takeIf { it.isNotEmpty() }?.let { declared ->
    PrefetchedRequests(declared, now = SystemClock::elapsedRealtime, log = { if (BuildConfig.DEBUG) Log.d(TAG, "prefetch: $it") })
  }

  /**
   * NF4: drops every prefetched response not taken yet (KeliverConfig.prefetch; HostPrefetch.kt).
   * Call it when the user signs in, signs out or changes, so a screen never gets an answer fetched
   * for another session. (A request other than a GET through HostHttp does the same by itself.)
   * From any thread.
   */
  fun discardPrefetched() {
    prefetched?.discard("the app called discardPrefetched()")
  }

  private val uiWatched = AtomicBoolean(false)

  /**
   * NF4 (M2): the declared requests go out only when this process starts toward a screen: at its
   * first activity's creation (onActivityPreCreated, Android 10+; onActivityCreated before that).
   * A process started for a push, a job, a boot or a broadcast that shows nothing sends none.
   * That costs the prefetch the time between the Application's onCreate and the first activity's
   * (less than the 359 ms from the process start to Activity.onCreate on the A12, NF0); the guest
   * asks about 1 s after that, so the answer is normally there first. A start() called after
   * the first activity was created (or a process restored straight into a deep screen) prefetches
   * at the next activity's creation, which can cost one unused GET.
   */
  private fun watchForUiStart() {
    val prefetched = prefetched ?: return
    if (!uiWatched.compareAndSet(false, true)) return
    val app = context as? android.app.Application ?: run {
      Log.w(TAG, "KeliverConfig.prefetch: the context is not the Application, so a start toward a screen cannot be told apart: nothing is prefetched")
      return
    }
    app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
      private fun uiStarting() {
        prefetched.uiStarting()
        app.unregisterActivityLifecycleCallbacks(this)
      }
      override fun onActivityPreCreated(activity: android.app.Activity, savedInstanceState: Bundle?) = uiStarting()
      override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: Bundle?) = uiStarting()
      override fun onActivityStarted(activity: android.app.Activity) = Unit
      override fun onActivityResumed(activity: android.app.Activity) = Unit
      override fun onActivityPaused(activity: android.app.Activity) = Unit
      override fun onActivityStopped(activity: android.app.Activity) = Unit
      override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: Bundle) = Unit
      override fun onActivityDestroyed(activity: android.app.Activity) = Unit
    })
  }

  @Volatile private var sharedHostHttp: OkHttpHostHttp? = null

  /**
   * The guests' HostHttp: one for the process (run() makes it before any app, so every app's code
   * load binds the same one and the first request finds what NF4's prefetch sent). The app's own
   * client (B1) only here; the bundles keep the host's plain one.
   *
   * Memoized with the FIRST run's [okhttp]: a retried start (after "no bundle") makes a new plain
   * client in run() that this ignores. That is harmless (the plain client holds no state of its
   * own), and it keeps one HostHttp, and so the prefetch, for the process.
   */
  @Synchronized
  private fun hostHttp(okhttp: OkHttpClient, apiBase: HttpUrl): OkHttpHostHttp {
    sharedHostHttp?.let { return it }
    val made = config.httpClient?.let { OkHttpHostHttp(it, apiBase, config.requestPolicy, appOwnsCredentials = true, prefetched = prefetched) }
      ?: OkHttpHostHttp(okhttp, apiBase, config.requestPolicy, prefetched = prefetched)
    sharedHostHttp = made
    return made
  }

  /** The apps' factory: its Zipline cache (one per key), and [ziplineHttp], the pinning client. */
  private fun appFactory(verifier: ManifestVerifier, cacheName: String, ziplineHttp: ManifestPinningHttpClient): TreehouseApp.Factory =
    TreehouseAppFactory(
      context = context,
      httpClient = ziplineHttp,
      manifestVerifier = verifier,
      embeddedFileSystem = null,
      embeddedDir = null,
      cacheName = cacheName,
      cacheMaxSizeInBytes = 50L * 1024L * 1024L,
      concurrentDownloads = 4,
      stateStore = MemoryStateStore(),
      leakDetector = LeakDetector.none(),
      hostProtocolFactory = LINE_HOST_PROTOCOL_FACTORY,
    )

  /**
   * A start from the cache at [url]: when Zipline's cache does not hold the recorded release ([AcceptCachedBundle]
   * refuses another), its manifest comes from the one crash rollback keeps of it, else from the server; with neither,
   * the bundle did not load, and is tried again as after any failed load. Call it after the pin of [url].
   */
  private fun serveRecorded(prefs: SharedPreferences, cacheName: String, http: ManifestPinningHttpClient, url: String, crash: CrashGuard) {
    http.serveStored(url) {
      keptAsStored(keptForEngine(crash.kept(), hostEngine, audience), prefs.longOrNull(lastGoodSequenceKey(cacheName)), prefs.stringOrNull(lastGoodShaKey(cacheName)))
        ?.also { Log.i(TAG, "Zipline's cache does not hand over sequence ${it.sequence}: it starts from its kept manifest") }
    }
  }

  /**
   * An update loaded in a new app ([KeliverHost.Session.loadInNewApp]) takes the running app's
   * place: the running one's events stop counting now, and it is closed once no screen draws it
   * ([retire]). Main thread.
   */
  private fun swapIn(next: AppLoad) {
    val old = session
    old?.fence?.drop()
    next.show()
    old?.let { retire(it.app) }
  }

  /** How many screens draw each app ([drawing]). Main thread. */
  private val drawn = HashMap<TreehouseApp<PortalPresenter>, Int>()
  /** Apps an update replaced, not closed yet. Main thread. */
  private val retiring = HashSet<TreehouseApp<PortalPresenter>>()

  /**
   * A screen draws [app] ([KeliverScreen]: after an update swapped a new app in, the old one until
   * the new one's content has its first changes); call what this returns when it no longer does.
   * Main thread.
   */
  internal fun drawing(app: TreehouseApp<PortalPresenter>): () -> Unit {
    drawn[app] = (drawn[app] ?: 0) + 1
    var released = false
    return {
      if (!released) {
        released = true
        val left = (drawn[app] ?: 1) - 1
        if (left > 0) drawn[app] = left else drawn.remove(app)
        if (left <= 0 && app in retiring) scope.launch { closeRetired(app, "no screen draws it now") }
      }
    }
  }

  /** [app] was replaced: closed once no screen draws it, and after SWAP_LIMIT_MILLIS at most. Main thread. */
  private fun retire(app: TreehouseApp<PortalPresenter>) {
    retiring += app
    if ((drawn[app] ?: 0) == 0) {
      scope.launch { closeRetired(app, "no screen draws it") }
      return
    }
    scope.launch {
      delay(SWAP_LIMIT_MILLIS)
      closeRetired(app, "a screen still drew it after $SWAP_LIMIT_MILLIS ms")
    }
  }

  private fun closeRetired(app: TreehouseApp<PortalPresenter>, why: String) {
    if (!retiring.remove(app)) return
    Log.d(TAG, "the app an update replaced is closed: $why")
    app.close()
  }

  private fun startTreehouse(
    prefs: SharedPreferences,
    factory: TreehouseApp.Factory,
    cacheName: String,
    floorNames: List<String>,
    okhttp: OkHttpClient,
    ziplineHttp: ManifestPinningHttpClient,
    apiBase: HttpUrl?,
    manifestUrl: String,
    freshness: FreshnessChecker,
    lookup: LookupContext,
    fallback: String?,
    /**
     * Not the host's app yet: a PARALLEL start's cached load, until its lookup is done, or an
     * update loading in a new app, until it has loaded. Its code loads now, but nothing shows, and
     * its outcome and crash records wait until the caller shows it ([AppLoad.show]) or drops it
     * ([AppLoad.drop]) (the [AppLoad] this returns; null when not held).
     */
    held: Boolean = false,
    /** Held while another app is the host's (an update in a new app): it writes no crash record until shown ([LoadFence.codeStarts]). */
    besideALiveApp: Boolean = false,
    /** A held load's outcome is in ([StartHold]): true when it loaded. Main thread. */
    onKept: ((loaded: Boolean) -> Unit)? = null,
    /** Start policy PARALLEL or CACHE_FIRST: how an update after a start from the cache loads ([Session.loadInNewApp]). */
    loadInNewApp: ((String, String?) -> Unit)? = null,
  ): AppLoad? {
    val floor = lookup.floor
    if (freshness is AcceptCachedBundle) serveRecorded(prefs, cacheName, ziplineHttp, manifestUrl, checkNotNull(this.crash))
    val flow = MutableStateFlow(manifestUrl)
    // One checker for the app's life, switched for the fall-back (W5): Treehouse
    // reads the spec's checker each time it (re)starts its loader.
    val freshnessSwitch = SwitchableFreshness(freshness)
    var fellBack = false
    // A PARALLEL start's confirmed cached load: what loads from the network if it fails (AppLoad.retryFromNetwork).
    var retryFromNetwork: Pair<String, String>? = null
    // A held app's first outcome, kept (main thread); and its events, kept until it is shown,
    // never acted on once it is dropped (M2: a dropped app counts toward nothing).
    val hold = StartHold(held, onKept)
    val fence = LoadFence(held, { block -> scope.launch { block() } }, besideALiveApp = held && besideALiveApp)
    // B5: what each app binding bound, from this app's EventListener (one per app, so that two
    // apps loading at once never mix their binds).
    val bridgeBinds = BridgeBindRecorder()
    lateinit var app: TreehouseApp<PortalPresenter>
    // KeliverSpec (KeliverLine.kt): from the 0.5 line it hands the guest this host's features (HostFeatures.kt).
    val spec = object : KeliverSpec<PortalPresenter>() {
      override val name = "keliver-production"
      override val manifestUrl = flow
      override val serializersModule = EmptySerializersModule()
      override val freshnessChecker: FreshnessChecker = freshnessSwitch

      override suspend fun bindServices(treehouseApp: TreehouseApp<PortalPresenter>, zipline: Zipline) {
        // B5: the app's own bridges first, each checked to bind exactly its declared name; then
        // the host's services, so that no binding can stand in for one of them.
        // A held app's calls out wait until it shows, and fail unsent when it is dropped (CallGates.kt).
        if (config.bridges.isNotEmpty()) {
          val main = if (held) GatedDispatcher(Dispatchers.Main, fence.calls) else Dispatchers.Main
          val bridgeScope = KeliverBridgeScope(zipline, main, ::bridgeDebugLog)
          val load = currentCoroutineContext()[Job]
          bindAppBridges(config.bridges, bridgeBinds, ::bridgeDebugLog, { load?.isCancelled == true }) { it.bind(bridgeScope) }
        }
        zipline.bind<HostSqlDriver>("HostSqlDriver", sqlHost)
        if (apiBase == null && config.httpClient != null) Log.w(TAG, "KeliverConfig.httpClient is set but there is no API base: no HostHttp")
        if (apiBase != null) {
          val hostHttp = hostHttp(okhttp, apiBase)
          zipline.bind<HostHttpProvider>("HostHttp", if (held) GatedHostHttp(hostHttp, fence.calls) else hostHttp)
        }
        KeliverTiming.bindServices(zipline) // KeliverTrace, in debug and benchmark builds only (M0)
      }

      override fun create(zipline: Zipline): PortalPresenter = zipline.take("PortalPresenter")
    }
    // WS6: crash rollback's ledger (run() set it before creating this app).
    val crash = checkNotNull(this.crash)
    // WS6: back to the bundle that proved healthy here, into this app: from Zipline's cache when it
    // holds that very one, otherwise from its kept manifest (never the network); stop() then start(),
    // as the fall-back does.
    val rollBack = { kept: KeptBundle ->
      freshnessSwitch.current = AcceptCachedBundle(floor, crash, servedBridges, hostEngine, audience, expected = { kept.sequence })
      ziplineHttp.pinLocal(kept)
      app.stop()
      flow.value = kept.manifestUrl
      app.start()
    }
    // A code load succeeded (main thread; for a PARALLEL start's first load, once released).
    fun codeLoaded(sequence: Long?, url: String?) {
      val first = !loaded.getAndSet(true)
      resetCrashWindow(sequence)
      // url is null for a load from the cache. After one, Zipline takes no
      // further manifest; after a network load it does.
      mutableBundle.value = KeliverBundle(sequence, fromCache = url == null)
      session?.fromCache = url == null
      val p = pending
      if (p != null && url == p.url) {
        pending = null
        Log.d(TAG, "update applied: sequence $sequence")
        mutableResumeCheck.value = false
        mutableEvents.tryEmit(KeliverUpdateEvent.Applied(sequence))
        report("update-applied", sequence, "network")
      } else if (first) {
        report("loaded", sequence, if (url == null) "cache" else "network")
      }
    }
    // A code load failed (main thread; for a PARALLEL start's first load, once released).
    fun codeLoadFailed(reason: String, step: CrashStep) {
      if (loaded.get()) {
        // The running bundle stays: it is what runs in place of one set aside now.
        reportSetAside(step, crashGoingBackTo(mutableBundle.value?.sequence))
        syncCrashWindow() // its own trial goes on, if the update had taken it over (CrashGuard)
        // An update that did not load: the running bundle stays (Zipline only
        // swaps on success), and this URL is not tried again in this process.
        val p = pending ?: return
        pending = null
        failedUpdates += p.url
        Log.d(TAG, "update failed: sequence ${p.sequence} did not load${reasonForLog(reason, BuildConfig.DEBUG)}; the running bundle stays")
        mutableResumeCheck.value = false
        mutableEvents.tryEmit(KeliverUpdateEvent.Failed(p.sequence, reason))
        report("update-failed", p.sequence, "network", reason)
        return
      }
      // WS6: set aside before anything ran: back to the bundle that proved healthy here.
      val back = if (step is CrashStep.SetAside) keptForEngine(crash.rollbackTo(floor()), hostEngine, audience) { Log.w(TAG, it) } else null
      if (back != null) {
        reportSetAside(step, crashGoingBackTo(back.sequence))
        rollBack(back)
      } else if (retryFromNetwork != null && step !is CrashStep.SetAside) {
        // A PARALLEL start's confirmed cached release did not load: the release the index named, from
        // the network, held to the index's sha256, as network-first loads it (once).
        val (url, sha256) = checkNotNull(retryFromNetwork)
        retryFromNetwork = null
        Log.w(TAG, "start policy: parallel: the cached release did not load${reasonForLog(reason, BuildConfig.DEBUG)}; loading $url from the network, as network-first would")
        freshnessSwitch.current = DefaultFreshnessCheckerNotFresh
        ziplineHttp.pin(url, sha256)
        app.stop()
        flow.value = url
        app.start()
      } else if (fallback != null && !fellBack) {
        fellBack = true
        reportSetAside(step, crashGoingBackTo(null))
        mutableEvents.tryEmit(KeliverUpdateEvent.FellBack(reason))
        report("fell-back", detail = reason)
        Log.d(TAG, "the bundle did not load; falling back to the cached last good bundle (last loaded from $fallback)")
        freshnessSwitch.current = AcceptCachedBundle(floor, crash, servedBridges, hostEngine, audience, expected = prefs.recordedSequence(cacheName))
        ziplineHttp.pinFallback(fallback)
        serveRecorded(prefs, cacheName, ziplineHttp, fallback, crash)
        // stop() then start(): after a failed first load the app is still
        // "starting", which restart() would leave alone.
        app.stop()
        flow.value = fallback
        app.start()
      } else if (step is CrashStep.SetAside) {
        session?.markNotLoaded(reason)
        val detail = crashRollbackDetail(step, config.crashThreshold, CRASH_TO_APP_VIEW)
        if (BuildConfig.DEBUG) Log.e(TAG, detail) else Log.w(TAG, detail)
        unavailable(CRASH_ROLLBACK_OUTCOME, "Set aside", detail.take(300), detail = detail, sequence = step.sequence)
      } else {
        session?.markNotLoaded(reason)
        unavailable("not-loaded", "Bundle did not load", reason.take(300), detail = reason)
      }
    }
    app = factory.create(
      appScope = scope,
      spec = spec,
      // Remember a manifest URL only once code has loaded for it from the
      // network. A load from the cache reports no URL, so it changes nothing.
      // Raise the rollback floor to the sequence that just ran: Zipline verified
      // this manifest's signature, and so its metadata, before loading it.
      eventListenerFactory = LoggingEventListenerFactory(
        // WS6: a verified bundle's code begins to evaluate: a new bundle goes on trial, its marker written first.
        // (The listener runs this through the fence: a held app's waits until it shows.)
        onReady = { sequence -> crash.loadStarting(sequence) },
        onSuccess = { sequence, url ->
          fence.run {
            ziplineHttp.loadDone()
            crashed.value = null // new code: no longer the code that threw
            KeliverTiming.mark("code")
            // WS6: kept (as it loaded from the network) to come back to once it proves healthy.
            crash.loaded(sequence, url, url?.let(ziplineHttp::servedManifest))
          }
          // A held app's outcome waits until it shows; a dropped app's changes nothing.
          scope.launch {
            if (fence.live) hold.onOutcome(loaded = true) { codeLoaded(sequence, url) }
          }
        },
        // Zipline found the manifest unchanged: nothing to apply.
        onSkipped = {
          scope.launch {
            if (!fence.live) return@launch
            val p = pending ?: return@launch
            pending = null
            Log.d(TAG, "update skipped: ${p.url} is the running manifest")
          }
        },
        onLoaded = { url, release ->
          // With the sha256 of the very manifest bytes Zipline verified and loaded (none served: none kept).
          val sha256 = ziplineHttp.servedSha256(url)
          // NF2: with the engine that loaded it; NF5 H0: with the release's identity as this load saw it
          // (its sequence and module digest, ReleaseIdentity.kt), in one committed edit (LastGoodStore.kt).
          val written = prefs.writeLastGood(cacheName, url, sha256, hostEngine, release)
          if (!written) Log.w(TAG, "the last good bundle's record was not written (sequence ${release.sequence ?: "none"})")
        },
        onSequence = { sequence ->
          val floor = prefs.floor(floorNames)
          if (sequence > floor || !floorWritten) {
            // Committed before this returns: Zipline has already pinned this bundle,
            // and a floor write lost to a kill would let the previous sequence run again.
            prefs.raiseFloor(floorNames, sequence)
            Log.d(TAG, "rollback floor raised: $floor -> $sequence")
          }
        },
        // Before any code ran: fall back to the cached last good bundle once (W5),
        // the same way a start with a failed lookup uses it (the floor holds, and
        // Zipline verifies the cached manifest against the key again). Otherwise a
        // failed load would leave the screen blank; say so instead.
        // WS6: step is what the failure did to the bundle on trial (a load whose code failed counts;
        // a download, the network, the signature or the floor does not: CodeLoadProgress).
        // [count] counts it (once): at once for the host's app, when it shows for a held one, never
        // for a dropped one.
        onFailed = { reason, count ->
          scope.launch {
            if (!fence.live) return@launch
            hold.onOutcome(loaded = false) {
              val step = count()
              crashLog(step)
              codeLoadFailed(reason, step)
            }
          }
        },
        // WS6: the running code threw (Treehouse stops it). Before it proved healthy, that counts;
        // at the threshold the host goes back to the bundle that proved healthy here, or leaves the
        // app's own view (every screen on show has called its onUnavailable: screen-failed).
        // (The listener runs this through the fence: a held app's waits until it shows.)
        onUncaught = { step ->
          scope.launch {
            if (!fence.live) return@launch
            crashLog(step)
            resetCrashWindow(codeSequence, failed = true)
            if (step !is CrashStep.SetAside) return@launch
            val back = keptForEngine(crash.rollbackTo(floor()), hostEngine, audience) { Log.w(TAG, it) }
            if (back != null) {
              reportSetAside(step, crashGoingBackTo(back.sequence))
              rollBack(back)
            } else {
              reportSetAside(step, CRASH_TO_APP_VIEW)
            }
          }
        },
        crash = crash,
        bridgeBinds = bridgeBinds,
        fence = fence,
        // MS4-04: on the main thread, as the host's other reports are made.
        reportMismatch = { sequence, source, detail ->
          scope.launch { if (fence.live) report(SCHEMA_MISMATCH_OUTCOME, sequence, source, detail) }
        },
      ),
    )
    // After a first load that failed (loadAgain): from the network this time, into the same app,
    // stop() then start() as the fall-back does.
    val reload = { url: String, sha256: String? ->
      freshnessSwitch.current = DefaultFreshnessCheckerNotFresh
      ziplineHttp.pin(url, sha256)
      app.stop()
      flow.value = url
      app.start()
    }
    val thisSession = Session(
      app, ziplineHttp, flow, lookup, fromCache = freshness is AcceptCachedBundle, reload = reload, loadInNewApp = loadInNewApp, fence = fence,
    )
    val makeTheHosts = {
      session = thisSession
      KeliverTiming.watch(this, app) // the memory profile (M5), in debug and benchmark builds only
      mutableState.value = KeliverHostState.Running(app)
    }
    // With a good bundle to fall back to, the whole load has one deadline (LOAD_BUDGET_MILLIS).
    if (fallback != null) ziplineHttp.limitLoad()
    if (!held) makeTheHosts()
    // M3: the code load starts now, not when the first screen's createContent would start it.
    app.start()
    if (!held) return null
    return AppLoad(
      // The host's app now: what it kept acts (its crash records, then its outcome).
      show = {
        makeTheHosts()
        fence.goLive()
        hold.release()
      },
      settle = {
        fence.goLive()
        hold.release()
      },
      // Closed; nothing of it shows, and nothing it did or does counts (LoadFence).
      drop = {
        fence.drop()
        hold.drop()
        app.close()
      },
      retryFromNetwork = { retryFromNetwork = it },
    )
  }

  /**
   * A held app (startTreehouse): [show] makes it the host's (its state, its session) and acts on
   * what it kept; [settle] acts on what it kept without showing it (an update that failed: the
   * running app stays, and the failure is reported as an update's); [drop] closes it. Main thread.
   */
  private class AppLoad(
    val show: () -> Unit,
    val settle: () -> Unit,
    val drop: () -> Unit,
    /** Before [show]: what loads from the network, once, if its first load fails (retryAfterShownCache); null: nothing. */
    val retryFromNetwork: (Pair<String, String>?) -> Unit,
  )

  /**
   * Looks up the newest bundle now (W5), with the same index, channel,
   * constraints and floor as the start. With [apply], and when this process
   * started from the network, a newer one is loaded in place: Zipline loads it
   * while the running code goes on, swaps it in on success ([events]: Applied)
   * and keeps the old one on failure (Failed). After a start from the cache,
   * Zipline takes no further manifest, so a newer bundle applies at the next
   * process start; except under start policy PARALLEL or CACHE_FIRST, where it
   * loads in a new app, swapped in on success (Applied), the running one kept
   * on failure (Failed). When the first load failed ("Bundle did not load"), it
   * looks up and loads again instead, whatever [apply] says ([loadAgain]):
   * then [events] gets nothing, and [state] and [reports] say how it went.
   */
  suspend fun checkForUpdate(apply: Boolean = true): KeliverUpdateCheck = withContext(Dispatchers.Main.immediate) {
    val s = session
    val running = mutableBundle.value
    if (s != null && running == null && s.notLoaded) return@withContext loadAgain(s)
    if (s == null || running == null) {
      Log.d(TAG, "update check: no bundle is running yet")
      return@withContext KeliverUpdateCheck.Failed("no bundle is running yet")
    }
    pending?.let {
      // Zipline reports every load (success, failure, unchanged); one not heard
      // of for two minutes is given up on, so a lost report cannot stop updates.
      if (SystemClock.elapsedRealtime() - it.at < 120_000) return@withContext KeliverUpdateCheck.Available(it.sequence, applying = true)
      Log.d(TAG, "update check: sequence ${it.sequence} was never reported back; looking again")
      pending = null
      // An update loading in a new app that never reported back is closed (its calls out fail
      // unsent), so that two never load at once.
      updateInNewApp?.let { u ->
        updateInNewApp = null
        Log.d(TAG, "update check: closing the new app sequence ${it.sequence} was loading in")
        u.drop()
      }
    }
    lastLookupAt = SystemClock.elapsedRealtime()
    val facts = HostFacts(s.lookup.prefs.installId(), config.hostVersion ?: appVersionCode(), s.lookup.floor(), servedBridges, setAside = crash?.setAside() ?: 0, engine = hostEngine)
    val latest = withContext(Dispatchers.IO) {
      lookupBundle(s.lookup.client, s.lookup.server, s.lookup.capabilities, facts, onIndex = { recordStartOverride(s.lookup.prefs, s.lookup.cacheName, it) })
    }
    recordSeen(s.lookup.prefs, s.lookup.cacheName, latest)
    // Whatever then loads it (here, in a new app, or as a reload) is held to this sequence with the sha256.
    latest?.let { s.pinning.indexNamed(it.manifestUrl, it.manifestSha256, it.sequence) }
    pending?.let { return@withContext KeliverUpdateCheck.Available(it.sequence, applying = true) }
    if (latest == null) {
      Log.d(TAG, "update check: the lookup failed")
      return@withContext KeliverUpdateCheck.Failed("the lookup failed")
    }
    val sequence = latest.sequence
      ?: return@withContext KeliverUpdateCheck.Failed("the bundle server serves no bundles/index.json; updates need one")
    val current = running.sequence
    // The URL Zipline already has (the running bundle, or the one it is on): it
    // would not see it again, a StateFlow does not repeat a value.
    if ((current != null && sequence <= current) || latest.manifestUrl == s.manifestUrls.value) {
      Log.d(TAG, "update check: up to date (sequence $current)")
      return@withContext KeliverUpdateCheck.UpToDate(current)
    }
    if (latest.manifestUrl in failedUpdates) {
      Log.d(TAG, "update check: sequence $sequence did not load earlier in this process; it applies at the next start")
      return@withContext KeliverUpdateCheck.Available(sequence, applying = false)
    }
    val inNewApp = s.loadInNewApp?.takeIf { s.fromCache }
    if (!apply || (s.fromCache && inNewApp == null)) {
      Log.d(TAG, "update check: sequence $sequence is available (running $current); it applies at the next start")
      return@withContext KeliverUpdateCheck.Available(sequence, applying = false)
    }
    if (inNewApp != null && updateInNewApp != null) return@withContext KeliverUpdateCheck.Available(sequence, applying = true)
    pending = Pending(sequence, latest.manifestUrl, SystemClock.elapsedRealtime())
    if (inNewApp != null) {
      // Start policy PARALLEL or CACHE_FIRST, after a start from the cache: Zipline takes no further
      // manifest into the running app, so the update loads in a new one, swapped in once it has loaded.
      Log.d(TAG, "update check: sequence $sequence is available (running $current, from the cache); applying ${latest.manifestUrl} in a new app")
      inNewApp(latest.manifestUrl, latest.manifestSha256)
      return@withContext KeliverUpdateCheck.Available(sequence, applying = true)
    }
    Log.d(TAG, "update check: sequence $sequence is available (running $current); applying ${latest.manifestUrl}")
    s.pinning.pin(latest.manifestUrl, latest.manifestSha256)
    s.manifestUrls.value = latest.manifestUrl
    KeliverUpdateCheck.Available(sequence, applying = true)
  }

  /**
   * The first load failed and nothing runs (W5's open question from a phone on a weak link: the
   * host stayed on "Bundle did not load" until the process was restarted). Looks up again and
   * loads what the index names now, from the network, into the same app. Every rule of a start
   * holds (the index, the channel, the constraints, the floor, the signature). The state is
   * [KeliverHostState.Running] again while it loads; a failure says "Bundle did not load" again.
   * It is not an update: [events] gets no Applied or Failed for it; [state] and [reports]
   * (`loaded`, or `not-loaded` again) say how it went. When the index still names the bundle
   * that failed, and it cannot load (below the floor, or its signature did not verify), it is
   * not fetched again. Main thread.
   */
  private suspend fun loadAgain(s: Session): KeliverUpdateCheck {
    lastLookupAt = SystemClock.elapsedRealtime()
    val facts = HostFacts(s.lookup.prefs.installId(), config.hostVersion ?: appVersionCode(), s.lookup.floor(), servedBridges, setAside = crash?.setAside() ?: 0, engine = hostEngine)
    val latest = withContext(Dispatchers.IO) {
      lookupBundle(s.lookup.client, s.lookup.server, s.lookup.capabilities, facts, onIndex = { recordStartOverride(s.lookup.prefs, s.lookup.cacheName, it) })
    }
    recordSeen(s.lookup.prefs, s.lookup.cacheName, latest)
    // Another check may have started it while this one looked up.
    if (session !== s || !s.notLoaded) return KeliverUpdateCheck.Failed("the bundle is already loading again")
    if (latest == null) {
      Log.d(TAG, "update check: the first bundle did not load, and the lookup failed")
      return KeliverUpdateCheck.Failed("the lookup failed")
    }
    if (s.sameUnloadable(latest.manifestUrl, latest.manifestSha256)) {
      Log.d(TAG, "update check: the first bundle did not load (${s.failedReason}), and the index still names it: not fetched again")
      return KeliverUpdateCheck.Failed("the bundle that did not load (${s.failedReason}) is still the newest")
    }
    s.notLoaded = false
    // The index's sequence for this release, held with its sha256: a manifest signed for another is refused.
    s.pinning.indexNamed(latest.manifestUrl, latest.manifestSha256, latest.sequence)
    Log.d(TAG, "update check: the first bundle did not load; loading ${latest.manifestUrl} (${latest.source})")
    mutableResumeCheck.value = false // nothing ran, so no screen waits for this check
    mutableState.value = KeliverHostState.Running(s.app)
    s.reload(latest.manifestUrl, latest.manifestSha256)
    return KeliverUpdateCheck.Available(latest.sequence ?: -1, applying = true)
  }

  /**
   * Call on the main thread when the app comes back to the foreground, after
   * [start] (the standalone host's activity does, in onResume). With
   * [KeliverUpdates.ON_RESUME] or [KeliverUpdates.LIVE] it checks for a newer
   * bundle and applies it, at most every 30 s; with NEXT_LAUNCH it does nothing.
   */
  fun resumed() {
    if (config.updates == KeliverUpdates.NEXT_LAUNCH) return
    val since = SystemClock.elapsedRealtime() - lastLookupAt
    if (since < 30_000) {
      Log.d(TAG, "update check skipped: the last lookup was ${since / 1000} s ago (at most one every 30 s)")
      return
    }
    mutableResumeCheck.value = true // before the screen being resumed composes for the first time
    scope.launch {
      val check = runCatching { checkForUpdate() }.getOrNull()
      // An update being applied clears it when it is applied or fails.
      if (!(check is KeliverUpdateCheck.Available && check.applying)) mutableResumeCheck.value = false
    }
  }

  /** Screens on show ([KeliverScreen] counts them); the live listener runs while there is one. Main thread. */
  private var screensShown = 0
  private var liveListener: Job? = null
  /** Set when the bundle server has no event stream (a static server): not asked again in this process. */
  private var liveUnsupported = false

  /** A [KeliverScreen] started showing (its lifecycle reached STARTED); it also opens a new bundle's crash window (WS6). Main thread. */
  fun screenShown() {
    screensShown++
    // "No bundle" (the lookup failed, nothing is cached, nothing was created) or "not loaded" (the
    // bundle did not arrive): a screen that comes back to the front tries again, as one composed
    // later does; the first screen's own start is not this (the state is Loading then).
    if ((mutableState.value as? KeliverHostState.Unavailable)?.canTryAgain == true) start()
    syncLiveListener()
    crash?.screens(true) // WS6: code still loading has its marker set only while a screen shows
    session?.lookup?.prefs?.writeFloorAgain()
    syncCrashWindow()
  }

  /** A [KeliverScreen] stopped showing. Main thread. */
  fun screenHidden() {
    screensShown = (screensShown - 1).coerceAtLeast(0)
    syncLiveListener()
    crash?.screens(screensShown > 0)
    session?.lookup?.prefs?.writeFloorAgain()
    syncCrashWindow()
  }

  private fun liveUpdatesAllowed(): Boolean =
    config.updates == KeliverUpdates.LIVE && !liveUnsupported && BuildConfig.DEBUG &&
      (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

  private fun syncLiveListener() {
    if (screensShown > 0 && liveUpdatesAllowed()) {
      if (liveListener?.isActive != true) liveListener = scope.launch { listenForBundles() }
    } else {
      if (liveListener?.isActive == true) Log.d(TAG, "live updates: stopped listening (no screen on show)")
      liveListener?.cancel()
      liveListener = null
    }
  }

  /**
   * Holds `/bundles/events` open and runs [checkForUpdate] on each event, until
   * cancelled (no screen on show). An event is only a nudge: what is applied is
   * what the index names and the manifest's signature allows, as on any update.
   * Checks run one at a time; events that arrive during one ask for one more.
   * Before the first bundle has loaded ("No bundle"), an event starts the host
   * again instead, so the first publish reaches the open app too; after a
   * first load that failed, the check loads again ([loadAgain]). A dropped
   * stream is retried after 2 s, doubling to 30 s; the delay goes back to 2 s
   * only once an event has arrived.
   */
  private suspend fun listenForBundles() = coroutineScope {
    val checks = Channel<Unit>(Channel.CONFLATED)
    launch {
      for (ignored in checks) {
        if (session == null) start() else runCatching { checkForUpdate() }
      }
    }
    var retryMillis = 2_000L
    while (true) {
      val server = session?.lookup?.server ?: config.bundleServer.toHttpUrlOrNull()
      if (server == null) {
        checks.close()
        return@coroutineScope
      }
      val url = server.newBuilder().addPathSegments("bundles/events").build()
      // No call timeout; the server sends a comment every 15 s, so a read that waits 45 s is a dead link.
      val client = (session?.lookup?.client ?: noSessionClient).newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build()
      val call = client.newCall(Request.Builder().url(url).header("Accept", "text/event-stream").build())
      // Cancelling this coroutine does not interrupt a blocking read; cancelling the call does.
      val canceller = launch {
        try {
          awaitCancellation()
        } finally {
          call.cancel()
        }
      }
      val outcome = try {
        runCatching { withContext(Dispatchers.IO) { readBundleEvents(call, url) { checks.trySend(Unit) } } }
      } finally {
        canceller.cancel()
      }
      ensureActive()
      val stream = outcome.getOrNull()
      if (stream == LiveStream.NOT_SERVED) {
        Log.i(TAG, "live updates: $url is not served (a static bundle server); updates apply on resume")
        liveUnsupported = true
        checks.close()
        return@coroutineScope
      }
      if (stream == LiveStream.HEARD) retryMillis = 2_000L
      Log.d(TAG, "live updates: the stream ended (${outcome.exceptionOrNull()?.message ?: "closed"}); again in ${retryMillis / 1000} s")
      delay(retryMillis)
      retryMillis = (retryMillis * 2).coerceAtMost(30_000L)
    }
  }

  private enum class LiveStream { NOT_SERVED, HEARD, SILENT }

  /** The live listener's client before a session exists ("No bundle"): one, not one per reconnect. */
  private val noSessionClient by lazy { OkHttpClient() }

  /** Reads [call]'s event stream to its end, calling [onEvent] for each event. Blocking: IO only. */
  private fun readBundleEvents(call: Call, url: HttpUrl, onEvent: () -> Unit): LiveStream = call.execute().use { response ->
    val type = response.header("Content-Type").orEmpty()
    // A server without the stream: a 4xx (S3 and CloudFront answer 403 for a missing
    // key), or a page that is not an event stream (a catch-all rewrite answering 200).
    if (response.code in 400..499 && response.code != 408 && response.code != 429) return LiveStream.NOT_SERVED
    if (response.isSuccessful && !type.startsWith("text/event-stream")) return LiveStream.NOT_SERVED
    check(response.isSuccessful) { "HTTP ${response.code}" }
    Log.d(TAG, "live updates: listening to $url")
    var heard = false
    val source = response.body.source()
    while (true) {
      // A line longer than any event this protocol sends is not one of its events.
      val line = try {
        source.readUtf8LineStrict(4_096)
      } catch (_: java.io.EOFException) {
        break
      }
      if (line.startsWith("data:")) {
        heard = true
        Log.d(TAG, "live updates: the bundle server says ${line.removePrefix("data:").trim()}")
        onEvent()
      }
    }
    if (heard) LiveStream.HEARD else LiveStream.SILENT
  }

  companion object {
    private val claimed = mutableSetOf<String>()

    private fun claim(context: Context, cacheName: String) =
      synchronized(claimed) { claimHost(claimed, cacheName, processName(), context.applicationInfo.processName) }

    /** This process's name; before Android 9 from the kernel, which has the name Android gave it. */
    private fun processName(): String? =
      if (Build.VERSION.SDK_INT >= 28) {
        android.app.Application.getProcessName()
      } else {
        runCatching { java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000').trim() }.getOrNull()?.ifEmpty { null }
      }

    /** Whether this is the process a host may run in: an Application is made in every process of the app, a library's own too. */
    fun isMainProcess(context: Context): Boolean = processName().let { it == null || it == context.applicationInfo.processName }

    /**
     * Builds this process's host. Call once, from the app's Application; then
     * [start] it, or let the first screen. A second host throws here, for the
     * same key or another, and so does one in another process of the app ([claimHost]).
     */
    fun create(context: Context, config: KeliverConfig = KeliverConfig.fromBuild(context)): KeliverHost {
      (decideProductionTrust(config.publicKeyHex, config.nextPublicKeyHex) as? ProductionTrust.Verified)?.let { claim(context, cacheNameFor(it.publicKeyHex)) }
      return KeliverHost(context, config)
    }
  }
}

/**
 * One host per process: two hosts for one key would open two loaders on one Zipline cache, and
 * two for different keys would share the guests' one database and storage (portal-app.db), so
 * that a release signed by one key reads what a release of the other wrote. The second fails
 * here, loudly. (Not a file per key: each key rotation would then leave the guests' data behind.)
 * For the same reason only the app's main process has one: [mainProcess], the name its manifest
 * declares for the application (android:process there too). A null [process] is not known.
 */
internal fun claimHost(claimed: MutableSet<String>, cacheName: String, process: String? = null, mainProcess: String? = null) {
  check(process == null || mainProcess == null || process == mainProcess) {
    "a KeliverHost runs in the app's main process ($mainProcess), and this is $process: another process would write the same bundle " +
      "cache, crash record and guests' database at the same time. An Application is made in every process of the app: " +
      "in onCreate, start the host only if KeliverHost.isMainProcess(this)"
  }
  check(cacheName !in claimed) { "a KeliverHost for $cacheName already exists in this process: create one, in your Application" }
  check(claimed.isEmpty()) {
    "a KeliverHost for ${claimed.first()} already exists in this process, and $cacheName is another key: " +
      "the two would share the guests' database and storage; one host, with one key, per app"
  }
  claimed.add(cacheName)
}

/**
 * Which of [exits] (the system's records of one pid and process name, newest first) is the process that set its marker at [markedAt]:
 * the newest one not older than it. With none, the clock was set back since, and it is the newest there is.
 */
internal fun <T> exitOfTheMarked(exits: List<T>, markedAt: Long, endedAt: (T) -> Long): T? =
  exits.firstOrNull { endedAt(it) >= markedAt } ?: exits.firstOrNull()

/** The app's one freshness checker, delegating to [current] (W5: switched for the fall-back). */
private class SwitchableFreshness(@Volatile var current: FreshnessChecker) : FreshnessChecker {
  override fun isFresh(manifest: ZiplineManifest, freshAtEpochMs: Long): Boolean = current.isFresh(manifest, freshAtEpochMs)
}

/**
 * Used only when the bundle lookup failed, or a load failed and the host falls
 * back to the last good bundle (W5): accept the bundle Zipline pinned in
 * its cache, whatever its age. Zipline still verifies its manifest against the
 * key before loading it. If the cache holds nothing (cleared, or a new key's
 * cache), or another release than the recorded one, Zipline goes on to fetch the
 * manifest: this install's kept one serves (KeliverHost.serveRecorded), else the
 * server's, and with neither codeLoadFailed is reported.
 */
private class AcceptCachedBundle(
  private val floor: () -> Long,
  private val crash: CrashGuard?,
  private val bridges: Map<String, HostBridge>,
  private val engine: String,
  private val audience: BundleAudience,
  /** The one release that may run from the cache without having run here: the recorded one, or the one crash rollback goes back to (cachedBundleProblem). */
  private val expected: () -> Long?,
) : FreshnessChecker {
  // The rollback floor holds here too: Zipline hands over the pinned manifest
  // after verifying it. A refused cache is not used; Zipline then fetches the
  // manifest from the network, through the same floor guard. WS6: a set-aside
  // sequence is refused too, and the bundle crash rollback goes back to may be
  // below the floor (cachedBundleProblem).
  override fun isFresh(manifest: ZiplineManifest, freshAtEpochMs: Long): Boolean {
    // So does B4's bridge check, on the verified metadata, and NF2's engine check (a host updated
    // to another engine must not run the bundle its old engine cached).
    // MS4-23's generated-API levels too: a generated group (or level) it lacks (cachedManifestProblem).
    // And whom it is for: an app updated to another channel, or past the cached bundle's sequence.
    val problem = cachedManifestProblem(manifest.metadata, floor(), crash, bridges, engine, audience = audience, expected = expected()) ?: return true
    Log.e(TAG, "cached bundle refused: ${refusalForLog(problem, BuildConfig.DEBUG)}")
    return false
  }
}

/**
 * One app's code loads' listener. [fence] says whether the app is the host's: what touches crash
 * rollback's ledger (onReady, a failure's count, onUncaught) goes through it, so a held app's waits
 * until it shows and a dropped app's never happens; a dropped app's other events are ignored.
 */
private class LoggingEventListenerFactory(
  private val onReady: (Long?) -> Unit,
  private val onSuccess: (sequence: Long?, manifestUrl: String?) -> Unit,
  private val onSkipped: () -> Unit,
  /** A load from the network succeeded: its manifest URL, and the release it loaded (NF5 H0). */
  private val onLoaded: (manifestUrl: String, release: LoadedRelease) -> Unit,
  private val onSequence: (Long) -> Unit,
  /** [count] counts the failure (once) and says what that did; call it when the app is the host's. */
  private val onFailed: (reason: String, count: () -> CrashStep) -> Unit,
  private val onUncaught: (CrashStep) -> Unit,
  private val crash: CrashGuard,
  private val bridgeBinds: BridgeBindRecorder,
  private val fence: LoadFence,
  /** MS4-04: a schema mismatch of the bundle a load runs, once per tag: its sequence, source and detail. */
  private val reportMismatch: (sequence: Long?, source: String, detail: String) -> Unit,
) : EventListener.Factory {
  override fun create(app: TreehouseApp<*>, manifestUrl: String?): EventListener = LoggingEventListener(
    manifestUrl, onReady, onSuccess, onSkipped, onLoaded, onSequence, onFailed, onUncaught, crash, bridgeBinds, fence, reportMismatch,
  )
  override fun close() {}
}

/**
 * A failed load's or a guest's exception in the log: all of it in a debug build; in any other what
 * [said] says, a load's class and category ([loadFailureForLog]), a guest's class and why it ended ([guestFailureForLog]).
 */
private fun logFailure(what: String, exception: Throwable, said: String) {
  val text = "$what: $said"
  // The stack trace prints every cause's message too.
  if (BuildConfig.DEBUG) Log.e(TAG, text, exception) else Log.e(TAG, text)
}

/** One per code load. WS6: it counts at most one failure for the bundle it loads (from Zipline's thread, before returning, for the host's app). */
private class LoggingEventListener(
  private val manifestUrl: String?,
  private val onReady: (Long?) -> Unit,
  private val onSuccess: (sequence: Long?, manifestUrl: String?) -> Unit,
  private val onSkipped: () -> Unit,
  private val onLoaded: (manifestUrl: String, release: LoadedRelease) -> Unit,
  private val onSequence: (Long) -> Unit,
  private val onFailed: (String, () -> CrashStep) -> Unit,
  private val onUncaught: (CrashStep) -> Unit,
  private val crash: CrashGuard,
  private val bridgeBinds: BridgeBindRecorder,
  private val fence: LoadFence,
  private val reportMismatch: (sequence: Long?, source: String, detail: String) -> Unit,
) : KeliverEventListener() {
  /** WS6: the verified sequence this load runs (null until its manifest is ready, or without one). */
  @Volatile private var sequence: Long? = null
  private val counted = AtomicBoolean(false)
  /** WS6: how far this load got, to tell its code's failure from a download's (CodeLoadProgress). */
  private val progress = CodeLoadProgress()

  /** WS6: counts this load's failure once, against the verified sequence it loads. */
  private fun count(kind: CrashKind): CrashStep =
    if (counted.compareAndSet(false, true)) crash.failed(sequence, kind) else CrashStep.None

  // B5: Zipline reports every bind here, inside bind(): what an app's bridge binding bound.
  override fun bindService(name: String, service: ZiplineService) {
    if (fence.live) bridgeBinds.bound(name)
  }

  // MS4-04: the bundle this load runs used a tag the host's schema lacks, which the host ignores.
  // Named once per tag (KeliverLine.kt, from the 0.5 line); a held app's waits until it shows, a
  // dropped app's is never reported.
  override fun onSchemaMismatch(detail: String) {
    val sequence = sequence
    val source = if (manifestUrl == null) "cache" else "network"
    fence.run { reportMismatch(sequence, source, detail) }
  }

  // WS6: the manifest verified; its modules download next, and then evaluate.
  override fun manifestReady(manifest: ZiplineManifest) {
    sequence = manifestSequence(manifest.metadata)
    progress.manifestReady(manifest.modules.size)
  }

  override fun downloadFailed(url: String, exception: Exception, startValue: Any?) = progress.downloadFailed()

  // WS6: the first module evaluates: the bundle's code begins to run, and from here it is on trial.
  // A held PARALLEL start's too, at once (it is the release the host would show; dropped, its
  // marker is cleared, as a download's failure clears it); an update's only once it is swapped in
  // (LoadFence.codeStarts: the running app keeps its trial).
  override fun moduleLoadStart(moduleId: String): Any? {
    if (progress.moduleLoadStart()) {
      awaitStartWrite()
      val s = sequence
      fence.codeStarts(mark = { onReady(s) }, unmark = { crash.loadFailed(s, theBundles = false) })
    }
    return null
  }

  override fun moduleLoadEnd(moduleId: String, startValue: Any?) = progress.moduleLoadEnd()

  override fun mainFunctionStart(applicationName: String): Any? {
    progress.mainFunctionStart()
    return null
  }

  override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
    val sequence = manifestSequence(manifest.metadata)
    this.sequence = sequence
    // A load from the cache reports no manifest URL.
    Log.d(TAG, "codeLoadSuccess modules=${manifest.modules.keys.size} sequence=${sequence ?: "none"} source=${if (manifestUrl == null) "cache" else "network"}")
    // A dropped app's load changes nothing: not the floor, not the last good bundle.
    if (!fence.live) return
    onSuccess(sequence, manifestUrl)
    KeliverTiming.memory("code", zipline) // the memory profile (M5), in debug and benchmark builds only
    // The host's app: before this returns. A held app's when it shows, on the main thread, where it
    // is dropped: a dropped app raises no floor and names no last good bundle.
    // NF5 H0: the release as this load saw it, from the manifest it verified (ReleaseIdentity.kt).
    val release = loadedRelease(manifest)
    fence.run {
      manifestUrl?.let { onLoaded(it, release) }
      sequence?.let(onSequence)
    }
  }
  override fun codeLoadSkipped(startValue: Any?) {
    Log.d(TAG, "codeLoadSkipped: the manifest is unchanged")
    if (fence.live) onSkipped()
  }
  override fun codeLoadFailed(exception: Exception, startValue: Any?) {
    logFailure("codeLoadFailed", exception, loadFailureForLog(exception, BuildConfig.DEBUG))
    // Counted only when its code failed (CodeLoadProgress): a download, the network, the floor or
    // the signature is not the bundle's.
    val theBundles = progress.failureIsTheBundles(exception) { it is java.io.IOException }
    val sequence = sequence
    var step: CrashStep? = null
    val count = {
      step ?: (if (counted.compareAndSet(false, true)) crash.loadFailed(sequence, theBundles) else CrashStep.None).also { step = it }
    }
    // The host's app counts it here, before returning; a held app's when it shows; a dropped one's never.
    if (fence.mode == LoadFence.Mode.LIVE) count()
    if (fence.live) onFailed(exception.message ?: exception::class.simpleName ?: "unknown error", count)
  }
  override fun uncaughtException(exception: Throwable) {
    // A replaced app's close, sent after its Zipline closed: noise, not a crash (LoadFence.isLateClose).
    if (fence.isLateClose(exception)) {
      Log.d(TAG, "a replaced app's late close is ignored: ${failureForLog(exception, BuildConfig.DEBUG)}")
      return
    }
    logFailure("uncaughtException", exception, guestFailureForLog(exception, BuildConfig.DEBUG))
    fence.run { onUncaught(count(CrashKind.EXCEPTION)) }
  }
  // The memory profile (M5): a runtime, before any code loaded.
  override fun ziplineCreated(zipline: Zipline) = KeliverTiming.memory("runtime", zipline)
  // The guest frame profile (M4), in debug and benchmark builds only; nothing elsewhere.
  override fun callStart(call: ZiplineCall): Any? = KeliverTiming.callStart(call)
  override fun callEnd(call: ZiplineCall, result: CallResult, startValue: Any?) = KeliverTiming.callEnd(call, startValue)
}
