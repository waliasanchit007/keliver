/*
 * The bundle server's index, bundles/index.json (W3 in Keliver's
 * docs/DELIVERY_PLAN.md). Written by keliver-publish for a static server or CDN,
 * and served by the Keliver relay. The SAME file is in the Android and the iOS
 * host; keep them identical.
 *
 * The index is not signed and doesn't need to be for integrity: what runs is
 * decided by the manifest, which Zipline verifies against this host's key.
 * `manifestSha256` ties an entry to the exact manifest its publisher meant, and
 * is checked on the bytes Zipline loads (ManifestPinningHttpClient), with the entry's
 * `sequence`: a manifest signed for another sequence than the entry names is refused.
 *
 * Rollback protection (W4): every manifest keliver-publish or the relay
 * publishes carries its sequence in its SIGNED metadata ("keliver.sequence").
 * The host remembers the highest sequence it has run (its floor) and refuses a
 * manifest below it, or one without a sequence once the floor is above 0, on
 * the network (ManifestPinningHttpClient) and on a cache start. The floor rises
 * only after a load succeeded, so after Zipline verified that sequence's
 * signature. A reinstall or cleared app data resets the floor, so a build of the
 * app also carries the lowest sequence it runs at all ([BundleAudience.minSequence]:
 * keliver.minSequence on Android, MIN_SEQUENCE on iOS; 0, none, until you set it).
 * One exception, crash rollback (WS6, CrashRollback.kt): the newest bundle that proved healthy
 * on this install may run below the floor, from this install's own copy of its manifest, once
 * every bundle above it that this install loaded was set aside for failing on it.
 *
 * Bridges (B4, docs/BRIDGE_CODEGEN_DESIGN.md): a bundle that calls an app's generated bridges
 * names them, with the oldest version it can talk to, in its SIGNED metadata
 * ("keliver.bridges"), and its index entry carries the same as the `bridges` constraint (which
 * hosts from before B4 skip). A host serves the bridges its app declares (B5, Bridges.kt; each
 * host passes its own as [HostFacts.bridges], known before its first lookup); it skips an
 * entry, and refuses a manifest, that needs one it does not serve, at a newer version, or (at
 * the same version) built against another contract shape.
 *
 * Engines (NF2, docs/GUEST_PROFILE.md "NF2: the Zipline fork"): QuickJS bytecode loads only on
 * the engine that compiled it (version 1 for Zipline 1.28.0's QuickJS 2021, 5 for the fork's
 * QuickJS 2026). A bundle compiled for another engine than [DEFAULT_ENGINE] names it in its SIGNED
 * metadata ("keliver.engine"), and its index entry carries the same as the `engine` constraint
 * (which hosts from before NF2 skip, so they only ever take a [DEFAULT_ENGINE] bundle). One release
 * may have one entry per engine, at the same sequence. A host takes only entries for its own
 * engine ([HostFacts.engine]; an entry naming none is for [DEFAULT_ENGINE]), and refuses a manifest
 * for another, on the network, from the cache and from crash rollback's kept copy.
 *
 * The generated API (MS4-23, Keliver's docs/COMPOSE_GENERATOR_DESIGN.md §33): a bundle built against
 * Keliver's generated groups names each one it compiled against, by dependency tag, with the level
 * of its lock (and the values lock's level) in its SIGNED metadata ("keliver.compose",
 * `10@19,18@2,values@1`, written by the dev.keliver.compose-manifest plugin), and its index entry
 * carries the same as the `compose` constraint (which hosts from before MS4-23 skip). A host renders
 * the levels its HostFeatures.kt declares ([composeLevelsOf]; a group it was built without is level
 * 0), and skips an entry, and refuses a manifest, that needs a higher one, on the paths a bridge
 * takes ([composeProblem], reported as `compose-missing`).
 *
 * Whom a bundle is for: the index's channels are not signed, so a manifest says them too, in its
 * SIGNED metadata ("keliver.channel", `beta` or `beta,stable`), and a host refuses one signed for
 * neither its own channel nor stable ([channelProblem], `channel`). "keliver.app" names the one app a
 * bundle was signed for (keliver.portal.json's "appName"), so that apps which share a key do not run
 * each other's bundles: a host that knows its own name refuses another's ([appProblem], `app`).
 * "keliver.requires" names what a host must know to run the bundle; an item it does not know refuses
 * the bundle ([requiresProblem], `requires`), so a check added later holds on the hosts that lack it
 * by refusing there. A manifest without these fields is held to none of them, as before. The checks of
 * [BundleAudience] are made on the network, on a cache start and on crash rollback's kept copy
 * ([audienceProblem]).
 */
package @@PACKAGE@@

import app.cash.zipline.loader.ZiplineHttpClient
import kotlin.concurrent.Volatile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.IOException

/** The widget protocol version this host renders. */
internal const val HOST_WIDGET_VERSION = 1

/**
 * The whole bundle lookup's time budget: the index and, on a 404 for it, the
 * relay's bundles/latest share it, so a slow 404 and a slow fallback never add
 * up to two timeouts. Offline, this is how long the app waits before it starts
 * from the cache.
 */
internal const val LOOKUP_BUDGET_MILLIS = 10_000L

/**
 * The largest index (or bundles/latest answer) a host reads. Each published
 * sequence adds an entry of a few hundred bytes, so 1 MiB is thousands of
 * them; anything larger is refused rather than held in memory.
 */
internal const val MAX_INDEX_BYTES = 1L shl 20

/**
 * The largest file of a bundle (a manifest or a module) a host downloads, counted after
 * decompression, and refused while it arrives: Zipline checks a file only once all of it is in
 * memory, so without this a server could end the app at every start. A production module is well
 * under 1 MiB. keliver-publish and the relay refuse to publish a larger one.
 */
internal const val MAX_DOWNLOAD_BYTES = 8L shl 20

/**
 * What all files of one load may take in memory together, counted as they arrive ([ArrivingBytes]).
 * Four download at a time, and Zipline may hold one that arrived until the modules it needs have
 * loaded, so they are counted for the whole load. A production bundle is about 2 MB. A file is copied
 * once when it is complete, so for a moment a load can hold up to twice this, 32 MiB.
 * keliver-publish and the relay refuse to publish a larger bundle.
 */
internal const val MAX_LOAD_BYTES = 16L shl 20

/** The largest manifest a host reads: it is parsed here before Zipline has verified it, so it is held to less. */
internal const val MAX_MANIFEST_BYTES = 1L shl 20

/**
 * How long one manifest, and one module, may take to arrive in all. A read timeout never trips on a
 * server that trickles bytes, and the fall-back to the cached bundle runs only on a failure. A
 * manifest is a few KiB; a module's time allows a slow phone network, where four share the line (a
 * module that did arrive stays in Zipline's cache for the next try).
 */
internal const val MANIFEST_BUDGET_MILLIS = 20_000L
internal const val MODULE_BUDGET_MILLIS = 90_000L

/**
 * How long a whole load may take when a good bundle is cached to fall back to: the manifest and
 * every module together. Without it a server that lets each file arrive just inside its own budget
 * holds the app on its loading view for as long as all of them take, at every start. 60 s, not less:
 * what arrived stays in Zipline's cache, so a slow phone network gets a 2 MB bundle over about four
 * starts (more at 45 s), and nobody waits longer than this for the release they already have. With
 * nothing cached there is nothing to show instead, so only the files' own budgets hold. The
 * fall-back has this time again, for what of it is no longer cached ([ManifestPinningHttpClient.pinFallback]).
 */
internal const val LOAD_BUDGET_MILLIS = 60_000L

/**
 * In a load held to [LOAD_BUDGET_MILLIS], how long after its manifest the modules download side by
 * side. Past it they arrive one at a time: four large modules that share a slow line would each need
 * the whole budget, none would arrive, and the next start would begin again from nothing.
 */
internal const val TOGETHER_MILLIS = 10_000L

/**
 * How deeply an index or a manifest may nest its objects and arrays (theirs take 5). It is counted
 * before the JSON is parsed: the parser of the 0.4 line calls itself once per level, so on iOS 100 KB
 * of '[' ends the app, and a server could do that at every start.
 */
internal const val MAX_JSON_DEPTH = 64

/** Why [json], not yet parsed, must not be; null when it may. */
internal fun jsonDepthProblem(json: String): String? {
  var depth = 0
  var inString = false
  var i = 0
  while (i < json.length) {
    when (json[i]) {
      '"' -> inString = !inString
      '\\' -> if (inString) i++ // what it escapes: a quote ends no string
      '{', '[' -> if (!inString && ++depth > MAX_JSON_DEPTH) return "malformed: nested deeper than $MAX_JSON_DEPTH levels"
      '}', ']' -> if (!inString) depth--
    }
    i++
  }
  return null
}

/** The JSON a bundle server sent, parsed only when [jsonDepthProblem] finds none. */
internal fun parseServed(json: String): JsonElement {
  jsonDepthProblem(json)?.let { throw IOException(it) }
  return Json.parseToJsonElement(json)
}

/** Why a download past [maxBytes] is refused. */
internal fun tooLarge(url: String, maxBytes: Long): String = "download refused: $url is larger than $maxBytes bytes"

/** Why a download that takes its load past [MAX_LOAD_BYTES] is refused. */
internal fun loadTooLarge(url: String): String =
  "download refused: with $url the files of this bundle are larger than $MAX_LOAD_BYTES bytes together"

/**
 * One download's part of its load's [MAX_LOAD_BYTES]. [ManifestPinningHttpClient] puts it in the
 * context of each download, and the host's own client [add]s to it as decoded bytes arrive.
 * Any thread may call it.
 */
internal class ArrivingBytes(private val load: MutableStateFlow<Long>) : AbstractCoroutineContextElement(ArrivingBytes) {
  companion object Key : CoroutineContext.Key<ArrivingBytes>

  /** What this download has added; -1 once it was given up. */
  private val mine = MutableStateFlow(0L)

  /** [count] more bytes arrived. False: the load may not hold them, so the download must end. */
  fun add(count: Long): Boolean {
    if (mine.getAndUpdate { if (it < 0) it else it + count } < 0) return false
    return load.updateAndGet { it + count } <= MAX_LOAD_BYTES
  }

  /** The download failed, or was given up: what it held no longer counts. */
  fun giveUp() {
    val held = mine.getAndUpdate { -1 }
    if (held > 0) load.update { it - held }
  }
}

/**
 * The base channel. An entry without a channel is on it, and every host takes it:
 * a host built for another channel (HostConfig / BuildConfig, W4.4) takes that
 * channel's entries AND stable's, so it is never behind stable.
 */
internal const val DEFAULT_CHANNEL = "stable"

/**
 * Constraint keys this host understands (W4.5). An entry carrying any other is
 * skipped, so a constraint added later never reaches a host that can't honour it.
 */
private val KNOWN_CONSTRAINTS = setOf("rollout", "minHostVersion", "maxHostVersion", "bridges", "engine", "compose", "requires")

/**
 * What this build of the app runs, whatever the (unsigned) index or a reset floor says: bundles for
 * its [channel] or stable, at [minSequence] or above. Set it to the newest sequence you have
 * published when you build a release of the app, so that no install of it, new or reset, can be
 * given an older bundle. 0: no minimum. [app] is this app's own name, the only one a bundle signed for
 * an app may give; null (a host built without its name, as every 0.4 host is): the field is not looked at.
 */
internal data class BundleAudience(val channel: String = DEFAULT_CHANNEL, val minSequence: Long = 0, val app: String? = null)

/** The manifest metadata key naming the channels a bundle was signed for, comma-separated. */
internal const val CHANNEL_METADATA_KEY = "keliver.channel"

/** The manifest metadata key naming the one app a bundle was signed for. */
internal const val APP_METADATA_KEY = "keliver.app"

/** The manifest metadata key naming what a host must know to run the bundle, comma-separated. */
internal const val REQUIRES_METADATA_KEY = "keliver.requires"

/**
 * What a `keliver.requires` item may name on this host: the signed fields it enforces. A later host
 * adds a name here with the check it stands for; every host without the name refuses the bundle.
 */
internal val HOST_REQUIREMENTS = setOf("sequence", "channel", "bridges", "engine", "compose", "app")

private val APP_NAME_FORM = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
private val CHANNEL_NAME = Regex("[a-z0-9][a-z0-9-]{0,31}")
private val REQUIREMENT = Regex("[a-z0-9][A-Za-z0-9._@-]{0,63}")

/** Why a bundle at [sequence] is below what this build runs ([BundleAudience.minSequence]), or null. */
internal fun minSequenceProblem(sequence: Long?, minSequence: Long): String? = when {
  minSequence <= 0 -> null
  sequence == null -> "rollback refused: the manifest carries no signed sequence, and this app build runs none below $minSequence"
  sequence < minSequence -> "rollback refused: sequence $sequence is below $minSequence, the lowest this app build runs"
  else -> null
}

/** Why a bundle signed for [value] (a manifest's "keliver.channel"; null: it says none) is not for a host on [channel], or null. */
internal fun channelProblem(value: String?, channel: String): String? {
  if (value == null) return null
  val signedFor = value.split(',')
  return when {
    !signedFor.all { CHANNEL_NAME.matches(it) } -> "channel refused: malformed $CHANNEL_METADATA_KEY"
    // As an index entry is taken: this host's own channel, and stable, which every host takes.
    signedFor.none { it == channel || it == DEFAULT_CHANNEL } ->
      "channel refused: the bundle is signed for ${signedFor.joinToString(" and ")}; this host takes " +
        (if (channel == DEFAULT_CHANNEL) channel else "$channel and $DEFAULT_CHANNEL")
    else -> null
  }
}

/**
 * Why a bundle signed for the app [value] (a manifest's "keliver.app"; null: it says none) is not for the
 * app named [app], or null. A host with no name ([app] null) cannot tell, and goes on as before.
 */
internal fun appProblem(value: String?, app: String?): String? = when {
  value == null || app == null -> null
  !APP_NAME_FORM.matches(value) -> "app refused: malformed $APP_METADATA_KEY"
  value != app -> "app refused: the bundle is signed for the app '$value'; this host is for '$app'"
  else -> null
}

/** Why a bundle that requires `app` cannot be held to it: it, or this host, does not say which app it is for. Or null. */
private fun requiredAppProblem(metadata: Map<String, String>, app: String?): String? = when {
  "app" !in metadata[REQUIRES_METADATA_KEY].orEmpty().split(',') -> null
  app == null -> "requires refused: the bundle requires app, and this host was built without its app's name (a newer build of the app may have it)"
  metadata[APP_METADATA_KEY] == null -> "requires refused: the bundle requires app, and its manifest names none"
  else -> null
}

/** Why a bundle that requires [value] (a manifest's "keliver.requires"; null: nothing) must not run on this host, or null. */
internal fun requiresProblem(value: String?, known: Set<String> = HOST_REQUIREMENTS): String? {
  if (value == null || value.isEmpty()) return null
  val items = value.split(',')
  if (!items.all { REQUIREMENT.matches(it) }) return "requires refused: malformed $REQUIRES_METADATA_KEY"
  val unknown = items.filter { it !in known }.ifEmpty { return null }
  return "requires refused: the bundle requires ${unknown.joinToString(" and ")}, which this host does not know (a newer build of the app may)"
}

/** Why a bundle whose manifest has [metadata] is not for this build of the app ([audience]), or null when it is. */
internal fun audienceProblem(metadata: Map<String, String>, audience: BundleAudience): String? =
  minSequenceProblem(manifestSequence(metadata), audience.minSequence)
    ?: channelProblem(metadata[CHANNEL_METADATA_KEY], audience.channel)
    ?: appProblem(metadata[APP_METADATA_KEY], audience.app)
    ?: requiresProblem(metadata[REQUIRES_METADATA_KEY])
    ?: requiredAppProblem(metadata, audience.app)

/**
 * A manifest's metadata, read from its JSON before Zipline has verified it: used only to refuse. A
 * value that is not a string reads as one no field accepts, never as absent.
 */
internal fun manifestMetadata(manifestJson: String): Map<String, String> = runCatching {
  ((parseServed(manifestJson) as JsonObject)["metadata"] as? JsonObject).orEmpty()
    .mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "\u0000" }
}.getOrElse { emptyMap() }

/**
 * The last good manifest URL a start may treat as cached, or null when nothing this install has run
 * (its floor is the highest) reaches this build's [minSequence]: the app was updated past it, and
 * its cached bundle would only be refused, again at every start ([lastGoodForEngine] says why that
 * must count as nothing cached).
 */
internal fun lastGoodForMinimum(lastGood: String?, floor: Long, minSequence: Long, log: (String) -> Unit = {}): String? {
  if (lastGood == null || floor >= minSequence) return lastGood
  log("the cached bundle (last loaded from $lastGood) is not used: this app build runs no sequence below $minSequence, and the highest run here is $floor")
  return null
}

/**
 * NF2: the engine every bundle published before NF2 was compiled for (Zipline 1.28.0's QuickJS
 * 2021-03-27, bytecode version 1). A manifest without "keliver.engine", and an index entry
 * without an `engine` constraint, are for it.
 */
internal const val DEFAULT_ENGINE = "quickjs-2021"

/** The manifest metadata key that names a bundle's engine, inside the signed part of the manifest. */
internal const val ENGINE_METADATA_KEY = "keliver.engine"

/** The engines Keliver names, by the QuickJS release Zipline links (`QuickJs.version`). */
internal val ENGINES_BY_QUICKJS_VERSION = mapOf("2021-03-27" to DEFAULT_ENGINE, "2026-06-04" to "quickjs-2026")

private val ENGINE_ID = Regex("[a-z0-9][a-z0-9.-]{0,31}")

/**
 * The engine of a host whose Zipline links QuickJS [quickJsVersion] (`QuickJs.version`, a
 * constant of the Zipline build). A release Keliver does not name is named by itself
 * (`quickjs-<version>`), so such a host takes only bundles published for exactly that engine.
 */
internal fun engineOfQuickJsVersion(quickJsVersion: String): String =
  ENGINES_BY_QUICKJS_VERSION[quickJsVersion] ?: "quickjs-${quickJsVersion.lowercase()}"

/**
 * NF2: the last good manifest URL a start may treat as cached ([lastGood]), given the engine
 * recorded with it ([recordedEngine]; null: none recorded, as by every host before NF2, so
 * [DEFAULT_ENGINE]), or null. A host updated to another engine keeps its old cache, whose bundle
 * it would refuse; counting it as cached would pick a cache-first or parallel start (StartPolicy.kt)
 * that can load nothing, again at every start until a newer release, and would make it the W5
 * fall-back and the "lookup failed" start. So it is nothing cached: the start is network-first.
 */
internal fun lastGoodForEngine(lastGood: String?, recordedEngine: String?, hostEngine: String, log: (String) -> Unit = {}): String? {
  if (lastGood == null) return null
  val problem = engineProblem(recordedEngine, hostEngine) ?: return lastGood
  log("the cached bundle (last loaded from $lastGood) is not used: $problem; nothing is cached for this engine")
  return null
}

/**
 * NF2: the release crash rollback goes back to ([kept]), when its kept manifest is for [hostEngine]
 * and for this build of the app ([audience]); null otherwise (a kept bundle from before an update to
 * another engine, channel or minimum sequence), as when none is kept.
 */
internal fun keptForEngine(
  kept: KeptBundle?,
  hostEngine: String,
  audience: BundleAudience = BundleAudience(),
  log: (String) -> Unit = {},
): KeptBundle? {
  if (kept == null) return null
  val problem = engineProblem(manifestEngine(kept.manifest), hostEngine) ?: audienceProblem(manifestMetadata(kept.manifest), audience) ?: return kept
  log("crash rollback: the kept bundle of sequence ${kept.sequence} is not used: $problem")
  return null
}

/**
 * Why a bundle for [bundleEngine] (a manifest's "keliver.engine"; null: none, so
 * [DEFAULT_ENGINE]) must not run on a host whose engine is [hostEngine], or null when it may.
 */
internal fun engineProblem(bundleEngine: String?, hostEngine: String): String? {
  val engine = bundleEngine ?: DEFAULT_ENGINE
  return when {
    !ENGINE_ID.matches(engine) -> "engine refused: malformed $ENGINE_METADATA_KEY"
    engine != hostEngine -> "engine refused: the bundle is compiled for $engine; this host runs $hostEngine"
    else -> null
  }
}

/** A manifest's "keliver.engine", read from its JSON before Zipline has verified it: used only to refuse. */
internal fun manifestEngine(manifestJson: String): String? = runCatching {
  val metadata = (parseServed(manifestJson) as JsonObject)["metadata"] as? JsonObject
  val value = metadata?.get(ENGINE_METADATA_KEY) ?: return@runCatching null
  // Present but not a string: malformed, never "the default engine".
  (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "\u0000"
}.getOrElse { null }

/**
 * What an entry's constraints are checked against (W4.5): this install's random
 * id (generated once, kept on the device, never sent anywhere), this host build's
 * version (Android versionCode, iOS CFBundleVersion; null when it is not an
 * integer), and the rollback floor.
 */
internal data class HostFacts(
  val installId: String,
  val hostVersion: Long?,
  val floor: Long,
  /**
   * The bridges this host serves ([servedBridgesOf] the app's configuration, B5), known before
   * its first lookup: binding happens after the lookup, the cache check and the manifest check,
   * so bridges recorded at bind would make a cold start refuse a bundle it can serve. Each host
   * passes its own; none (the default) skips every entry, and refuses every manifest, that needs one.
   */
  val bridges: Map<String, HostBridge> = emptyMap(),
  /**
   * WS6: the highest sequence set aside on this install for failing on it (CrashGuard.setAside;
   * 0: none). Entries at or below it are skipped, until a newer one arrives: going back is to
   * this install's own healthy bundle (CrashGuard.rollbackTo), never to an older entry.
   */
  val setAside: Long = 0,
  /**
   * NF2: the engine this host's Zipline links (each host passes its own: [engineOfQuickJsVersion]
   * of `QuickJs.version`). Only entries for it are taken; an entry that names none is for
   * [DEFAULT_ENGINE].
   */
  val engine: String = DEFAULT_ENGINE,
  /**
   * MS4-23: the generated-API levels this host renders, from its one declaration (HostFeatures.kt,
   * [HOST_COMPOSE_LEVELS]). An entry whose `compose` constraint needs more is skipped.
   */
  val compose: Map<String, Int> = HOST_COMPOSE_LEVELS,
  /**
   * MS4-32 R1: whether this host renders the legacy schema ([HostFeatures.servesLegacySchema]). When it does not, an
   * entry without a `compose` constraint (a bundle with no `keliver.compose`: legacy, or a guest built without
   * dev.keliver.compose-manifest) is skipped, because the host can render nothing of it.
   */
  val legacy: Boolean = HOST_SERVES_LEGACY,
)

/** A bridge this host serves: its contract version and shape (a generated `<Name>Bridge`'s VERSION and SHAPE). */
internal data class HostBridge(val version: Int, val shape: String?)

/** One bridge an app declares (B5): a generated `<Name>Bridge`'s NAME, VERSION and SHAPE. */
internal data class DeclaredBridge(val name: String, val version: Int, val shape: String?)

/** Services the host binds itself: a bridge cannot take their names. */
internal val HOST_SERVICE_NAMES = setOf("HostSqlDriver", "HostHttp")

/**
 * Names that start with this are the host's own (the timing service a debug build binds, and any
 * later one), so a bridge cannot take them either. A prefix, not the timing service's own name:
 * the release checks look for that name in a store build's code.
 */
internal const val HOST_SERVICE_PREFIX = "Keliver"

private val BRIDGE_SHAPE = Regex("[0-9a-f]{16}")

/**
 * The bridges an app declares, as the map the gate reads ([HostFacts.bridges]). Throws
 * IllegalArgumentException for a list the host must not serve, an app's programming error: a
 * name a bundle's `keliver.bridges` could not carry, a version below 1 or above what that value
 * can carry, a shape that is not a generated SHAPE (16 lowercase hex digits), a name twice, or a
 * name the host binds itself or keeps for itself ([HOST_SERVICE_PREFIX]).
 */
internal fun servedBridgesOf(declared: List<DeclaredBridge>): Map<String, HostBridge> {
  val served = linkedMapOf<String, HostBridge>()
  for (b in declared) {
    require(BRIDGE_NAME.matches(b.name)) { "bridge \"${b.name}\": not a bridge name (a generated <Name>Bridge.NAME)" }
    require(b.name !in HOST_SERVICE_NAMES) { "bridge \"${b.name}\": the host binds a service of that name itself" }
    require(!b.name.startsWith(HOST_SERVICE_PREFIX)) { "bridge \"${b.name}\": names starting with $HOST_SERVICE_PREFIX are the host's own" }
    require(b.version in 1..999_999_999) { "bridge ${b.name}: version ${b.version} is outside 1..999999999" }
    require(b.shape == null || BRIDGE_SHAPE.matches(b.shape)) { "bridge ${b.name}: shape \"${b.shape}\" is not a generated SHAPE (16 lowercase hex digits)" }
    require(served.put(b.name, HostBridge(b.version, b.shape)) == null) { "bridge ${b.name}: declared twice" }
  }
  return served
}

/** A bridge a bundle needs: the oldest version it can talk to, and the shape it was built against. */
internal data class NeededBridge(val min: Int, val shape: String?)

/** The manifest metadata key that carries the bridges a bundle calls, inside the signed part of the manifest. */
internal const val BRIDGES_METADATA_KEY = "keliver.bridges"
private val BRIDGE_NAME = Regex("[A-Za-z_][A-Za-z0-9_.]*")
private val BRIDGE_ITEM = Regex("(${BRIDGE_NAME.pattern})@([1-9][0-9]{0,8})(?:#([0-9a-f]{16}))?")

/**
 * The bridges in a `keliver.bridges` value (`ShopActions@2#cd5829702ffe49be,Other@1`), or null
 * when it is malformed (an unknown form, a name twice). An empty value needs none.
 */
internal fun parseBridges(value: String): Map<String, NeededBridge>? {
  if (value.isEmpty()) return emptyMap()
  val needed = linkedMapOf<String, NeededBridge>()
  for (item in value.split(',')) {
    val m = BRIDGE_ITEM.matchEntire(item) ?: return null
    if (needed.put(m.groupValues[1], NeededBridge(m.groupValues[2].toInt(), m.groupValues[3].ifEmpty { null })) != null) return null
  }
  return needed
}

/** Why a bundle needing [needed] must not run on a host serving [served], or null when it may. */
internal fun bridgeProblem(needed: Map<String, NeededBridge>, served: Map<String, HostBridge>): String? {
  for ((name, need) in needed) {
    val have = served[name]
    when {
      have == null -> return "bridge refused: the bundle needs $name@${need.min}, which this host does not serve"
      have.version < need.min -> return "bridge refused: the bundle needs $name@${need.min}; this host serves version ${have.version}"
      have.version == need.min && need.shape != null && have.shape != null && need.shape != have.shape ->
        return "bridge refused: the bundle was built against another $name@${need.min} contract (shape ${need.shape}; this host's is ${have.shape})"
    }
  }
  return null
}

/** The same check on a manifest's `keliver.bridges` [value] (null: the bundle needs none). */
internal fun manifestBridgeProblem(value: String?, served: Map<String, HostBridge>): String? {
  if (value == null) return null
  val needed = parseBridges(value) ?: return "bridge refused: malformed $BRIDGES_METADATA_KEY"
  return bridgeProblem(needed, served)
}

/** A manifest's `keliver.bridges`, read from its JSON before Zipline has verified it: used only to refuse. */
internal fun manifestBridges(manifestJson: String): String? = runCatching {
  val metadata = (parseServed(manifestJson) as JsonObject)["metadata"] as? JsonObject
  val value = metadata?.get(BRIDGES_METADATA_KEY) ?: return@runCatching null
  // Present but not a string: malformed, never "needs none".
  (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "\u0000"
}.getOrElse { null }

/** MS4-23: the manifest metadata key naming the generated groups (and levels) a bundle needs, inside the signed part of the manifest. */
internal const val COMPOSE_METADATA_KEY = "keliver.compose"

/**
 * The prefix of a host feature that declares a generated-API level: `keliver.compose.<key>@<level>`
 * (dev.keliver.compose.KeliverHostFeatures.compose(key, level) gives every level up to a group's).
 */
internal const val COMPOSE_FEATURE_PREFIX = "keliver.compose."

/**
 * A generated group's dependency tag (1 to 2000, no leading zero), the values lock's key, or `extras`: core's
 * hand-written extras' level (design §33.2), which a host one level older refuses like any group's.
 */
private val COMPOSE_KEY = Regex("values|extras|[1-9][0-9]{0,3}")
private val COMPOSE_ITEM = Regex("(values|extras|[1-9][0-9]{0,3})@([1-9][0-9]{0,8})")

private fun composeKeyOk(key: String) = COMPOSE_KEY.matches(key) && (key == "values" || key == "extras" || key.toInt() <= 2000)

/**
 * The generated-API levels [features] (a host's HostFeatures.implemented) declare: for each key,
 * the highest level declared with every level below it (H0: a host declares each level it
 * implements). A key with no level, or without level 1, is level 0, so it is not in the map.
 */
internal fun composeLevelsOf(features: Set<String>): Map<String, Int> {
  val levels = mutableMapOf<String, MutableSet<Int>>()
  for (f in features) {
    if (!f.startsWith(COMPOSE_FEATURE_PREFIX)) continue
    val m = COMPOSE_ITEM.matchEntire(f.removePrefix(COMPOSE_FEATURE_PREFIX)) ?: continue
    if (!composeKeyOk(m.groupValues[1])) continue
    levels.getOrPut(m.groupValues[1]) { mutableSetOf() } += m.groupValues[2].toInt()
  }
  return levels.mapValues { (_, declared) -> generateSequence(1) { it + 1 }.takeWhile { it in declared }.lastOrNull() ?: 0 }
    .filterValues { it > 0 }
}

/** The generated-API levels this host renders: what its one declaration says (HostFeatures.kt). */
internal val HOST_COMPOSE_LEVELS: Map<String, Int> by lazy { composeLevelsOf(HostFeatures.implemented) }

/** Whether this host renders the legacy schema too: what its one declaration says (HostFeatures.kt). */
internal val HOST_SERVES_LEGACY: Boolean get() = HostFeatures.servesLegacySchema

/**
 * The levels in a `keliver.compose` value (`10@19,18@2,values@1`), or null when it is malformed (an
 * unknown form, a key twice, a tag above 2000). An empty value needs none.
 */
internal fun parseCompose(value: String): Map<String, Int>? {
  if (value.isEmpty()) return emptyMap()
  val needed = linkedMapOf<String, Int>()
  for (item in value.split(',')) {
    val m = COMPOSE_ITEM.matchEntire(item) ?: return null
    if (!composeKeyOk(m.groupValues[1])) return null
    if (needed.put(m.groupValues[1], m.groupValues[2].toInt()) != null) return null
  }
  return needed
}

/**
 * Why a bundle needing [needed] must not run on a host rendering [have], or null when it may: every
 * level it needs must be at most the host's (Q5: the whole level of a group; a group the host was
 * built without is level 0).
 */
internal fun composeProblem(needed: Map<String, Int>, have: Map<String, Int>): String? {
  for ((key, level) in needed) {
    val hostLevel = have[key] ?: 0
    if (hostLevel < level) return "compose refused: the bundle needs $key@$level; this host has level $hostLevel"
  }
  return null
}

/**
 * The same check on a manifest's `keliver.compose` [value] (null: no field). No field means a legacy bundle, or a guest
 * built without dev.keliver.compose-manifest (KNOWN_BUGS U50), and it is refused here when the host renders no legacy
 * schema ([legacy] false): it can render nothing of it. No host renders both (MS4-32 D1: the 0.5 line is generated-only).
 */
internal fun manifestComposeProblem(value: String?, have: Map<String, Int>, legacy: Boolean = HOST_SERVES_LEGACY): String? {
  if (value == null) {
    return if (legacy) null else "compose refused: the bundle carries no $COMPOSE_METADATA_KEY; this host renders only the generated API (rebuild the guest with dev.keliver.compose-manifest)"
  }
  val needed = parseCompose(value) ?: return "compose refused: malformed $COMPOSE_METADATA_KEY"
  return composeProblem(needed, have)
}

/** A manifest's `keliver.compose`, read from its JSON before Zipline has verified it: used only to refuse. */
internal fun manifestCompose(manifestJson: String): String? = runCatching {
  val metadata = (parseServed(manifestJson) as JsonObject)["metadata"] as? JsonObject
  val value = metadata?.get(COMPOSE_METADATA_KEY) ?: return@runCatching null
  // Present but not a string: malformed, never "needs none".
  (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "\u0000"
}.getOrElse { null }

/**
 * The install's bucket for a staged rollout of [sequence], 0..99: the first four
 * bytes of sha256("<installId>:<sequence>") as an unsigned number, mod 100. An
 * entry at rollout R reaches the installs whose bucket is below R; each sequence
 * draws its own buckets.
 */
internal fun rolloutBucket(installId: String, sequence: Long): Int {
  val h = "$installId:$sequence".encodeUtf8().sha256()
  val first = ((h[0].toLong() and 0xff) shl 24) or ((h[1].toLong() and 0xff) shl 16) or
    ((h[2].toLong() and 0xff) shl 8) or (h[3].toLong() and 0xff)
  return (first % 100).toInt()
}

private val SEGMENT = Regex("[A-Za-z0-9._-]+")
private val SHA256 = Regex("[0-9a-f]{64}")
private val SHAPE = Regex("[0-9a-f]{16}")

/** The manifest metadata key that carries the publish sequence, inside the signed part of the manifest. */
internal const val SEQUENCE_METADATA_KEY = "keliver.sequence"
private val SEQUENCE_TEXT = Regex("[1-9][0-9]{0,17}")

/** The signed sequence in a (verified) manifest's metadata; null when absent or malformed. */
internal fun manifestSequence(metadata: Map<String, String>): Long? =
  metadata[SEQUENCE_METADATA_KEY]?.takeIf { SEQUENCE_TEXT.matches(it) }?.toLong()

/** The same, read from a manifest's JSON before Zipline has verified it: used only to refuse. */
internal fun manifestSequence(manifestJson: String): Long? = runCatching {
  val metadata = (parseServed(manifestJson) as JsonObject)["metadata"] as? JsonObject
  (metadata?.get(SEQUENCE_METADATA_KEY) as? JsonPrimitive)?.takeIf { it.isString }?.content
}.getOrNull()?.takeIf { SEQUENCE_TEXT.matches(it) }?.toLong()

/** Why a manifest at [sequence] must not run on a host whose floor is [floor], or null when it may. */
internal fun rollbackProblem(sequence: Long?, floor: Long): String? = when {
  floor <= 0 -> null
  sequence == null -> "rollback refused: the manifest carries no signed sequence, and this host has run sequence $floor"
  sequence < floor -> "rollback refused: sequence $sequence is below $floor, the highest this host has run"
  else -> null
}

/** The newest usable entry: its channel, manifest path (relative to `<server>/bundles/`) and that manifest's sha256. */
internal data class IndexPick(val sequence: Long, val manifestPath: String, val manifestSha256: String, val channel: String = DEFAULT_CHANNEL)

/**
 * The entry this host should load from [indexJson], or a reason there is none.
 *
 * An entry is usable when its channel is [channel] or [DEFAULT_CHANNEL], it carries no constraint
 * this host doesn't know, its constraints admit [facts], its widget version is
 * at most [widgetVersion], every capability it requires is in [capabilities],
 * and its manifest path and sha256 are well formed. Of those, the highest
 * `sequence` wins. `format`, `sequence`, `widgetVersion` and the constraints are
 * JSON numbers; a quoted number makes the entry (or the index) unusable.
 *
 * Constraints (W4.5):
 * - `minHostVersion` / `maxHostVersion`: this host's version must be within
 *   them; a host whose version is unknown skips any entry that has them.
 * - `rollout` (0..100): only installs whose [rolloutBucket] is below it. It
 *   gates only sequences above the host's floor: a host that has already run a
 *   sequence keeps it when its rollout is lowered or halted.
 * - `engine` (NF2): the entry is taken only by a host whose [HostFacts.engine] it names; an entry
 *   without it is for [DEFAULT_ENGINE]. A release with no entry for this host's engine is skipped,
 *   as an unmet constraint is.
 * - `compose` (MS4-23): each generated group (and the values lock) at a level, all of which this
 *   host's [HostFacts.compose] must meet ([composeProblem]).
 * - `requires`: names of checks a host must know, all of them in [HOST_REQUIREMENTS]
 *   ([requiresProblem] holds the signed manifest to the same).
 */
internal fun pickFromIndex(
  indexJson: String,
  capabilities: Collection<String>,
  widgetVersion: Int = HOST_WIDGET_VERSION,
  channel: String = DEFAULT_CHANNEL,
  facts: HostFacts = HostFacts(installId = "", hostVersion = null, floor = 0),
): Result<IndexPick> = runCatching {
  // The hosts stop reading past MAX_INDEX_BYTES; this holds for any other caller.
  // (A string longer than that in chars is longer in UTF-8 bytes too.)
  if (indexJson.length > MAX_INDEX_BYTES) throw IOException("the index is larger than $MAX_INDEX_BYTES bytes")
  val root = parseServed(indexJson) as? JsonObject ?: throw IOException("the index is not a JSON object")
  val format = (root["format"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
  if (format != 1) throw IOException("index format $format is not 1")
  val entries = root["entries"] as? JsonArray ?: throw IOException("the index has no entries")
  entries.mapNotNull { usable(it as? JsonObject ?: return@mapNotNull null, capabilities, widgetVersion, channel, facts) }
    .maxByOrNull { it.sequence }
    ?: throw IOException("no compatible entry among ${entries.size} (channel $channel, widget version $widgetVersion, capabilities $capabilities, engine ${facts.engine})")
}

private fun usable(e: JsonObject, capabilities: Collection<String>, widgetVersion: Int, channel: String, facts: HostFacts): IndexPick? {
  // Numbers are JSON numbers: "8" (a string) is not a sequence, a widget version or a constraint.
  val sequence = (e["sequence"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it > 0 } ?: return null
  if (sequence <= facts.setAside) return null
  val entryChannel = when (val c = e["channel"]) {
    null -> DEFAULT_CHANNEL
    else -> (c as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
  }
  if (entryChannel != channel && entryChannel != DEFAULT_CHANNEL) return null
  val constraints = when (val c = e["constraints"]) {
    null -> null
    is JsonObject -> c.takeIf { KNOWN_CONSTRAINTS.containsAll(c.keys) && admits(c, sequence, facts) } ?: return null
    else -> return null
  }
  // MS4-32 R1: a host that renders only generated groups takes no entry that carries no `compose` constraint.
  if (!facts.legacy && constraints?.containsKey("compose") != true) return null
  // NF2: only an entry for this host's engine; one that names none is for DEFAULT_ENGINE.
  if (indexEngine(constraints) != facts.engine) return null
  val wv = (e["widgetVersion"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return null
  if (wv > widgetVersion) return null
  val required = (e["capabilities"] as? JsonArray ?: return null).map {
    (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null
  }
  if (!capabilities.containsAll(required)) return null
  val manifest = (e["manifest"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
  if (!manifestPathOk(manifest)) return null
  val sha = (e["manifestSha256"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.lowercase() ?: return null
  if (!SHA256.matches(sha)) return null
  return IndexPick(sequence, manifest, sha, entryChannel)
}

/** Whether [constraints] (only known keys) admit this host for [sequence]. A malformed value admits nobody. */
private fun admits(constraints: JsonObject, sequence: Long, facts: HostFacts): Boolean {
  fun number(key: String): Long? = (constraints[key] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
  if ("minHostVersion" in constraints) {
    val min = number("minHostVersion") ?: return false
    if (facts.hostVersion == null || facts.hostVersion < min) return false
  }
  if ("maxHostVersion" in constraints) {
    val max = number("maxHostVersion") ?: return false
    if (facts.hostVersion == null || facts.hostVersion > max) return false
  }
  if ("rollout" in constraints) {
    val rollout = number("rollout")?.takeIf { it in 0..100 } ?: return false
    if (sequence > facts.floor && rolloutBucket(facts.installId, sequence) >= rollout) return false
  }
  if ("bridges" in constraints) {
    val needed = indexBridges(constraints["bridges"]) ?: return false
    if (bridgeProblem(needed, facts.bridges) != null) return false
  }
  if ("compose" in constraints) {
    val needed = indexCompose(constraints["compose"]) ?: return false
    if (composeProblem(needed, facts.compose) != null) return false
  }
  if ("requires" in constraints) {
    val required = constraints["requires"] as? JsonArray ?: return false
    if (!required.all { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content in HOST_REQUIREMENTS }) return false
  }
  return true
}

/** MS4-23: an entry's `compose` constraint (`{"10": 19, "values": 1}`), or null when malformed. */
private fun indexCompose(element: Any?): Map<String, Int>? {
  val o = element as? JsonObject ?: return null
  return o.mapValues { (key, v) ->
    if (!composeKeyOk(key)) return null
    (v as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 1 } ?: return null
  }
}

/** The engine an entry with [constraints] is for: its `engine` constraint, else [DEFAULT_ENGINE]; null when malformed. */
private fun indexEngine(constraints: JsonObject?): String? {
  val e = constraints?.get("engine") ?: return DEFAULT_ENGINE
  return (e as? JsonPrimitive)?.takeIf { it.isString && ENGINE_ID.matches(it.content) }?.content
}

/** An entry's `bridges` constraint (`{"ShopActions": {"min": 2, "shape": "…"}}`), or null when malformed. */
private fun indexBridges(element: Any?): Map<String, NeededBridge>? {
  val o = element as? JsonObject ?: return null
  return o.mapValues { (name, v) ->
    if (!BRIDGE_NAME.matches(name)) return null
    val b = v as? JsonObject ?: return null
    if (!setOf("min", "shape").containsAll(b.keys)) return null
    val min = (b["min"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 1 } ?: return null
    val shape = when (val sh = b["shape"]) {
      null -> null
      else -> (sh as? JsonPrimitive)?.takeIf { it.isString && SHAPE.matches(it.content) }?.content ?: return null
    }
    NeededBridge(min, shape)
  }
}

/**
 * The release owner's start policy override for [channel] in [indexJson] (StartPolicy.kt;
 * docs/DEVICE_HOST.md, "Start policy"): the top-level `startPolicy` object's value for [channel],
 * else for [DEFAULT_CHANNEL], as written; null when there is none, or the index or the value is
 * malformed. The host keeps only a value it knows (KeliverStartPolicy.parse); anything else means
 * the app's own setting. It never affects which entry [pickFromIndex] picks.
 */
internal fun indexStartPolicy(indexJson: String, channel: String = DEFAULT_CHANNEL): String? = runCatching {
  if (indexJson.length > MAX_INDEX_BYTES) return@runCatching null
  val root = parseServed(indexJson) as? JsonObject ?: return@runCatching null
  val byChannel = root[START_POLICY_INDEX_KEY] as? JsonObject ?: return@runCatching null
  fun valueFor(c: String) = (byChannel[c] as? JsonPrimitive)?.takeIf { it.isString }?.content
  valueFor(channel) ?: valueFor(DEFAULT_CHANNEL)
}.getOrNull()

/** A relative path under bundles/: no scheme, no leading '/', no '.' or '..' segment. */
internal fun manifestPathOk(path: String): Boolean =
  path.split('/').all { SEGMENT.matches(it) && it != "." && it != ".." }

/**
 * Zipline's HTTP client, with the manifest at [manifestUrl] held to [sha256]
 * (when the index gave one) and to the index's [indexSequence] with it (a manifest signed
 * for another sequence is refused: else a server could name the running release at a new
 * path with a higher sequence, and every check would take it for newer), and to the rollback floor, read from [floor] at the
 * moment the manifest arrives (a restart after a crash sees a floor raised since
 * the host started). Both checks run on the
 * very bytes Zipline then verifies and loads, so there is no second fetch to
 * differ from the first. They only ever refuse: a sequence read here is not yet
 * verified, so it never raises the floor. Every other download is only held to its
 * time ([MANIFEST_BUDGET_MILLIS], [MODULE_BUDGET_MILLIS], and [limitLoad]'s for a
 * whole load); [delegate], each host's own client, holds every one to
 * [MAX_DOWNLOAD_BYTES], and all of a load to [MAX_LOAD_BYTES], as they arrive.
 *
 * [crash] (WS6) refuses a set-aside sequence there too. [pinLocal] serves the
 * bundle crash rollback goes back to from this install's own copy, not the network.
 *
 * [pin] adds another manifest to check (W5: an update, or the fall-back to the
 * last good bundle) before the host hands Zipline its URL. Earlier pins stay:
 * a download still in flight for one of them is checked as before, and a pin
 * without a hash never erases one a URL already has. The host's one Treehouse
 * app keeps this one client for its whole life. Called from one thread (the
 * host's main thread).
 */
internal class ManifestPinningHttpClient(
  private val delegate: ZiplineHttpClient,
  manifestUrl: String,
  sha256: String?,
  private val floor: () -> Long = { 0 },
  private val crash: CrashGuard? = null,
  /** NF2: the engine this host links; a manifest for another is refused (engineProblem). */
  private val engine: String = DEFAULT_ENGINE,
  /** MS4-23: the generated-API levels this host renders; a manifest needing more is refused (composeProblem). */
  private val compose: Map<String, Int> = HOST_COMPOSE_LEVELS,
  /** MS4-32 R1: whether this host renders the legacy schema; when not, a manifest without `keliver.compose` is refused. */
  private val legacy: Boolean = HOST_SERVES_LEGACY,
  /** This build's channel, lowest sequence and app; a manifest for another is refused ([audienceProblem]). */
  private val audience: BundleAudience = BundleAudience(),
  private val timeSource: TimeSource = TimeSource.Monotonic,
  /** The sequence the index names for [manifestUrl], held with [sha256] (none without it). */
  indexSequence: Long? = null,
  private val bridges: () -> Map<String, HostBridge> = { emptyMap() },
) : ZiplineHttpClient() {
  /** Manifest URL -> the sha256 the index holds it to (null: the floor only). Copied on write. */
  @Volatile private var pinned: Map<String, String?> = mapOf(manifestUrl to sha256)

  /** Manifest URL -> the sha256 and the sequence the index last named for it ([indexNamed]). Copied on write. */
  @Volatile private var named: Map<String, Pair<String, Long>> =
    if (sha256 != null && indexSequence != null) mapOf(manifestUrl to (sha256 to indexSequence)) else emptyMap()

  /**
   * What an index entry named: [manifestUrl] at [sequence], held to [sha256]. Whenever that URL is held to
   * that sha256 ([pin]), its manifest must be signed for that sequence too. Either null: nothing to hold.
   */
  fun indexNamed(manifestUrl: String, sha256: String?, sequence: Long?) {
    if (sha256 != null && sequence != null) named = named + (manifestUrl to (sha256 to sequence))
  }

  /** WS6: manifest URL -> this install's own copy of its manifest, served without the network. Copied on write. */
  @Volatile private var local: Map<String, KeptBundle> = emptyMap()

  /** The recorded release's manifest URL, and this install's own copy of its manifest, when there is one ([serveStored]). */
  @Volatile private var stored: Pair<String, () -> KeptBundle?>? = null

  /** The manifest each pinned URL last served, after its checks (WS6 keeps the one that proves healthy). Copied on write. */
  @Volatile private var served: Map<String, ByteString> = emptyMap()

  /** The time of the load in progress, when it is held to one in all ([limitLoad]). */
  @Volatile private var limit: LoadLimit? = null

  /** What the files of the load in progress hold ([MAX_LOAD_BYTES]); a new one with each load. */
  @Volatile private var loadBytes = MutableStateFlow(0L)

  /**
   * Hold the load about to start to [LOAD_BUDGET_MILLIS] in all: a good bundle is cached, and the
   * host falls back to it when this load fails. Until [loadDone], or the next [pin], [pinFallback]
   * or [pinLocal].
   */
  fun limitLoad() {
    limit = LoadLimit(timeSource)
  }

  /**
   * [pin] the fall-back to the last good bundle, with a deadline of its own ([LOAD_BUDGET_MILLIS]):
   * the record says it ran here, not that its files are still in Zipline's cache (Zipline does not
   * say which are), so what is missing comes from the network, most likely from the same server.
   */
  fun pinFallback(manifestUrl: String) {
    pin(manifestUrl, null)
    limitLoad()
    // A manifest from the cache is no download, so the count to TOGETHER_MILLIS starts here; one
    // from the network starts it again when it arrives.
    limit?.manifestArrived()
  }

  /** The load came to its end: a later one (a restart after a crash) is not held to its time. */
  fun loadDone() {
    limit = null
  }

  /**
   * WS6: serve [kept]'s manifest for its URL from this install's own copy (crash rollback goes
   * back to it), never from the network. It is held to its kept sequence exactly, which may be
   * below the floor (CrashGuard.rollbackTo decides that it may), and to the bridges; Zipline
   * verifies its signature, and fetches its modules (from its cache, or the network) by the
   * sha256 each has in that signed manifest. Only the latest is held, and only until another
   * URL is [pin]ned: a later update at that URL comes from the network, through the floor.
   * Pinning the same URL again keeps this copy, so every published sequence needs its own
   * manifest URL (keliver-publish writes each to `v<N>/`).
   */
  fun pinLocal(kept: KeptBundle) {
    limit = null
    loadBytes = MutableStateFlow(0L)
    local = mapOf(kept.manifestUrl to kept)
  }

  /**
   * A start from the cache asks for the recorded release at [manifestUrl]. When Zipline's cache holds
   * another one, or none ([cachedBundleProblem]), Zipline fetches that URL: serve it this install's own
   * manifest ([copy], asked at each download: [keptAsStored]), so that it starts at once, and offline too;
   * its modules come from Zipline's cache by their sha256. The copy passes every check a downloaded
   * manifest does but the index's sha256, as the cached release would: it is held to the recorded one.
   * No copy: the server's. Neither: the load fails, and the host says that the bundle did not load, and
   * loads again when it is asked to.
   *
   * Until [manifestUrl] is [pin]ned again, for what the server has there now. Another URL's pin leaves
   * it: a newer release loads beside the stored one. Call it after the [pin] of its own URL.
   */
  fun serveStored(manifestUrl: String, copy: () -> KeptBundle?) {
    stored = manifestUrl to copy
  }

  /** The manifest [manifestUrl] last served (pinned URLs only), as text; null when none did. */
  fun servedManifest(manifestUrl: String): String? = served[manifestUrl]?.utf8()

  /**
   * The sha256 (hex) of the manifest bytes [manifestUrl] last served (pinned URLs only), after its
   * checks; null when none did. Recorded with the last good bundle: a PARALLEL start confirms its
   * cached release only when the index holds the same URL to this same sha256 (StartPolicy.kt).
   */
  fun servedSha256(manifestUrl: String): String? = served[manifestUrl]?.sha256()?.hex()

  /**
   * Hold [manifestUrl] to [sha256] and to the floor, and to the index's [sequence] for that sha256
   * ([indexNamed]). A null [sha256] (no index hash: the last good bundle's URL) keeps a hash the URL is
   * already held to.
   */
  fun pin(manifestUrl: String, sha256: String?, sequence: Long? = null) {
    limit = null
    loadBytes = MutableStateFlow(0L)
    indexNamed(manifestUrl, sha256, sequence)
    pinned = pinned + (manifestUrl to (sha256 ?: pinned[manifestUrl]))
    local = local.filterKeys { it == manifestUrl } // WS6: the kept manifest serves only until another URL is pinned
    if (stored?.first == manifestUrl) stored = null
  }

  /** The sha256 [manifestUrl] is held to, or null (none, or not pinned). */
  fun pinnedSha256(manifestUrl: String): String? = pinned[manifestUrl]

  override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
    local[url]?.let { kept ->
      if (manifestSequence(kept.manifest) != kept.sequence) throw IOException("the kept manifest for $url is not sequence ${kept.sequence}")
      audienceProblem(manifestMetadata(kept.manifest), audience)?.let { throw IOException(it) }
      manifestBridgeProblem(manifestBridges(kept.manifest), bridges())?.let { throw IOException(it) }
      manifestComposeProblem(manifestCompose(kept.manifest), compose, legacy)?.let { throw IOException(it) }
      engineProblem(manifestEngine(kept.manifest), engine)?.let { throw IOException(it) }
      return kept.manifest.encodeUtf8().also { served = served + (url to it) }
    }
    val copy = stored?.takeIf { it.first == url }?.second?.invoke()?.takeIf { it.manifestUrl == url }
    val body = if (copy == null) {
      fetch(url, requestHeaders)
    } else {
      loadBytes = MutableStateFlow(0L) // a manifest starts a load
      limit?.manifestArrived()
      copy.manifest.encodeUtf8()
    }
    val pinned = pinned
    if (url in pinned) {
      if (body.size > MAX_MANIFEST_BYTES) throw IOException(tooLarge(url, MAX_MANIFEST_BYTES))
      val sha256 = pinned[url]
      val indexSequence = if (sha256 != null && copy == null) {
        val actual = body.sha256().hex()
        if (actual != sha256) throw IOException("manifest sha256 mismatch: $url is $actual, the index says $sha256")
        named[url]?.takeIf { it.first == sha256 }?.second
      } else {
        null
      }
      val json = body.utf8()
      // Before anything parses it, here or in Zipline.
      jsonDepthProblem(json)?.let { throw IOException("the manifest $url is $it") }
      val sequence = manifestSequence(json)
      // The floor first: an old release offered again under a new sequence is refused as the rollback it is.
      rollbackProblem(sequence, floor())?.let { throw IOException(it) }
      // The index's entry is its hash and its sequence together. A manifest with no signed sequence is the floor's to refuse.
      if (indexSequence != null && sequence != null && sequence != indexSequence) {
        throw IOException("manifest sha256 mismatch: $url has signed sequence $sequence, and the index names $indexSequence for it")
      }
      crash?.setAsideProblem(sequence)?.let { throw IOException(it) }
      audienceProblem(manifestMetadata(json), audience)?.let { throw IOException(it) }
      manifestBridgeProblem(manifestBridges(json), bridges())?.let { throw IOException(it) }
      // MS4-23: before Zipline downloads any module, which this host could not render.
      manifestComposeProblem(manifestCompose(json), compose, legacy)?.let { throw IOException(it) }
      // NF2: before Zipline downloads any module, which this engine could not load.
      engineProblem(manifestEngine(json), engine)?.let { throw IOException(it) }
      served = served + (url to body)
    }
    return body
  }

  /** [url] from the network, within its own budget and what is left of the load's ([limitLoad]). */
  private suspend fun fetch(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
    val limit = limit
    if (url in pinned) {
      loadBytes = MutableStateFlow(0L) // a manifest starts a load
      return fetchWithin(limit.leftOf(MANIFEST_BUDGET_MILLIS), url, requestHeaders).also { limit?.manifestArrived() }
    }
    if (limit == null) return fetchWithin(MODULE_BUDGET_MILLIS, url, requestHeaders)
    // One module at a time holds the line, and is never interrupted. The others download beside it
    // for TOGETHER_MILLIS; then they wait for the line and start again, alone.
    if (!limit.line.tryLock()) {
      withTimeoutOrNull(limit.leftTogether()) { counted(url, requestHeaders) }?.let { return it }
      limit.line.lock()
    }
    try {
      return fetchWithin(limit.leftOf(MODULE_BUDGET_MILLIS), url, requestHeaders)
    } finally {
      limit.line.unlock()
    }
  }

  private suspend fun fetchWithin(budget: Long, url: String, requestHeaders: List<Pair<String, String>>): ByteString =
    withTimeoutOrNull(budget) { counted(url, requestHeaders) }
      ?: throw IOException("download timed out: $url did not arrive within $budget ms")

  /** [url] from [delegate], which counts what arrives into this load's [MAX_LOAD_BYTES]. */
  private suspend fun counted(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
    val arriving = ArrivingBytes(loadBytes)
    var arrived = false
    try {
      return withContext(arriving) { delegate.download(url, requestHeaders) }.also { arrived = true }
    } finally {
      if (!arrived) arriving.giveUp()
    }
  }

  override suspend fun openDevelopmentServerWebSocket(
    url: String,
    requestHeaders: List<Pair<String, String>>,
  ): Flow<String> = delegate.openDevelopmentServerWebSocket(url, requestHeaders)
}

/** One load's time in all ([LOAD_BUDGET_MILLIS]), from now. */
private class LoadLimit(private val timeSource: TimeSource) {
  private val end: TimeMark = timeSource.markNow() + LOAD_BUDGET_MILLIS.milliseconds

  @Volatile private var togetherEnd: TimeMark = end

  /** Held by the one module download that nothing but its time interrupts. */
  val line = Mutex()

  fun manifestArrived() {
    togetherEnd = timeSource.markNow() + TOGETHER_MILLIS.milliseconds
  }

  fun left(): Long = (-end.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0)

  fun leftTogether(): Long = minOf(left(), (-togetherEnd.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0))
}

/** The smaller of [budget] and what is left of the load; [budget] when the load is not limited. */
private fun LoadLimit?.leftOf(budget: Long): Long = if (this == null) budget else minOf(budget, left())

/**
 * Why a bundle in Zipline's cache (a verified manifest at [sequence]) must not run on a cache
 * start: W4's floor and a set-aside sequence (WS6), except that the bundle crash rollback goes
 * back to ([CrashGuard.rollbackTo]) may run below the floor.
 *
 * And it must be the release this start is for. Zipline's cache hands over the manifest it stored
 * last, whatever URL is asked for, so it can be one that was only downloaded, never ran here, and
 * may have been withdrawn since. A release above the floor runs from the cache only when it is
 * [expected]: the last good one the host recorded, or, while crash rollback goes back, the kept one.
 * Null: none recorded (an install from before the record), so the floor alone decides. Refused, the
 * release this start is for loads by its URL: from the manifest this install keeps of it
 * ([ManifestPinningHttpClient.serveStored], [ManifestPinningHttpClient.pinLocal]), else from the server.
 */
internal fun cachedBundleProblem(sequence: Long?, floor: Long, crash: CrashGuard?, expected: Long? = null): String? {
  if (sequence != null && sequence == crash?.rollbackTo(floor)?.sequence) return null
  rollbackProblem(sequence, floor)?.let { return it }
  crash?.setAsideProblem(sequence)?.let { return it }
  if (expected == null || sequence == expected || (sequence != null && sequence <= floor)) return null
  return "the cache holds ${if (sequence == null) "a bundle with no sequence" else "sequence $sequence"}, which has not run here; this start is for sequence $expected"
}

/**
 * The manifest crash rollback keeps ([kept]: CrashGuard.kept), when it is the last good release's as the host
 * recorded it ([sequence]; [sha256]: its manifest's, null when not recorded). Null otherwise: not healthy yet, loaded
 * only from the cache, too large to keep, or crash rollback is off.
 */
internal fun keptAsStored(kept: KeptBundle?, sequence: Long?, sha256: String?): KeptBundle? =
  kept?.takeIf { it.sequence == sequence && (sha256 == null || it.manifest.encodeUtf8().sha256().hex() == sha256) }

/**
 * Why a bundle in Zipline's cache (its verified manifest's [metadata]) must not run on a cache start
 * (MS4-32 slice 1; both hosts' AcceptCachedBundle ask it): the floor, a set-aside sequence and
 * another release than this start is for ([cachedBundleProblem]), whom the bundle is for ([audienceProblem]), B4's bridge check, NF2's engine check, then MS4-23's generated-API levels
 * ([manifestComposeProblem]: a missing level, or, when the host does not render the legacy schema
 * ([legacy] false), a manifest with no `keliver.compose` field). Null: the cache may be used.
 */
internal fun cachedManifestProblem(
  metadata: Map<String, String>,
  floor: Long,
  crash: CrashGuard?,
  bridges: Map<String, HostBridge>,
  engine: String,
  compose: Map<String, Int> = HOST_COMPOSE_LEVELS,
  legacy: Boolean = HOST_SERVES_LEGACY,
  audience: BundleAudience = BundleAudience(),
  expected: Long? = null,
): String? = cachedBundleProblem(manifestSequence(metadata), floor, crash, expected)
  ?: audienceProblem(metadata, audience)
  ?: manifestBridgeProblem(metadata[BRIDGES_METADATA_KEY], bridges)
  ?: engineProblem(metadata[ENGINE_METADATA_KEY], engine)
  ?: manifestComposeProblem(metadata[COMPOSE_METADATA_KEY], compose, legacy)

/**
 * MS4-04: the outcome of a report that the bundle a load runs used a tag the host's schema lacks
 * (an unknown widget, modifier, property, children or event tag), sent once per tag for that load.
 * The host ignores the tag and shows the rest; the report's reason is `schema-mismatch`, and its
 * detail (the app's only) names the tag, `unknown widget 12`. Only hosts that declare
 * `keliver.schemaMismatchReports@1` (HostFeatures.kt, from the 0.5 line) send it.
 */
internal const val SCHEMA_MISMATCH_OUTCOME = "schema-mismatch"

/**
 * The reason a report sends off the device (W6): a fixed category, never the
 * exception text, which can carry addresses, file paths or URLs. The full text
 * stays with the app (KeliverHost.reports / Keliver.onReport).
 */
internal fun reportReason(outcome: String, detail: String): String {
  val d = detail.lowercase()
  return when {
    outcome == "refused" -> "config"
    // A guest over one of its limits (the 0.5 line), while it runs or loads: the words are keliver-treehouse-host's.
    detail.startsWith("the screen's code did not answer for ") -> "no-answer"
    detail.startsWith("the screen's code ") && "more memory than its limit" in detail -> "memory-limit"
    outcome == "screen-failed" -> "exception"
    // MS4-04: the detail names the unknown tag; the report carries only the category.
    outcome == SCHEMA_MISMATCH_OUTCOME -> "schema-mismatch"
    // WS6: what the host runs in place of the bundle it set aside.
    outcome == CRASH_ROLLBACK_OUTCOME -> when {
      CRASH_TO_APP_VIEW in detail -> "app-view"
      CRASH_TO_NEWER in detail -> "newer-bundle"
      else -> "previous-good"
    }
    d.isEmpty() -> ""
    SET_ASIDE_REFUSED in d -> "set-aside"
    "sha256 mismatch" in d -> "sha256-mismatch"
    "rollback refused" in d -> "below-floor"
    // Before "signature": a bridge's text can name a contract, never a signature.
    "bridge bind failed" in d -> "bridge-bind"
    "bridge refused: the bundle was built against another" in d -> "bridge-shape"
    "bridge refused" in d -> "bridge-missing"
    // MS4-32 R1: no keliver.compose on a host that renders only generated groups: the fix is the guest's (the plugin), not the host's.
    "compose refused: the bundle carries no" in d -> "compose-legacy"
    // MS4-23: a generated group (or level) this host does not render, or a malformed keliver.compose.
    "compose refused" in d -> "compose-missing"
    "engine refused" in d -> "engine"
    // A file past MAX_DOWNLOAD_BYTES (or a manifest past MAX_MANIFEST_BYTES); one out of time is "network", below.
    "download refused" in d -> "too-large"
    // An index or a manifest nested past MAX_JSON_DEPTH, never parsed.
    "malformed: nested" in d -> "malformed"
    // Signed for another channel or another app, or requiring a check this host does not have.
    "channel refused" in d -> "channel"
    "app refused" in d -> "app"
    "requires refused" in d -> "requires"
    "signature" in d || "verif" in d -> "signature"
    "lookup failed" in d || "nothing is cached" in d -> "lookup-failed"
    listOf("timeout", "timed out", "connect", "unreachable", "resolve", "unknownhost", "network", "offline", "reset").any { it in d } -> "network"
    else -> "other"
  }
}

/**
 * What a log line says of [e]: its message in a debug build ([debugBuild]), its class alone in any
 * other. A guest's exception can quote what it was handling (a JSON parser's error quotes the answer,
 * so a name or a phone number), and a release build's log ends up in bug reports. The app still gets
 * the whole text (KeliverHost.reports / Keliver.onReport), to send where it chooses.
 */
internal fun failureForLog(e: Throwable, debugBuild: Boolean): String {
  val name = e::class.simpleName ?: "an exception"
  return if (debugBuild) e.message ?: name else name
}

/**
 * [failureForLog] for a guest that was ended. In a release build the class name is obfuscated, so the
 * report's word follows it: `no-answer` or `memory-limit` ([reportReason]) for a guest over a limit,
 * else `screen-failed`, the report's outcome. Never the message, nor a word taken from the guest's own.
 */
internal fun guestFailureForLog(e: Throwable, debugBuild: Boolean): String {
  val said = failureForLog(e, debugBuild)
  if (debugBuild) return said
  val outcome = "screen-failed"
  val reason = reportReason(outcome, e.message.orEmpty())
  return "$said, ${if (reason == "exception") outcome else reason}"
}

/**
 * What a log line says of why the host refused a bundle, or could not get one: the whole [reason] in a
 * debug build, its category ([reportReason], a fixed set) in any other, because the text can carry a
 * URL or quote the bundle server's answer.
 */
internal fun refusalForLog(reason: String, debugBuild: Boolean): String =
  if (debugBuild) reason else reportReason("", reason).ifEmpty { "other" }

/** [refusalForLog] in brackets, for the end of a line's clause; nothing when no [reason] is known. */
internal fun reasonForLog(reason: String?, debugBuild: Boolean): String =
  if (reason == null) "" else " (${refusalForLog(reason, debugBuild)})"

/** [failureForLog] for a failed lookup or load, with the category of its text in a release build. */
internal fun loadFailureForLog(e: Throwable, debugBuild: Boolean): String {
  val said = failureForLog(e, debugBuild)
  return if (debugBuild) said else "$said, ${refusalForLog(e.message.orEmpty(), false)}"
}

/** What the bundle server sent, for the end of a log line: [before] and [answer] in a debug build, nothing in any other. */
internal fun answerForLog(before: String, answer: String, debugBuild: Boolean, after: String = ""): String =
  if (debugBuild) before + answer + after else ""

private val URL_IN_LOG = Regex("""[A-Za-z][A-Za-z0-9+.-]*://\S*[^\s)'";,]""")

/**
 * [line] as a log may have it: whole in a debug build; in any other each URL in it is `<url>`. Both
 * hosts' own lines go through it, so that none names the bundle server or a bundle in a release build.
 */
internal fun urlsForLog(line: String, debugBuild: Boolean): String = if (debugBuild) line else URL_IN_LOG.replace(line, "<url>")

/*
 * W8, signing-key rotation (docs/KEY_ROTATION.md). A host trusts this app's key
 * and, during a rotation, the next one. Zipline 1.22's ManifestVerifier checks
 * only the FIRST signature in a manifest whose name the host trusts, and fails
 * if that one does not verify, so a name must mean the same key to every host
 * and every signer: each key signs under a name of its own, made from its first
 * 16 hex digits, and those signatures come first. The signing block then adds
 * `portal-ed25519`, signed by its first key, LAST: hosts from before W8 trust
 * only that name. A host trusts each of its keys under the key's own name, and
 * its first key under `portal-ed25519` too, so bundles signed before W8 load.
 */

/** The only signature name hosts from before W8 trust. */
internal const val LEGACY_SIGNATURE_NAME = "portal-ed25519"

/** The name a key's own signature carries in a manifest (W8). */
internal fun keySignatureName(publicKeyHex: String): String = "keliver-ed25519-${publicKeyHex.lowercase().take(16)}"

/** The (name, public key hex) pairs a host trusting [publicKeysHex] verifies manifests with, in that order. */
internal fun trustedSignatures(publicKeysHex: List<String>): List<Pair<String, String>> {
  require(publicKeysHex.size in 1..2 && publicKeysHex.toSet().size == publicKeysHex.size) { "one or two distinct keys" }
  return publicKeysHex.map { keySignatureName(it) to it.lowercase() } + (LEGACY_SIGNATURE_NAME to publicKeysHex.first().lowercase())
}

/**
 * The rollback floor across a rotation (W8): the highest of the floors kept for
 * each trusted key ([floors], null where a key has none). A host writes it back
 * under each key, so a key change never lowers it.
 */
internal fun floorAcross(floors: List<Long?>): Long = floors.maxOf { it ?: 0L }
