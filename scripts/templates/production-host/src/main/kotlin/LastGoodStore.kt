/*
 * The record of the last good release in this host's preferences. Scaffolded by keliver-new-production-host.sh.
 * The iOS host has the same rules in LastGoodRecord.kt; its defaults cannot write several values at once, so it keeps them as one.
 */
package @@PACKAGE@@

import android.content.SharedPreferences

/** The last manifest URL that loaded from the network, per key: it says that key's cache holds a bundle. */
internal fun lastGoodKey(cacheName: String) = "lastGoodManifestUrl-$cacheName"
/** The sha256 of the manifest bytes that last good bundle loaded from: a PARALLEL start confirms its cache only at it (StartPolicy.kt). */
internal fun lastGoodShaKey(cacheName: String) = "lastGoodManifestSha256-$cacheName"
/** NF2: the engine of the host that loaded that last good bundle (absent: quickjs-2021, every host before NF2). */
internal fun lastGoodEngineKey(cacheName: String) = "lastGoodEngine-$cacheName"
/** NF5 H0: the signed sequence of that last good bundle, from its own load (absent: none recorded, or none signed). */
internal fun lastGoodSequenceKey(cacheName: String) = "lastGoodSequence-$cacheName"
/** NF5 H0: the digest of that last good bundle's modules, from its own load (ReleaseIdentity.kt; absent: none recorded). */
internal fun lastGoodModuleDigestKey(cacheName: String) = "lastGoodModuleDigest-$cacheName"
/** The URL whose sha256, engine, sequence and digest are recorded: hosts from before them write [lastGoodKey] alone. */
private fun lastGoodRecordUrlKey(cacheName: String) = "lastGoodRecordUrl-$cacheName"

/**
 * Records [release], loaded from [url] by a host of [engine] with the manifest bytes [sha256] names (null: not known), as the last good
 * one; whether it was written. One edit, so written together, and committed before this returns, as the crash ledger is: a record lost to
 * a kill would name the previous release (docs/SHOW_BEFORE_COMPUTE.md 2.8).
 */
internal fun SharedPreferences.writeLastGood(cacheName: String, url: String, sha256: String?, engine: String, release: LoadedRelease): Boolean =
  edit().putString(lastGoodKey(cacheName), url).putString(lastGoodRecordUrlKey(cacheName), url).putString(lastGoodEngineKey(cacheName), engine)
    .apply { if (sha256 != null) putString(lastGoodShaKey(cacheName), sha256) else remove(lastGoodShaKey(cacheName)) }
    .apply { if (release.sequence != null) putLong(lastGoodSequenceKey(cacheName), release.sequence) else remove(lastGoodSequenceKey(cacheName)) }
    .putString(lastGoodModuleDigestKey(cacheName), release.moduleDigest)
    .commit()

/**
 * An app that went back to a version with an older host has that host's URL beside what this host recorded of another release. Those
 * parts do not belong to it, so they are removed, in one edit: the release is then one of which only the URL is known, as after a first
 * update from such a host. No record URL at all counts as another one: a host built from this repository before the record wrote the parts
 * without it, and its release then counts as one of [DEFAULT_ENGINE]; the signed manifest's own engine is still checked before it runs.
 * Called at the beginning of a start, before anything reads a part: no other version of the app runs beside this one.
 */
internal fun SharedPreferences.dropForeignLastGoodParts(cacheName: String) {
  fun url(key: String) = runCatching { getString(key, null) }.getOrNull() // of the wrong type (only tampering writes one): none
  if (url(lastGoodKey(cacheName)) == url(lastGoodRecordUrlKey(cacheName))) return
  val parts = listOf(lastGoodShaKey(cacheName), lastGoodEngineKey(cacheName), lastGoodSequenceKey(cacheName), lastGoodModuleDigestKey(cacheName))
  if (parts.any(::contains)) edit().apply { parts.forEach(::remove) }.commit()
}
