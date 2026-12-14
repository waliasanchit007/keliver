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
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import hosttemplate.COMPOSE_METADATA_KEY
import hosttemplate.ENGINE_METADATA_KEY
import hosttemplate.HostFacts
import hosttemplate.KeptBundle
import hosttemplate.ManifestPinningHttpClient
import hosttemplate.cachedManifestProblem
import hosttemplate.composeLevelsOf
import hosttemplate.composeProblem
import hosttemplate.manifestCompose
import hosttemplate.manifestComposeProblem
import hosttemplate.parseCompose
import hosttemplate.pickFromIndex
import hosttemplate.reportReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.IOException

/**
 * MS4-23 (docs/COMPOSE_GENERATOR_DESIGN.md §33): the hosts' gate for the generated API, in the
 * template's BundleIndex.kt: an index entry's `compose` constraint at lookup, and the manifest's
 * signed `keliver.compose` at load, against the levels the host's one declaration gives
 * (HostFeatures.kt, through KeliverHostFeatures.compose). Also holds the publisher's reading of the
 * value (StaticIndex.kt) to the hosts'.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
class ComposeGateTest {
  private val sha = "ab".repeat(32)

  private fun entry(sequence: Long, compose: String?) =
    """{"sequence":$sequence,"version":$sequence,"widgetVersion":1,"capabilities":[],
      |"manifest":"v$sequence/manifest.zipline.json","manifestSha256":"$sha"
      |${if (compose != null) ",\"constraints\":{\"compose\":$compose}" else ""}}
    """.trimMargin()

  private fun index(vararg entries: String) = """{"format":1,"entries":[${entries.joinToString(",")}]}"""

  private fun facts(levels: Map<String, Int>) = HostFacts(installId = "", hostVersion = null, floor = 0, compose = levels)

  private fun pick(levels: Map<String, Int>, vararg entries: String) =
    pickFromIndex(index(*entries), emptyList(), facts = facts(levels)).getOrNull()?.sequence

  /** A host built with core at 19, material3-pickers at 2, the app's components at 3 and the values at 1; no coil, no overlays. */
  private val host = composeLevelsOf(
    KeliverHostFeatures.compose("10", 19) + KeliverHostFeatures.compose("18", 2) +
      KeliverHostFeatures.compose("100", 3) + KeliverHostFeatures.compose("values", 1) + setOf("keliver.focus@1", "app.own@1"),
  )

  @Test
  fun theHostsDeclarationGivesItsLevels() {
    assertEquals(mapOf("10" to 19, "18" to 2, "100" to 3, "values" to 1), host)
    // H0: a level counts only with every level below it; a stray or malformed name gives nothing.
    assertEquals(mapOf("10" to 2), composeLevelsOf(setOf("keliver.compose.10@1", "keliver.compose.10@2", "keliver.compose.10@4")))
    assertEquals(emptyMap(), composeLevelsOf(setOf("keliver.compose.17@2", "keliver.compose.core@1", "keliver.compose.010@1", "keliver.compose.2001@1", "keliver.compose.10@0")))
    assertEquals(emptyMap(), composeLevelsOf(emptySet()))
  }

  @Test
  fun anEntryIsTakenOnlyByAHostRenderingEveryLevelItNeeds() {
    val base = entry(1, null)
    assertEquals(2L, pick(host, base, entry(2, """{"10":19}""")), "equal")
    assertEquals(2L, pick(host, base, entry(2, """{"10":12,"values":1}""")), "lower")
    assertEquals(1L, pick(host, base, entry(2, """{"10":20}""")), "higher: the whole group's level (Q5)")
    assertEquals(1L, pick(host, base, entry(2, """{"10":19,"19":1}""")), "an optional group the host was built without is level 0")
    assertEquals(1L, pick(host, base, entry(2, """{"17":1}""")), "coil, absent")
    assertEquals(2L, pick(host, base, entry(2, """{"10":19,"100":3}""")), "the app components' level")
    assertEquals(1L, pick(host, base, entry(2, """{"10":19,"100":4}""")), "a newer app components level")
    assertEquals(1L, pick(host, base, entry(2, """{"10":19,"values":2}""")), "a newer values lock")
    assertEquals(2L, pick(host, base, entry(2, "{}")), "an empty compose constraint needs nothing")
    assertEquals(1L, pick(emptyMap(), base, entry(2, """{"10":1}""")), "a host declaring no generated group")
  }

  @Test
  fun aMalformedComposeConstraintAdmitsNobody() {
    for (bad in listOf("\"10@19\"", "[]", """{"10":"19"}""", """{"10":0}""", """{"core":1}""", """{"010":1}""", """{"2001":1}""", """{"10":1.5}""", """{"10":{"min":1}}""")) {
      assertEquals(1L, pick(host, entry(1, null), entry(2, bad)), bad)
    }
  }

  @Test
  fun theSignedValueIsParsedStrictly() {
    assertEquals(mapOf("10" to 19, "18" to 2, "100" to 3, "values" to 1), parseCompose("10@19,18@2,100@3,values@1"))
    assertEquals(emptyMap(), parseCompose(""))
    for (bad in listOf("10", "10@0", "core@1", "010@1", "2001@1", "10@1,10@2", "10@1,", " 10@1", "10@1;18@1", "values@x")) {
      assertNull(parseCompose(bad), bad)
    }
  }

  @Test
  fun aManifestIsRefusedWithAReasonForEachCase() {
    assertNull(manifestComposeProblem(null, emptyMap()), "a bundle that names no generated group")
    assertNull(manifestComposeProblem("10@19,100@3", host))
    assertEquals("compose refused: the bundle needs 10@20; this host has level 19", manifestComposeProblem("10@20", host))
    assertEquals("compose refused: the bundle needs 19@1; this host has level 0", manifestComposeProblem("10@1,19@1", host))
    assertEquals("compose refused: the bundle needs 100@4; this host has level 3", manifestComposeProblem("100@4", host))
    assertEquals("compose refused: malformed keliver.compose", manifestComposeProblem("10@19,10@19", host))
    assertNull(composeProblem(emptyMap(), emptyMap()))
  }

  @Test
  fun theValueIsReadFromTheManifestBeforeVerification() {
    assertEquals("10@1", manifestCompose("""{"modules":{},"metadata":{"keliver.compose":"10@1"}}"""))
    assertNull(manifestCompose("""{"modules":{},"metadata":{"keliver.sequence":"4"}}"""))
    assertNull(manifestCompose("""{"modules":{}}"""))
    // Present but not a string (a forged manifest): refused as malformed, never read as "needs none".
    val notString = manifestCompose("""{"modules":{},"metadata":{"keliver.compose":{"10":1}}}""")
    assertEquals("compose refused: malformed keliver.compose", manifestComposeProblem(notString, host))
  }

  private class Fake(private val bodies: Map<String, ByteString>) : app.cash.zipline.loader.ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>) = bodies.getValue(url)
    override suspend fun openDevelopmentServerWebSocket(url: String, requestHeaders: List<Pair<String, String>>): Flow<String> = error("unused")
  }

  @Test
  fun theManifestDownloadIsHeldToTheLevelsTheHostRenders() = runBlocking {
    val url = "https://cdn.example/bundles/v4/manifest.zipline.json"
    val m = """{"modules":{},"metadata":{"keliver.sequence":"4","keliver.compose":"10@19,18@2"}}""".encodeUtf8()
    val fake = Fake(mapOf(url to m))
    assertEquals(m, ManifestPinningHttpClient(fake, url, m.sha256().hex(), compose = host).download(url, emptyList()))
    // The index can lie (its hash matches, its constraint left out): the signed requirement still refuses.
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(fake, url, m.sha256().hex(), compose = mapOf("10" to 19)).download(url, emptyList()) }
    assertEquals("compose refused: the bundle needs 18@2; this host has level 0", e.message)
    // A forged manifest whose keliver.compose is not a string.
    val forged = """{"modules":{},"metadata":{"keliver.sequence":"4","keliver.compose":7}}""".encodeUtf8()
    val f = assertFailsWith<IOException> { ManifestPinningHttpClient(Fake(mapOf(url to forged)), url, forged.sha256().hex(), compose = host).download(url, emptyList()) }
    assertEquals("compose refused: malformed keliver.compose", f.message)
  }

  @Test
  fun crashRollbacksKeptCopyIsHeldToTheLevelsToo() = runBlocking {
    val url = "https://cdn.example/bundles/v3/manifest.zipline.json"
    val kept = KeptBundle(3, url, """{"modules":{},"metadata":{"keliver.sequence":"3","keliver.compose":"10@20"}}""")
    val client = ManifestPinningHttpClient(Fake(emptyMap()), url, null, compose = host).apply { pinLocal(kept) }
    val e = assertFailsWith<IOException> { client.download(url, emptyList()) }
    assertEquals("compose refused: the bundle needs 10@20; this host has level 19", e.message)
  }

  /**
   * This checkout's templates render the generated root (MS4-32 slice 2): the default host declares core, coil and the
   * values lock (from their own `ComposeApi` constants), and not the optional pickers and overlays, so a bundle that needs
   * those is refused as `compose-missing` and one that needs only what the host has is admitted.
   */
  @Test
  fun todaysTemplatesDeclareTheDefaultGeneratedGroupsAndRefuseABundleNeedingAnother() = runBlocking {
    val core = dev.keliver.compose.core.composeui.api.ComposeApi
    val coil = dev.keliver.compose.coil.composeui.api.ComposeApi
    val values = dev.keliver.calls.composeui.api.ComposeApi
    val extras = dev.keliver.compose.core.composeui.api.ExtrasApi
    // The 0.5 line's declaration (the shared host code under test reads the 0.4 line's, the neutral one: portal-relay's build.gradle).
    val declared = hostline_0_5.HostFeatures
    val levels = composeLevelsOf(declared.implemented)
    assertEquals(mapOf(core.KEY to core.LEVEL, extras.KEY to extras.LEVEL, coil.KEY to coil.LEVEL, values.KEY to values.LEVEL), levels)
    assertEquals(false, declared.servesLegacySchema)
    val facts = HostFacts(installId = "", hostVersion = null, floor = 0, compose = levels, legacy = declared.servesLegacySchema)
    // The lookup (a generated-only host) takes the entry that names what the host renders, and skips one that needs a group it lacks.
    val pickers = dev.keliver.compose.material3pickers.composeui.api.ComposeApi.KEY
    val needsCore = """{"${core.KEY}":${core.LEVEL},"${values.KEY}":${values.LEVEL}}"""
    fun pickGenerated(vararg entries: String) = pickFromIndex(index(*entries), emptyList(), facts = facts).getOrThrow().sequence
    assertEquals(2L, pickGenerated(entry(1, """{"${core.KEY}":1}"""), entry(2, needsCore)))
    assertEquals(1L, pickGenerated(entry(1, """{"${core.KEY}":1}"""), entry(2, """{"${core.KEY}":1,"$pickers":1}""")))
    assertEquals(1L, pickGenerated(entry(1, """{"${core.KEY}":1}"""), entry(2, """{"${core.KEY}":${core.LEVEL + 1}}""")))
    assertEquals(1L, pickGenerated(entry(1, """{"${core.KEY}":1}"""), entry(2, null)), "a bundle without the field: a generated-only host skips it")
    val url = "https://cdn.example/bundles/v2/manifest.zipline.json"
    val ok = """{"modules":{},"metadata":{"keliver.compose":"${core.KEY}@${core.LEVEL}"}}""".encodeUtf8()
    assertEquals(ok, ManifestPinningHttpClient(Fake(mapOf(url to ok)), url, ok.sha256().hex(), compose = levels, legacy = false).download(url, emptyList()))
    val m = """{"modules":{},"metadata":{"keliver.compose":"${core.KEY}@1,$pickers@1"}}""".encodeUtf8()
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(Fake(mapOf(url to m)), url, m.sha256().hex(), compose = levels, legacy = false).download(url, emptyList()) }
    assertEquals("compose refused: the bundle needs $pickers@1; this host has level 0", e.message)
    assertEquals("compose-missing", reportReason("not-loaded", e.message!!))
  }

  // MS4-32 R1 (design §33.1, KNOWN_BUGS U50): a bundle WITHOUT keliver.compose, per kind of host.

  /** A host that renders only generated groups: it can render nothing of a bundle with no field. */
  @Test
  fun aHostThatRendersOnlyGeneratedGroupsRefusesABundleWithoutTheField() = runBlocking {
    val refused = "compose refused: the bundle carries no keliver.compose; this host renders only the generated API (rebuild the guest with dev.keliver.compose-manifest)"
    assertEquals(refused, manifestComposeProblem(null, host, legacy = false))
    // ... also on a host that declares no group at all, and for a field that is present but empty (a plugin that wrote none): that one needs nothing.
    assertEquals(refused, manifestComposeProblem(null, emptyMap(), legacy = false))
    assertNull(manifestComposeProblem("", host, legacy = false))
    assertNull(manifestComposeProblem("10@19", host, legacy = false))
    // The lookup skips an entry with no compose constraint, and takes one that has it.
    val generatedOnly = HostFacts(installId = "", hostVersion = null, floor = 0, compose = host, legacy = false)
    assertEquals(1L, pickFromIndex(index(entry(1, """{"10":1}"""), entry(2, null)), emptyList(), facts = generatedOnly).getOrThrow().sequence)
    assertTrue(pickFromIndex(index(entry(2, null)), emptyList(), facts = generatedOnly).isFailure, "no entry with a compose constraint")
    // The manifest at load (network and crash rollback's kept copy), with the existing refusal.
    val url = "https://cdn.example/bundles/v4/manifest.zipline.json"
    val m = """{"modules":{},"metadata":{"keliver.sequence":"4"}}""".encodeUtf8()
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(Fake(mapOf(url to m)), url, m.sha256().hex(), compose = host, legacy = false).download(url, emptyList()) }
    assertEquals(refused, e.message)
    val kept = KeptBundle(3, url, """{"modules":{},"metadata":{"keliver.sequence":"3"}}""")
    val k = assertFailsWith<IOException> { ManifestPinningHttpClient(Fake(emptyMap()), url, null, compose = host, legacy = false).apply { pinLocal(kept) }.download(url, emptyList()) }
    assertEquals(refused, k.message)
    // The report reason is the existing one.
    assertEquals("compose-legacy", reportReason("not-loaded", refused))
    // The cache start (AcceptCachedBundle) takes the same check with the host's flag.
    assertEquals(refused, manifestComposeProblem(null, host, false))
    assertNull(manifestComposeProblem(null, host, true))
  }

  /**
   * The 0.4 line's hosts render the legacy schema only and carry no generated group: a bundle with no field is admitted.
   * (No host renders both: D1, MS4-32 slice 2, the 0.5 line is generated-only.)
   */
  @Test
  fun aLegacyHostAdmitsABundleWithoutTheField() = runBlocking {
    assertNull(manifestComposeProblem(null, host, legacy = true))
    val both = HostFacts(installId = "", hostVersion = null, floor = 0, compose = host, legacy = true)
    assertEquals(2L, pickFromIndex(index(entry(1, """{"10":1}"""), entry(2, null)), emptyList(), facts = both).getOrThrow().sequence)
    val url = "https://cdn.example/bundles/v4/manifest.zipline.json"
    val m = """{"modules":{},"metadata":{"keliver.sequence":"4"}}""".encodeUtf8()
    assertEquals(m, ManifestPinningHttpClient(Fake(mapOf(url to m)), url, m.sha256().hex(), compose = host, legacy = true).download(url, emptyList()))
  }

  /**
   * MS4-32 slice 1 (low 3): the cache start (both hosts' AcceptCachedBundle) is one function, so this pins what a host
   * does with a manifest Zipline's cache holds: before, each host spelled the chain out and nothing ran it.
   */
  @Test
  fun theCacheStartRefusesAndAdmitsByTheSameGate() {
    val engine = "quickjs-2021"
    fun problem(compose: String?, legacy: Boolean, levels: Map<String, Int> = host): String? {
      val metadata = buildMap {
        put("keliver.sequence", "4")
        if (compose != null) put(COMPOSE_METADATA_KEY, compose)
      }
      return cachedManifestProblem(metadata, floor = 0, crash = null, bridges = emptyMap(), engine = engine, compose = levels, legacy = legacy)
    }
    // No field, on a host that renders only the generated API: refused.
    assertEquals(
      "compose refused: the bundle carries no keliver.compose; this host renders only the generated API (rebuild the guest with dev.keliver.compose-manifest)",
      problem(null, legacy = false),
    )
    // A level the host lacks (a group it was built without, or a level above its own): refused.
    assertEquals("compose refused: the bundle needs 19@1; this host has level 0", problem("10@19,19@1", legacy = false))
    assertEquals("compose refused: the bundle needs 10@20; this host has level 19", problem("10@20", legacy = true))
    // A level the host meets: admitted; and no field on a host that also renders the legacy schema.
    assertNull(problem("10@19,100@3", legacy = false))
    assertNull(problem(null, legacy = true))
    // The earlier checks still come first: the floor, and the engine.
    val belowFloor = cachedManifestProblem(mapOf("keliver.sequence" to "4"), floor = 9, crash = null, bridges = emptyMap(), engine = engine, compose = host, legacy = true)
    assertTrue(belowFloor != null && "rollback refused" in belowFloor, belowFloor)
    val otherEngine = cachedManifestProblem(mapOf("keliver.sequence" to "4", ENGINE_METADATA_KEY to "quickjs-2026"), floor = 0, crash = null, bridges = emptyMap(), engine = engine, compose = host, legacy = true)
    assertTrue(otherEngine != null && "engine refused" in otherEngine, otherEngine)
    // The shared host code under test reads the 0.4 line's declaration: a legacy host that declares no group admits a bundle with no field.
    assertNull(cachedManifestProblem(mapOf("keliver.sequence" to "4"), floor = 0, crash = null, bridges = emptyMap(), engine = engine))
    // The 0.5 line's declaration (MS4-32 slice 2, generated-only): no field is refused; the default groups' levels are admitted.
    val declared = hostline_0_5.HostFeatures
    val levels = composeLevelsOf(declared.implemented)
    val noField = cachedManifestProblem(mapOf("keliver.sequence" to "4"), 0, null, emptyMap(), engine, levels, declared.servesLegacySchema)
    assertTrue(noField != null && "carries no keliver.compose" in noField, noField)
    val core = dev.keliver.compose.core.composeui.api.ComposeApi
    assertNull(
      cachedManifestProblem(
        mapOf("keliver.sequence" to "4", COMPOSE_METADATA_KEY to "${core.KEY}@${core.LEVEL}"),
        0,
        null,
        emptyMap(),
        engine,
        levels,
        declared.servesLegacySchema,
      ),
    )
  }

  /** The 0.5 line's templates render the generated API only (D1) and the 0.4 line's the legacy schema only; the shared code under test is the 0.4 line's. */
  @Test
  fun todaysTemplatesAreGeneratedOnlyOnTheCurrentLine() = runBlocking {
    assertTrue(!hostline_0_5.HostFeatures.servesLegacySchema)
    assertTrue(hostline_0_4.HostFeatures.servesLegacySchema)
    assertTrue(hosttemplate.HOST_SERVES_LEGACY, "portal-relay's build.gradle compiles the 0.4 line's declaration for the shared host code")
    val levels = composeLevelsOf(hostline_0_5.HostFeatures.implemented)
    assertTrue(manifestComposeProblem(null, levels, legacy = false)!!.startsWith("compose refused: the bundle carries no keliver.compose"))
    assertNull(manifestComposeProblem("", levels, legacy = false), "an empty field is a generated guest that uses no group")
  }

  /**
   * MS4-23 (design §33.2): core's hand-written extras have a level of their own, `extras`, in the same field and the same
   * gate. A host one extras level older than a bundle refuses it (at lookup, at load and at the cache start) as
   * `compose-missing`, whatever core's own level says; a host at the same level admits it; a host that declares core but
   * no extras level is level 0 for it.
   */
  @Test
  fun aHostOneExtrasLevelOlderRefusesAndEqualLevelsAdmit() = runBlocking {
    val newer = mapOf("10" to 19, "extras" to 3, "values" to 1)
    val older = newer + ("extras" to 2)
    val value = "10@19,extras@3,values@1"
    assertEquals(newer, parseCompose(value))
    // Equal levels admit; one extras level less refuses, with core's level met.
    assertNull(manifestComposeProblem(value, newer, legacy = false))
    assertEquals("compose refused: the bundle needs extras@3; this host has level 2", manifestComposeProblem(value, older, legacy = false))
    assertEquals("compose refused: the bundle needs extras@3; this host has level 0", manifestComposeProblem(value, newer - "extras", legacy = false))
    assertEquals("compose-missing", reportReason("not-loaded", manifestComposeProblem(value, older, legacy = false)!!))
    // A bundle at a lower extras level runs on a newer host (the lock only appends).
    assertNull(manifestComposeProblem("10@19,extras@1", newer, legacy = false))
    // The lookup: the older host keeps the entry it meets and skips the newer one; the equal host takes the newer one.
    val base = entry(1, """{"10":19,"extras":2}""")
    val next = entry(2, """{"10":19,"extras":3,"values":1}""")
    fun pickOn(levels: Map<String, Int>) = pickFromIndex(index(base, next), emptyList(), facts = HostFacts(installId = "", hostVersion = null, floor = 0, compose = levels, legacy = false)).getOrThrow().sequence
    assertEquals(1L, pickOn(older))
    assertEquals(2L, pickOn(newer))
    // The manifest at load (network) and the cache start take the same check.
    val url = "https://cdn.example/bundles/v2/manifest.zipline.json"
    val m = """{"modules":{},"metadata":{"keliver.compose":"$value"}}""".encodeUtf8()
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(Fake(mapOf(url to m)), url, m.sha256().hex(), compose = older, legacy = false).download(url, emptyList()) }
    assertEquals("compose refused: the bundle needs extras@3; this host has level 2", e.message)
    assertEquals(m, ManifestPinningHttpClient(Fake(mapOf(url to m)), url, m.sha256().hex(), compose = newer, legacy = false).download(url, emptyList()))
    val cached = mapOf("keliver.sequence" to "4", COMPOSE_METADATA_KEY to value)
    assertEquals(
      "compose refused: the bundle needs extras@3; this host has level 2",
      cachedManifestProblem(cached, 0, null, emptyMap(), "quickjs-2021", older, false),
    )
    assertNull(cachedManifestProblem(cached, 0, null, emptyMap(), "quickjs-2021", newer, false))
    // A host declares the level by the constants' form, as for a group.
    assertEquals(mapOf("extras" to 2), composeLevelsOf(KeliverHostFeatures.compose("extras", 2)))
    // The templates' own declaration admits a bundle built against this checkout's core and extras, and refuses one extras level above.
    val core = dev.keliver.compose.core.composeui.api.ComposeApi
    val extras = dev.keliver.compose.core.composeui.api.ExtrasApi
    val levels = composeLevelsOf(hostline_0_5.HostFeatures.implemented)
    assertNull(manifestComposeProblem("${core.KEY}@${core.LEVEL},${extras.KEY}@${extras.LEVEL}", levels, legacy = false))
    assertEquals(
      "compose refused: the bundle needs extras@${extras.LEVEL + 1}; this host has level ${extras.LEVEL}",
      manifestComposeProblem("${core.KEY}@${core.LEVEL},${extras.KEY}@${extras.LEVEL + 1}", levels, legacy = false),
    )
  }

  @Test
  fun refusalsAreReportedAsComposeMissing() {
    assertEquals("compose-missing", reportReason("not-loaded", "compose refused: the bundle needs 18@2; this host has level 0"))
    assertEquals("compose-missing", reportReason("fell-back", "compose refused: malformed keliver.compose"))
  }

  @Test
  fun thePublisherReadsTheValueAsTheHostsDo() {
    for (
      value in listOf(
        "10@19,18@2,values@1", "100@3", "", "10", "10@0", "core@1", "010@1", "2001@1", "10@1,10@2", "values@1,values@1",
        // MS4-23 (design §33.2): the extras key.
        "10@27,extras@2,values@1", "extras@1,extras@2", "extra@1", "Extras@1", "extras@0",
      )
    ) {
      val manifest = """{"modules":{},"metadata":{"keliver.compose":"$value"}}"""
      val publisher = signedCompose(manifest)
      val hostReading = parseCompose(value)
      assertEquals(hostReading == null, publisher.problem != null, value)
      if (hostReading != null) {
        // The constraint the publisher writes admits exactly a host rendering what the manifest says, and not one level less.
        val e = """{"sequence":1,"version":1,"widgetVersion":1,"capabilities":[],"manifest":"v1/manifest.zipline.json",
          |"manifestSha256":"$sha"${publisher.constraint?.let { ",\"constraints\":$it" } ?: ""}}
        """.trimMargin()
        assertEquals(1L, pickFromIndex(index(e), emptyList(), facts = facts(hostReading)).getOrThrow().sequence, value)
        for ((key, level) in hostReading) {
          assertTrue(pickFromIndex(index(e), emptyList(), facts = facts(hostReading + (key to level - 1))).isFailure, "$value without $key@$level")
        }
      }
    }
  }
}
