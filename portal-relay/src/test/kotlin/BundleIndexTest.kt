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
@file:Suppress("ktlint:standard:property-naming") // Fixture URLs and manifests, named like constants.

import app.cash.zipline.loader.ZiplineHttpClient
import hosttemplate.CRASH_ROLLBACK_OUTCOME
import hosttemplate.CRASH_TO_APP_VIEW
import hosttemplate.CRASH_TO_NEWER
import hosttemplate.CrashGuard
import hosttemplate.CrashKind
import hosttemplate.CrashStep
import hosttemplate.CrashStore
import hosttemplate.DEFAULT_ENGINE
import hosttemplate.HostFacts
import hosttemplate.KeptBundle
import hosttemplate.MAX_INDEX_BYTES
import hosttemplate.MAX_JSON_DEPTH
import hosttemplate.ManifestPinningHttpClient
import hosttemplate.cachedBundleProblem
import hosttemplate.cachedManifestProblem
import hosttemplate.crashGoingBackTo
import hosttemplate.crashRollbackDetail
import hosttemplate.indexStartPolicy
import hosttemplate.jsonDepthProblem
import hosttemplate.keptAsStored
import hosttemplate.manifestPathOk
import hosttemplate.manifestSequence
import hosttemplate.pickFromIndex
import hosttemplate.reportReason
import hosttemplate.rollbackProblem
import hosttemplate.rolloutBucket
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.IOException

/**
 * The production hosts' index reader and manifest pin: the template source
 * itself (scripts/templates/production-host/src/main/kotlin/BundleIndex.kt),
 * compiled into this test by portal-relay's build.gradle.
 */
class BundleIndexTest {
  private val sha = "ab".repeat(32)
  private val caps = listOf("host-sql@1")

  private fun entry(
    sequence: Long,
    extra: String = "",
    manifest: String = "v$sequence/manifest.zipline.json",
    capabilities: String = "\"host-sql@1\"",
    widgetVersion: Int = 1,
    sha256: String = sha,
  ) = """{"sequence":$sequence,"version":$sequence,"widgetVersion":$widgetVersion,"capabilities":[$capabilities],
    |"manifest":"$manifest","manifestSha256":"$sha256"$extra}
  """.trimMargin()

  private fun index(vararg entries: String) = """{"format":1,"entries":[${entries.joinToString(",")}]}"""

  /** [levels] objects, one in the other. */
  private fun nested(levels: Int) = """{"a":""".repeat(levels) + "1" + "}".repeat(levels)

  /** Refused before it is parsed: the 0.4 line's parser recurses once per level, without limit. */
  @Test
  fun anIndexNestedTooDeepIsNeverParsed() {
    // An index a parser reads without complaint, but for a key the host ignores.
    val deep = index(entry(4, extra = ""","more":${nested(MAX_JSON_DEPTH)}"""))
    val e = pickFromIndex(deep, caps).exceptionOrNull()!!
    assertEquals("malformed: nested deeper than $MAX_JSON_DEPTH levels", e.message)
    assertEquals("malformed", reportReason("no-bundle", e.message!!))
    assertNull(indexStartPolicy("""{"format":1,"startPolicy":{"stable":"network"},"entries":[],"more":${nested(MAX_JSON_DEPTH)}}""", "stable"))
    // 1 MB of nothing but opening brackets, the shape that ends a process.
    assertEquals("malformed", reportReason("no-bundle", jsonDepthProblem("[".repeat(1 shl 20))!!))
  }

  @Test
  fun depthCountsNestingOnly() {
    assertNull(jsonDepthProblem(nested(MAX_JSON_DEPTH)))
    assertTrue(jsonDepthProblem(nested(MAX_JSON_DEPTH + 1)) != null)
    // Side by side, and inside strings (an escaped quote does not end one), brackets nest nothing.
    assertNull(jsonDepthProblem("[" + "[],{},".repeat(1000) + "1]"))
    assertNull(jsonDepthProblem("""{"a":"${"[".repeat(1000)}","b":"\"${"{".repeat(1000)}\\"}"""))
    // A string that ends in an escaped backslash has ended.
    assertTrue(jsonDepthProblem("""["\\",""" + "[".repeat(MAX_JSON_DEPTH)) != null)
  }

  /** The manifest is refused here, before Zipline parses it; the app then runs what it has cached. */
  @Test
  fun aManifestNestedTooDeepNeverReachesZipline() {
    val url = "https://cdn.example/bundles/v4/manifest.zipline.json"
    val body = """{"modules":{},"metadata":{"keliver.sequence":"4"},"more":${nested(MAX_JSON_DEPTH)}}""".encodeUtf8()
    val server = object : ZiplineHttpClient() {
      override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString = body
    }
    val e = assertFailsWith<IOException> { runBlocking { ManifestPinningHttpClient(server, url, body.sha256().hex()).download(url, emptyList()) } }
    assertEquals("malformed", reportReason("fell-back", e.message!!))
  }

  @Test
  fun theHighestSequenceWinsWhateverTheOrder() {
    val pick = pickFromIndex(index(entry(3), entry(9, manifest = "v2/manifest.zipline.json"), entry(5)), caps).getOrThrow()
    assertEquals(9L, pick.sequence)
    assertEquals("v2/manifest.zipline.json", pick.manifestPath)
    assertEquals(sha, pick.manifestSha256)
  }

  @Test
  fun entriesThisHostCannotRunAreSkipped() {
    val skipped = listOf(
      entry(10, extra = ""","channel":"beta""""),
      entry(11, extra = ""","constraints":{"minHostVersion":2}"""),
      entry(12, extra = ""","constraints":"x""""),
      entry(13, widgetVersion = 2),
      entry(14, capabilities = "\"host-sql@1\",\"host-http@1\""),
      entry(15, manifest = "../v1/manifest.zipline.json"),
      entry(16, manifest = "/bundles/v1/manifest.zipline.json"),
      entry(17, manifest = "https://elsewhere.example/m.json"),
      entry(18, sha256 = "abc"),
      entry(19, extra = ""","channel":7"""),
      """{"sequence":20,"widgetVersion":1,"capabilities":[],"manifest":"v20/m.json"}""",
      """{"sequence":-1,"widgetVersion":1,"capabilities":[],"manifest":"v/m.json","manifestSha256":"$sha"}""",
      "42",
    )
    val pick = pickFromIndex(index(entry(1), *skipped.toTypedArray()), caps).getOrThrow()
    assertEquals(1L, pick.sequence)
    // Each one alone gives no bundle at all.
    for (e in skipped) assertTrue(pickFromIndex(index(e), caps).isFailure, e)
  }

  @Test
  fun stableAndAnEmptyConstraintSetAreUsable() {
    assertEquals(4L, pickFromIndex(index(entry(4, extra = ""","channel":"stable","constraints":{}""")), caps).getOrThrow().sequence)
    assertEquals(4L, pickFromIndex(index(entry(4, capabilities = "")), emptyList()).getOrThrow().sequence)
  }

  @Test
  fun aHostTakesItsOwnChannelAndStableAndNoOther() {
    val idx = index(
      entry(3),
      entry(4, extra = ""","channel":"stable""""),
      entry(5, extra = ""","channel":"beta""""),
      entry(6, extra = ""","channel":"canary""""),
    )
    // W4.4: a stable host never sees beta; a beta host gets beta's newest, and is never behind stable.
    assertEquals(4L, pickFromIndex(idx, caps).getOrThrow().sequence)
    assertEquals(5L, pickFromIndex(idx, caps, channel = "beta").getOrThrow().sequence)
    assertEquals(6L, pickFromIndex(idx, caps, channel = "canary").getOrThrow().sequence)
    val stableAhead = index(entry(5, extra = ""","channel":"beta""""), entry(7, extra = ""","channel":"stable""""))
    assertEquals(7L, pickFromIndex(stableAhead, caps, channel = "beta").getOrThrow().sequence)
    // A promotion: the same sequence and manifest on two channels.
    val promoted = index(entry(4), entry(5, extra = ""","channel":"beta""""), entry(5, extra = ""","channel":"stable""""))
    assertEquals(5L, pickFromIndex(promoted, caps).getOrThrow().sequence)
    assertEquals("stable", pickFromIndex(promoted, caps).getOrThrow().channel)
    // A beta host never takes canary, and takes a newest entry with no channel field (stable).
    assertEquals(5L, pickFromIndex(index(entry(5, extra = ""","channel":"beta""""), entry(7, extra = ""","channel":"canary"""")), caps, channel = "beta").getOrThrow().sequence)
    val pick = pickFromIndex(index(entry(5, extra = ""","channel":"beta""""), entry(8)), caps, channel = "beta").getOrThrow()
    assertEquals(8L to "stable", pick.sequence to pick.channel)
  }

  @Test
  fun aRolloutReachesTheInstallsBelowItsPercentageAndHoldsForThoseThatRanIt() {
    fun at(r: Int, seq: Long = 5) = index(entry(4), entry(seq, extra = ""","constraints":{"rollout":$r}"""))
    val install = HostFacts(installId = "install-a", hostVersion = 1, floor = 4)
    assertEquals(4L, pickFromIndex(at(0), caps, facts = install).getOrThrow().sequence) // 0%: nobody new
    assertEquals(5L, pickFromIndex(at(100), caps, facts = install).getOrThrow().sequence) // 100%: everybody
    // A halted (0%) rollout still reaches a host that already ran it: its floor is at that sequence.
    assertEquals(5L, pickFromIndex(at(0), caps, facts = install.copy(floor = 5)).getOrThrow().sequence)
    // In between: exactly the installs whose bucket is below the percentage, and the same answer every time.
    val ids = (1..400).map { "install-$it" }
    val reached = ids.count { id -> pickFromIndex(at(30), caps, facts = HostFacts(id, 1, 4)).getOrThrow().sequence == 5L }
    assertEquals(ids.count { rolloutBucket(it, 5) < 30 }, reached)
    assertTrue(reached in 80..160, "about 30% of 400, got $reached")
    // Known answers, computed independently (python: int.from_bytes(sha256(b"install-a:5")[:4], "big") % 100):
    // a change to the formula would silently re-bucket every install.
    assertEquals(59, rolloutBucket("install-a", 5))
    assertEquals(48, rolloutBucket("install-b", 7))
    assertEquals(31, rolloutBucket("", 1))
    assertTrue(ids.all { rolloutBucket(it, 7) in 0 until 100 })
    // A malformed rollout admits nobody.
    for (bad in listOf("101", "-1", "\"50\"", "50.5", "null", "true", "99999999999999999999", "{}")) {
      val idx = index(entry(4), entry(5, extra = ""","constraints":{"rollout":$bad}"""))
      assertEquals(4L, pickFromIndex(idx, caps, facts = install).getOrThrow().sequence, bad)
    }
  }

  @Test
  fun hostVersionGatesSkipHostsOutsideThem() {
    val idx = index(
      entry(4),
      entry(5, extra = ""","constraints":{"minHostVersion":3}"""),
      entry(6, extra = ""","constraints":{"maxHostVersion":1}"""),
    )
    fun pick(v: Long?) = pickFromIndex(idx, caps, facts = HostFacts("i", v, 0)).getOrThrow().sequence
    assertEquals(6L, pick(1)) // 6 needs at most 1
    assertEquals(4L, pick(2)) // neither: 5 needs 3, 6 needs at most 1
    assertEquals(5L, pick(3))
    assertEquals(4L, pick(null)) // an unknown host version takes no gated entry
    // Gates hold even below the floor (unlike a rollout): they are about what the code needs.
    val gated = index(entry(4), entry(5, extra = ""","constraints":{"minHostVersion":9}"""))
    assertEquals(4L, pickFromIndex(gated, caps, facts = HostFacts("i", 1, 5)).getOrThrow().sequence)
    // A constraint this host does not know still skips the entry.
    val unknown = index(entry(4), entry(5, extra = ""","constraints":{"region":"eu"}"""))
    assertEquals(4L, pickFromIndex(unknown, caps, facts = HostFacts("i", 1, 0)).getOrThrow().sequence)
  }

  @Test
  fun anIndexThatIsNotFormatOneIsRefused() {
    for (bad in listOf("nope", "[]", """{"format":2,"entries":[${entry(1)}]}""", """{"entries":[${entry(1)}]}""", """{"format":1}""")) {
      assertTrue(pickFromIndex(bad, caps).isFailure, bad)
    }
  }

  @Test
  fun quotedNumbersAreNotNumbers() {
    // An entry whose sequence or widget version is a string is unusable; the rest still count.
    val pick = pickFromIndex(
      index(
        entry(3),
        entry(9).replace("\"sequence\":9", "\"sequence\":\"9\""),
        entry(8).replace("\"widgetVersion\":1", "\"widgetVersion\":\"1\""),
        entry(7, extra = ""","constraints":{"maxHostVersion":"9"}"""),
      ),
      caps,
      facts = HostFacts("i", 5, 0),
    ).getOrThrow()
    assertEquals(3L, pick.sequence)
    assertTrue(pickFromIndex("""{"format":"1","entries":[${entry(1)}]}""", caps).isFailure)
  }

  @Test
  fun anIndexLargerThanTheLimitIsRefused() {
    val small = index(entry(1))
    // Padded with JSON whitespace: exactly at the limit is read, one byte over is not.
    val atLimit = small + " ".repeat((MAX_INDEX_BYTES - small.length).toInt())
    assertEquals(1L, pickFromIndex(atLimit, caps).getOrThrow().sequence)
    val failure = pickFromIndex("$atLimit ", caps).exceptionOrNull()
    assertTrue(failure is IOException && "larger than $MAX_INDEX_BYTES" in failure.message!!, "$failure")
  }

  @Test
  fun manifestPaths() {
    assertTrue(manifestPathOk("v1/manifest.zipline.json"))
    for (bad in listOf("", "/v1/m.json", "v1//m.json", "./m.json", "v1/../m.json", "http://x/m.json", "v1/m.json?x", "v1\\m.json", "v 1/m.json")) {
      assertFalse(manifestPathOk(bad), bad)
    }
  }

  private class Fake(val bodies: Map<String, ByteString>) : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>) = bodies.getValue(url)
  }

  @Test
  fun theManifestIsHeldToTheIndexHashAndNothingElseIs() = runBlocking {
    val manifest = "{\"modules\":{}}".encodeUtf8()
    val url = "https://cdn.example/bundles/v1/manifest.zipline.json"
    val module = "https://cdn.example/bundles/v1/main.zipline"
    val fake = Fake(mapOf(url to manifest, module to "code".encodeUtf8()))
    assertEquals(manifest, ManifestPinningHttpClient(fake, url, manifest.sha256().hex()).download(url, emptyList()))
    assertEquals("code".encodeUtf8(), ManifestPinningHttpClient(fake, url, sha).download(module, emptyList()))
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(fake, url, sha).download(url, emptyList()) }
    assertTrue("manifest sha256 mismatch" in e.message!!, e.message)
  }

  @Test
  fun theIndexSequenceIsPinnedWithItsHashAndComparedWithTheSignedOne() = runBlocking {
    // A bundle server names the running release (signed 6) at a new path with sequence 99: the host
    // would take it for newer at every check. The sequence is pinned with the sha256 and refused.
    val url = "https://cdn.example/bundles/v99/manifest.zipline.json"
    val m6 = """{"modules":{},"metadata":{"keliver.sequence":"6"}}""".encodeUtf8()
    val e = assertFailsWith<IOException> {
      ManifestPinningHttpClient(Fake(mapOf(url to m6)), url, m6.sha256().hex(), floor = { 6 }, indexSequence = 99).download(url, emptyList())
    }
    assertTrue("signed sequence 6, and the index names 99" in e.message!!, e.message)
    assertEquals("sha256-mismatch", reportReason("update-failed", e.message!!))
    // Below the floor the same trick is a rollback, and is refused and reported as one.
    val below = assertFailsWith<IOException> {
      ManifestPinningHttpClient(Fake(mapOf(url to m6)), url, m6.sha256().hex(), floor = { 7 }, indexSequence = 99).download(url, emptyList())
    }
    assertTrue("rollback refused: sequence 6 is below 7" in below.message!!, below.message)
    assertEquals("below-floor", reportReason("update-failed", below.message!!))
    // The same through pin(), and a later pin without a hash keeps the sequence with the hash.
    val client = ManifestPinningHttpClient(Fake(mapOf(url to m6)), "https://cdn.example/bundles/v6/manifest.zipline.json", null, floor = { 6 })
    client.pin(url, m6.sha256().hex(), 99)
    assertFailsWith<IOException> { client.download(url, emptyList()) }
    client.pin(url, null)
    assertFailsWith<IOException> { client.download(url, emptyList()) }
    // What an update check's lookup named holds a later pin of that URL and hash (the hosts' reload and new-app paths).
    val other = ManifestPinningHttpClient(Fake(mapOf(url to m6)), "https://cdn.example/bundles/v6/manifest.zipline.json", null, floor = { 6 })
    other.indexNamed(url, m6.sha256().hex(), 99)
    other.pin(url, m6.sha256().hex())
    assertFailsWith<IOException> { other.download(url, emptyList()) }
    // The index's own sequence: loads.
    client.pin(url, m6.sha256().hex(), 6)
    assertEquals(m6, client.download(url, emptyList()))
    assertEquals(m6, ManifestPinningHttpClient(Fake(mapOf(url to m6)), url, m6.sha256().hex(), indexSequence = 6).download(url, emptyList()))
    // A manifest with no signed sequence (before W4) is left to the floor, as before.
    val unnumbered = "{\"modules\":{}}".encodeUtf8()
    assertEquals(unnumbered, ManifestPinningHttpClient(Fake(mapOf(url to unnumbered)), url, unnumbered.sha256().hex(), indexSequence = 3).download(url, emptyList()))
  }

  @Test
  fun aStartFromTheCacheShowsOnlyTheRecordedManifestWhenZiplineRefetchesIt() = runBlocking {
    // A PARALLEL (or cache-first) start pins the cached release's URL to the sha256 recorded when it
    // last loaded. Zipline's cache is gone (cleared app data), so Zipline fetches that URL from the
    // network, where the server now serves other bytes, validly signed and above the floor.
    val url = "https://cdn.example/bundles/v5/manifest.zipline.json"
    val recorded = """{"modules":{},"metadata":{"keliver.sequence":"5"}}""".encodeUtf8()
    val swapped = """{"modules":{},"metadata":{"keliver.sequence":"5","beta":"1"}}""".encodeUtf8()
    val recordedSha = recorded.sha256().hex()
    val cached = ManifestPinningHttpClient(Fake(mapOf(url to swapped)), url, recordedSha, floor = { 5 })
    val e = assertFailsWith<IOException> { cached.download(url, emptyList()) }
    assertTrue("manifest sha256 mismatch" in e.message!!, e.message)
    // Nothing served, so nothing is recorded for it (onLoaded records servedSha256).
    assertEquals(null, cached.servedSha256(url))
    // The W5 fall-back and a retry pin that URL again without a hash: the recorded one stays.
    cached.pin(url, null)
    assertEquals(recordedSha, cached.pinnedSha256(url))
    assertFailsWith<IOException> { cached.download(url, emptyList()) }
    // The same bytes as recorded load, and are what is recorded again.
    val same = ManifestPinningHttpClient(Fake(mapOf(url to recorded)), url, recordedSha, floor = { 5 })
    assertEquals(recorded, same.download(url, emptyList()))
    assertEquals(recordedSha, same.servedSha256(url))
    // No sha256 recorded (an install from before it was): the floor only, as before.
    assertEquals(swapped, ManifestPinningHttpClient(Fake(mapOf(url to swapped)), url, null, floor = { 5 }).download(url, emptyList()))
  }

  @Test
  fun theRollbackFloorRefusesOlderOrUnsequencedManifests() {
    assertEquals(null, rollbackProblem(null, 0)) // a host that has never run a sequenced bundle
    assertEquals(null, rollbackProblem(3, 0))
    assertEquals(null, rollbackProblem(5, 5)) // the same bundle again (a restart, the cache)
    assertEquals(null, rollbackProblem(6, 5))
    assertTrue("below 5" in rollbackProblem(4, 5)!!)
    assertTrue("no signed sequence" in rollbackProblem(null, 5)!!)
  }

  @Test
  fun theSequenceIsReadOnlyFromWellFormedMetadata() {
    assertEquals(7L, manifestSequence(mapOf("keliver.sequence" to "7")))
    for (bad in listOf("", "0", "07", "-1", "7x", " 7", "99999999999999999999")) {
      assertEquals(null, manifestSequence(mapOf("keliver.sequence" to bad)), bad)
    }
    assertEquals(null, manifestSequence(emptyMap()))
    assertEquals(12L, manifestSequence("""{"modules":{},"metadata":{"keliver.sequence":"12"}}"""))
    assertEquals(null, manifestSequence("""{"modules":{},"metadata":{"keliver.sequence":12}}""")) // a number, not the signed string
    assertEquals(null, manifestSequence("""{"modules":{}}"""))
    assertEquals(null, manifestSequence("not json"))
  }

  @Test
  fun theManifestDownloadIsHeldToTheRollbackFloor() = runBlocking {
    val url = "https://cdn.example/bundles/v4/manifest.zipline.json"
    val module = "https://cdn.example/bundles/v4/main.zipline"
    val v4 = """{"modules":{},"metadata":{"keliver.sequence":"4"}}""".encodeUtf8()
    val fake = Fake(mapOf(url to v4, module to "code".encodeUtf8()))
    // At or above the floor: passes, with or without an index hash (the relay's legacy lookup has none).
    assertEquals(v4, ManifestPinningHttpClient(fake, url, null, floor = { 4 }).download(url, emptyList()))
    assertEquals(v4, ManifestPinningHttpClient(fake, url, v4.sha256().hex(), floor = { 3 }).download(url, emptyList()))
    // Below it: refused, even when the index hash matches.
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(fake, url, v4.sha256().hex(), floor = { 5 }).download(url, emptyList()) }
    assertTrue("rollback refused: sequence 4 is below 5" in e.message!!, e.message)
    // Modules are never checked against the floor.
    assertEquals("code".encodeUtf8(), ManifestPinningHttpClient(fake, url, null, floor = { 99 }).download(module, emptyList()))
  }

  @Test
  fun aPinnedManifestStaysCheckedAfterAnotherIsPinned() = runBlocking {
    // W5: the host pins an update's (or the last good bundle's) manifest on the
    // same client. The new one is checked from then on, and the earlier one still
    // is: a download of it still in flight must not escape its hash or the floor.
    val v4 = "https://cdn.example/bundles/v4/manifest.zipline.json"
    val v5 = "https://cdn.example/bundles/v5/manifest.zipline.json"
    val m4 = """{"modules":{},"metadata":{"keliver.sequence":"4"}}""".encodeUtf8()
    val m5 = """{"modules":{},"metadata":{"keliver.sequence":"5"}}""".encodeUtf8()
    val fake = Fake(mapOf(v4 to m4, v5 to m5))
    var floor = 4L
    val client = ManifestPinningHttpClient(fake, v4, m4.sha256().hex(), floor = { floor })
    // Not pinned yet: v5 passes unchecked, as any other download does.
    assertEquals(m5, client.download(v5, emptyList()))
    client.pin(v5, "0".repeat(64))
    assertTrue("sha256 mismatch" in assertFailsWith<IOException> { client.download(v5, emptyList()) }.message!!)
    client.pin(v5, m5.sha256().hex())
    assertEquals(m5, client.download(v5, emptyList()))
    // v4 is still held to its hash and to the floor.
    assertEquals(m4, client.download(v4, emptyList()))
    floor = 5
    assertTrue("below 5" in assertFailsWith<IOException> { client.download(v4, emptyList()) }.message!!)
    // A pin without a hash (the last good bundle's URL) keeps the hash v4 has, and the floor.
    client.pin(v4, null)
    assertTrue("below 5" in assertFailsWith<IOException> { client.download(v4, emptyList()) }.message!!)
    floor = 4
    assertEquals(m4, client.download(v4, emptyList()))
    val other = Fake(mapOf(v4 to """{"modules":{"x":{}},"metadata":{"keliver.sequence":"4"}}""".encodeUtf8()))
    val c2 = ManifestPinningHttpClient(other, v4, m4.sha256().hex(), floor = { 4 })
    c2.pin(v4, null)
    assertTrue("sha256 mismatch" in assertFailsWith<IOException> { c2.download(v4, emptyList()) }.message!!)
    // A URL pinned first without a hash is held to the floor only.
    val c3 = ManifestPinningHttpClient(fake, v5, null, floor = { 4 })
    assertEquals(m5, c3.download(v5, emptyList()))
  }

  @Test
  fun aReportSendsACategoryNeverTheMessage() {
    // W6: what leaves the device is one of a fixed set, whatever the message holds.
    assertEquals("sha256-mismatch", reportReason("fell-back", "manifest sha256 mismatch: https://cdn/x is ab, the index says cd"))
    assertEquals("below-floor", reportReason("not-loaded", "rollback refused: sequence 5 is below 9, the highest this host has run"))
    assertEquals("signature", reportReason("update-failed", "manifest signature did not verify"))
    assertEquals("network", reportReason("fell-back", "failed to connect to /10.0.2.2 (port 8443) from /10.0.2.16 (port 41234)"))
    assertEquals("lookup-failed", reportReason("no-bundle", "the lookup failed and nothing is cached"))
    assertEquals("config", reportReason("refused", "No valid portal public key"))
    assertEquals("other", reportReason("not-loaded", "TypeError at /data/user/0/com.example/files/x.js"))
    assertEquals("", reportReason("loaded", ""))
    assertEquals("exception", reportReason("screen-failed", "TypeError: x is undefined"))
    val categories = setOf("", "sha256-mismatch", "below-floor", "signature", "lookup-failed", "network", "config", "exception", "other")
    for (m in listOf("/data/user/0/p", "https://u:p@h/q?k=1", "10.1.2.3")) assertTrue(reportReason("not-loaded", m) in categories)
  }

  /** The words are keliver-treehouse-host's (GuestLimits.kt); its GuestGuardTest holds them to what is looked for here. */
  @Test
  fun aGuestOverALimitIsReportedAsThat() {
    for (outcome in listOf("screen-failed", "not-loaded", "update-failed")) {
      assertEquals("no-answer", reportReason(outcome, "the screen's code did not answer for 10 s, and was ended"))
      assertEquals("memory-limit", reportReason(outcome, "the screen's code needed more memory than its limit of 256 MiB"))
    }
    // An error without a message says nothing about the memory, and an app's own words are not a limit's.
    assertEquals("exception", reportReason("screen-failed", "the screen's code failed, and the engine gave no message for it"))
    assertEquals("exception", reportReason("screen-failed", "the printer needs more memory than its limit"))
  }

  @Test
  fun crashRollbackReportsAFixedReason() {
    // WS6: what runs in place of a set-aside bundle, and a manifest refused for being set aside.
    val step = CrashStep.SetAside(5, 2, CrashKind.EXCEPTION)
    assertEquals("previous-good", reportReason(CRASH_ROLLBACK_OUTCOME, crashRollbackDetail(step, 2, crashGoingBackTo(4))))
    assertEquals("previous-good", reportReason(CRASH_ROLLBACK_OUTCOME, crashRollbackDetail(step, 2, crashGoingBackTo(null))))
    assertEquals("newer-bundle", reportReason(CRASH_ROLLBACK_OUTCOME, crashRollbackDetail(step, 2, CRASH_TO_NEWER)))
    assertEquals("app-view", reportReason(CRASH_ROLLBACK_OUTCOME, crashRollbackDetail(step, 2, CRASH_TO_APP_VIEW)))
    val guard = setAsideGuard()
    assertEquals("set-aside", reportReason("not-loaded", guard.setAsideProblem(5)!!))
  }

  /** A crash guard whose bundle 4 proved healthy (kept from the network) and whose 5 was set aside. */
  private fun setAsideGuard(): CrashGuard =
    CrashGuard(MapStore(mutableMapOf()), "c").also { g ->
      g.loadStarting(4)
      g.loaded(4, V4, M4)
      assertTrue(g.healthy(4))
      g.loadStarting(5)
      g.failed(5, CrashKind.LOAD)
      g.failed(5, CrashKind.LOAD)
    }

  private class MapStore(private val values: MutableMap<String, String>) : CrashStore {
    override fun read(key: String) = values[key]
    override fun write(values: Map<String, String?>): Boolean {
      values.forEach { (k, v) -> if (v == null) this.values.remove(k) else this.values[k] = v }
      return true
    }
    override fun <T> locked(block: () -> T): T = block()
  }

  private val V4 = "https://cdn.example/bundles/v4/manifest.zipline.json"
  private val V5 = "https://cdn.example/bundles/v5/manifest.zipline.json"
  private val M4 = """{"modules":{},"metadata":{"keliver.sequence":"4"}}"""
  private val M5 = """{"modules":{},"metadata":{"keliver.sequence":"5"}}"""

  @Test
  fun setAsideEntriesAndEverythingBelowThemAreSkipped() {
    // WS6: until a newer one arrives, nothing at or below the set-aside sequence is picked:
    // going back is to this install's own healthy bundle, never to an older index entry.
    val index = index(entry(4), entry(5), entry(6))
    assertEquals(6, pickFromIndex(index, caps, facts = HostFacts("i", 1, 5, setAside = 5)).getOrThrow().sequence)
    assertTrue(pickFromIndex(index(entry(4), entry(5)), caps, facts = HostFacts("i", 1, 5, setAside = 5)).isFailure)
    assertEquals(5, pickFromIndex(index(entry(4), entry(5)), caps, facts = HostFacts("i", 1, 5)).getOrThrow().sequence)
  }

  @Test
  fun aSetAsideManifestIsRefusedOnTheNetworkAndOnACacheStart() = runBlocking {
    val guard = setAsideGuard()
    val fake = Fake(mapOf(V4 to M4.encodeUtf8(), V5 to M5.encodeUtf8()))
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(fake, V5, null, floor = { 5 }, crash = guard).download(V5, emptyList()) }
    assertTrue(e.message!!.startsWith("set aside: sequence 5"), e.message)
    // The cache: 5 refused; 4, the bundle crash rollback goes back to, allowed below the floor; 3 still below it.
    assertTrue(cachedBundleProblem(5, 5, guard)!!.startsWith("set aside:"))
    assertEquals(null, cachedBundleProblem(4, 5, guard))
    assertTrue("below 5" in cachedBundleProblem(3, 5, guard)!!)
    assertTrue("no signed sequence" in cachedBundleProblem(null, 5, guard)!!)
    // A newer bundle raised the floor: no going back below it.
    assertTrue("below 6" in cachedBundleProblem(4, 6, guard)!!)
    assertEquals(null, cachedBundleProblem(6, 6, guard))
    // Without crash rollback, the floor alone.
    assertTrue("below 5" in cachedBundleProblem(4, 5, null)!!)
  }

  @Test
  fun goingBackTakesOnlyTheKeptReleaseFromTheCache() {
    // 5 (the floor) is set aside, and 6, which never ran here, is what Zipline's cache holds.
    val guard = setAsideGuard()
    assertTrue("this start is for sequence 4" in cachedBundleProblem(6, 5, guard, expected = 4)!!)
    assertTrue(cachedBundleProblem(5, 5, guard, expected = 4)!!.startsWith("set aside:"))
    assertTrue("no signed sequence" in cachedBundleProblem(null, 5, guard, expected = 4)!!)
    assertEquals(null, cachedBundleProblem(4, 5, guard, expected = 4))
    // Refused there, Zipline asks for the manifest: the kept one, also offline.
    val client = ManifestPinningHttpClient(Fake(emptyMap()), V5, null, floor = { 5 }, crash = guard)
    client.pinLocal(guard.rollbackTo(5)!!)
    assertEquals(M4.encodeUtf8(), runBlocking { client.download(V4, emptyList()) })
    // An update ran in the same app since: the exception is over, and the app may start again from the cache.
    assertEquals(null, cachedBundleProblem(6, 6, guard, expected = 4))
    assertTrue("below 6" in cachedBundleProblem(4, 6, guard, expected = 4)!!)
    // Both hosts' checker asks through this one.
    val metadata = mapOf("keliver.sequence" to "6")
    assertTrue("this start is for sequence 4" in cachedManifestProblem(metadata, 5, guard, emptyMap(), DEFAULT_ENGINE, expected = 4)!!)
  }

  @Test
  fun fromTheCacheRunsOnlyAReleaseThatHasRunHereOrTheRecordedOne() {
    // 4 has run here (the floor); the cache holds 5, downloaded later, which never ran.
    for (guard in listOf(null, CrashGuard(MapStore(mutableMapOf()), "c"))) {
      val problem = cachedBundleProblem(5, 4, guard, expected = 4)!!
      assertTrue("sequence 5" in problem && "this start is for sequence 4" in problem, problem)
      assertEquals("other", reportReason("fell-back", problem), "none of the reasons that blame a bundle")
      assertNull(cachedBundleProblem(5, 4, guard, expected = 5), "recorded: it waited for this start")
      assertNull(cachedBundleProblem(4, 4, guard, expected = 5), "it has run here")
      assertNull(cachedBundleProblem(5, 4, guard, expected = null), "an older host's install recorded none")
      assertTrue("below 4" in cachedBundleProblem(3, 4, guard, expected = 3)!!, "the record never lowers the floor")
      assertTrue(cachedBundleProblem(null, 0, guard, expected = 4) != null, "a bundle with no sequence is not the recorded one")
    }
    val metadata = mapOf("keliver.sequence" to "5")
    assertTrue("sequence 5" in cachedManifestProblem(metadata, 4, null, emptyMap(), DEFAULT_ENGINE, expected = 4)!!)
  }

  /**
   * What the hosts do at a cached start, in their order, over a cache that answers as Zipline's does: the manifest it
   * stored last, whatever URL is asked for; one it has already keeps its place.
   */
  private inner class Phone(val server: MutableMap<String, ByteString>) {
    private val cache = mutableListOf<String>()
    private val store = MapStore(mutableMapOf())
    val crash = CrashGuard(store, "c")
    var floor = 0L
    var recorded: Triple<String, Long, String>? = null
    var asked = 0

    private val network = object : ZiplineHttpClient() {
      override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
        asked++
        return server[url] ?: throw IOException("offline")
      }
    }

    fun client(url: String, sha256: String? = null) = ManifestPinningHttpClient(network, url, sha256, floor = { floor }, crash = crash)

    private fun ran(text: String) {
      val sequence = manifestSequence(text)!!
      crash.loadStarting(sequence)
      floor = maxOf(floor, sequence)
    }

    fun fromNetwork(client: ManifestPinningHttpClient, url: String, runs: Boolean = true): Long {
      val text = runBlocking { client.download(url, emptyList()) }.utf8()
      if (text !in cache) cache += text
      if (runs) ran(text)
      val sequence = manifestSequence(text)!!
      recorded = Triple(url, sequence, client.servedSha256(url)!!)
      crash.loaded(sequence, url, client.servedManifest(url))
      return sequence
    }

    /** A start of the recorded release: from the cache if that may run, else by its URL. */
    fun fromCache(client: ManifestPinningHttpClient = client(recorded!!.first)): Long {
      val (url, sequence) = recorded!!
      client.serveStored(url) { keptAsStored(crash.kept(), recorded?.second, recorded?.third) }
      val held = cache.lastOrNull()
      if (held != null && cachedBundleProblem(manifestSequence(held), floor, crash, expected = sequence) == null) {
        ran(held)
        crash.loaded(manifestSequence(held), null, null)
        return manifestSequence(held)!!
      }
      return fromNetwork(client, url)
    }
  }

  private val V6 = "https://cdn.example/bundles/v6/manifest.zipline.json"
  private val M6 = """{"modules":{},"metadata":{"keliver.sequence":"6"}}"""

  /** 4 ran here; 5 loaded late and waits for the next start; then 5 is withdrawn, and a start loads what the server names: 4. */
  private fun phoneWithAWithdrawnRelease(healthy: Boolean = true): Phone {
    val phone = Phone(mutableMapOf(V4 to M4.encodeUtf8(), V5 to M5.encodeUtf8()))
    phone.fromNetwork(phone.client(V4), V4)
    if (healthy) assertTrue(phone.crash.healthy(4))
    phone.fromNetwork(phone.client(V5), V5, runs = false)
    assertEquals(4L, phone.fromNetwork(phone.client(V4), V4))
    assertEquals(4L, phone.floor)
    return phone
  }

  @Test
  fun aWithdrawnReleaseThatNeverRanDoesNotShowAtAnyLaterStart() {
    val phone = phoneWithAWithdrawnRelease()
    val before = phone.asked
    repeat(3) {
      assertEquals(4L, phone.fromCache(), "start ${it + 2} after the withdrawal")
      assertEquals(4L, phone.floor)
    }
    assertEquals(before, phone.asked, "4 starts from its kept manifest: no server is asked")
    // Also when there is no network at all.
    phone.server.clear()
    assertEquals(4L, phone.fromCache())
    // 4 stays what crash rollback can go back to.
    assertEquals(KeptBundle(4, V4, M4), phone.crash.kept())
  }

  @Test
  fun whatIsPublishedAfterAWithdrawalGoesOnAsUsual() {
    // 5 again, with other bytes: the one the index names now is what loads, and what later starts show.
    val again = """{"modules":{},"metadata":{"keliver.sequence":"5","b":"1"}}""".encodeUtf8()
    val phone = phoneWithAWithdrawnRelease()
    assertEquals(4L, phone.fromCache())
    phone.server[V5] = again
    assertEquals(5L, phone.fromNetwork(phone.client(V5, again.sha256().hex()), V5))
    assertEquals(5L, phone.fromCache())
    // And a newer one.
    phone.server[V6] = M6.encodeUtf8()
    assertEquals(6L, phone.fromNetwork(phone.client(V6), V6))
    assertEquals(6L, phone.fromCache())
  }

  @Test
  fun withoutAKeptManifestTheRecordedReleaseComesFromTheServerOrDoesNotLoad() {
    val phone = phoneWithAWithdrawnRelease(healthy = false)
    assertNull(phone.crash.kept())
    val before = phone.asked
    assertEquals(4L, phone.fromCache())
    assertEquals(before + 1, phone.asked)
    phone.server.clear()
    assertFailsWith<IOException> { phone.fromCache() }
    assertEquals(4L, phone.floor, "and the withdrawn one did not run instead")
  }

  @Test
  fun theStoredCopyServesItsReleaseUntilItsUrlIsPinnedAgain() = runBlocking {
    val guard = CrashGuard(MapStore(mutableMapOf()), "c").also { g ->
      g.loadStarting(4)
      g.loaded(4, V4, M4)
      assertTrue(g.healthy(4))
    }
    val other = """{"modules":{},"metadata":{"keliver.sequence":"4","b":"1"}}""".encodeUtf8()
    val client = ManifestPinningHttpClient(Fake(mapOf(V4 to other, V5 to M5.encodeUtf8())), V4, null, floor = { 4 }, crash = guard)
    client.serveStored(V4) { keptAsStored(guard.kept(), 4, M4.encodeUtf8().sha256().hex()) }
    // The lookup's answer is pinned while the stored one loads beside it: the copy stays, for a restart after a crash too.
    client.pin(V5, null)
    client.loadDone()
    assertEquals(M4.encodeUtf8(), client.download(V4, emptyList()))
    assertEquals(M4, client.servedManifest(V4))
    assertEquals(M5.encodeUtf8(), client.download(V5, emptyList()))
    // The index names that URL with other bytes: they come from the network.
    client.pin(V4, other.sha256().hex())
    assertEquals(other, client.download(V4, emptyList()))
    // Every check a downloaded manifest passes holds for the copy.
    val above = ManifestPinningHttpClient(Fake(emptyMap()), V4, null, floor = { 5 }, crash = guard)
    above.serveStored(V4) { guard.kept() }
    assertTrue("below 5" in assertFailsWith<IOException> { above.download(V4, emptyList()) }.message!!)
  }

  @Test
  fun onlyTheRecordedReleasesOwnManifestIsItsStoredCopy() {
    val kept = KeptBundle(4, V4, M4)
    val sha256 = M4.encodeUtf8().sha256().hex()
    assertEquals(kept, keptAsStored(kept, 4, sha256))
    assertEquals(kept, keptAsStored(kept, 4, null)) // no sha256 recorded: its sequence
    assertNull(keptAsStored(kept, 5, sha256))
    assertNull(keptAsStored(kept, 4, sha)) // published again with other bytes since
    assertNull(keptAsStored(kept, null, null))
    assertNull(keptAsStored(null, 4, sha256))
  }

  @Test
  fun theKeptManifestIsServedWithoutTheNetworkAndHeldToItsSequence() = runBlocking {
    val guard = setAsideGuard()
    val kept = guard.rollbackTo(5)!!
    assertEquals(KeptBundle(4, V4, M4), kept)
    // The network has nothing (offline, or the bundle was removed from the server).
    val offline = Fake(emptyMap())
    val client = ManifestPinningHttpClient(offline, V5, null, floor = { 5 }, crash = guard)
    client.pinLocal(kept)
    assertEquals(M4.encodeUtf8(), client.download(V4, emptyList()))
    assertEquals(M4, client.servedManifest(V4))
    // A kept copy that is not its sequence (tampered) is refused.
    val c2 = ManifestPinningHttpClient(offline, V5, null, floor = { 5 }, crash = guard)
    c2.pinLocal(KeptBundle(4, V4, M5))
    assertTrue("not sequence 4" in assertFailsWith<IOException> { c2.download(V4, emptyList()) }.message!!)
  }

  @Test
  fun theKeptManifestServesOnlyUntilAnotherUrlIsPinned() = runBlocking {
    // WS6 (L4): an update pinned later must not be answered with the kept manifest, even at its URL.
    val guard = setAsideGuard()
    val kept = guard.rollbackTo(5)!!
    val client = ManifestPinningHttpClient(Fake(mapOf(V4 to M5.encodeUtf8())), V5, null, floor = { 5 }, crash = guard)
    client.pinLocal(kept)
    assertEquals(M4.encodeUtf8(), client.download(V4, emptyList()))
    client.pin(V5, null)
    // Now V4 goes to the network (here it answers sequence 5's manifest at that URL), not the kept copy.
    assertEquals(M5.encodeUtf8(), client.download(V4, emptyList()))
  }

  @Test
  fun theManifestAPinnedUrlServedIsRemembered() = runBlocking {
    // WS6 keeps what loaded from the network, once it proves healthy.
    val fake = Fake(mapOf(V4 to M4.encodeUtf8(), V5 to M5.encodeUtf8()))
    val client = ManifestPinningHttpClient(fake, V4, null, floor = { 0 })
    assertEquals(null, client.servedManifest(V4))
    client.download(V4, emptyList())
    assertEquals(M4, client.servedManifest(V4))
    client.download(V5, emptyList()) // not pinned: not remembered
    assertEquals(null, client.servedManifest(V5))
  }

  @Test
  fun theAndroidAndIosHostsShipTheSameFile() {
    val android = File("../scripts/templates/production-host/src/main/kotlin/BundleIndex.kt").readText()
    val ios = File("../scripts/templates/ios-host/src/iosMain/kotlin/BundleIndex.kt").readText()
    assertEquals(android, ios)
    // B5: the app's bridges, the same way on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/Bridges.kt").readText(),
      File("../scripts/templates/ios-host/src/iosMain/kotlin/Bridges.kt").readText(),
    )
    // WS6: crash rollback, and its tests, the same on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/CrashRollback.kt").readText(),
      File("../scripts/templates/ios-host/src/commonMain/kotlin/CrashRollback.kt").readText(),
    )
    assertEquals(
      File("../scripts/templates/production-host/src/test/kotlin/CrashRollbackTest.kt").readText(),
      File("../scripts/templates/ios-host/src/jvmTest/kotlin/CrashRollbackTest.kt").readText(),
    )
    // The start policy, and its tests, the same on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/StartPolicy.kt").readText(),
      File("../scripts/templates/ios-host/src/commonMain/kotlin/StartPolicy.kt").readText(),
    )
    assertEquals(
      File("../scripts/templates/production-host/src/test/kotlin/StartPolicyTest.kt").readText(),
      File("../scripts/templates/ios-host/src/jvmTest/kotlin/StartPolicyTest.kt").readText(),
    )
    // A guest's close of its screen, and its tests, the same on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/ScreenClose.kt").readText(),
      File("../scripts/templates/ios-host/src/commonMain/kotlin/ScreenClose.kt").readText(),
    )
    assertEquals(
      File("../scripts/templates/production-host/src/test/kotlin/ScreenCloseTest.kt").readText(),
      File("../scripts/templates/ios-host/src/jvmTest/kotlin/ScreenCloseTest.kt").readText(),
    )
    // What the guest's SQL may not do, and its tests, the same on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/GuestSql.kt").readText(),
      File("../scripts/templates/ios-host/src/commonMain/kotlin/GuestSql.kt").readText(),
    )
    assertEquals(
      File("../scripts/templates/production-host/src/test/kotlin/GuestSqlTest.kt").readText(),
      File("../scripts/templates/ios-host/src/jvmTest/kotlin/GuestSqlTest.kt").readText(),
    )
    // The path of an allow-list rule, and its tests, the same on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/PathPattern.kt").readText(),
      File("../scripts/templates/ios-host/src/commonMain/kotlin/PathPattern.kt").readText(),
    )
    assertEquals(
      File("../scripts/templates/production-host/src/test/kotlin/PathPatternTest.kt").readText(),
      File("../scripts/templates/ios-host/src/jvmTest/kotlin/PathPatternTest.kt").readText(),
    )
    // A held app's calls out (HostHttp, the bridges' context), the same on both.
    assertEquals(
      File("../scripts/templates/production-host/src/main/kotlin/CallGates.kt").readText(),
      File("../scripts/templates/ios-host/src/iosMain/kotlin/CallGates.kt").readText(),
    )
  }

  @Test
  fun startPolicyOverrideIsReadPerChannelAndNeverChangesThePick() {
    fun index(extra: String) = """{"format":1,$extra"entries":[{"sequence":3,"version":3,"widgetVersion":1,"capabilities":[],"manifest":"v3/manifest.zipline.json","manifestSha256":"$sha"}]}"""
    // Absent: the app's own setting.
    assertEquals(null, indexStartPolicy(index(""), "stable"))
    assertEquals(null, indexStartPolicy(index(""), "beta"))
    // Its own channel's value, else stable's.
    val both = index(""""startPolicy":{"stable":"parallel","beta":"cache-first"},""")
    assertEquals("parallel", indexStartPolicy(both, "stable"))
    assertEquals("cache-first", indexStartPolicy(both, "beta"))
    assertEquals("parallel", indexStartPolicy(both, "qa"))
    assertEquals("parallel", indexStartPolicy(index(""""startPolicy":{"stable":"parallel"},"""), "beta"))
    // Unknown values are handed back as written; the host keeps only one it knows.
    assertEquals("warp-speed", indexStartPolicy(index(""""startPolicy":{"stable":"warp-speed"},"""), "stable"))
    assertEquals(null, hosttemplate.KeliverStartPolicy.parse("warp-speed"))
    // Malformed: none.
    assertEquals(null, indexStartPolicy(index(""""startPolicy":"parallel","""), "stable"))
    assertEquals(null, indexStartPolicy(index(""""startPolicy":{"stable":1},"""), "stable"))
    assertEquals(null, indexStartPolicy(index(""""startPolicy":{"stable":null},"""), "stable"))
    assertEquals(null, indexStartPolicy("not json", "stable"))
    assertEquals(null, indexStartPolicy("[]", "stable"))
    // The pick is the same with and without it (and hosts from before it read only format and entries).
    val picked = pickFromIndex(index(""), caps).getOrThrow()
    assertEquals(picked, pickFromIndex(both, caps).getOrThrow())
    assertEquals(picked, pickFromIndex(index(""""startPolicy":"garbage","""), caps).getOrThrow())
  }
}
