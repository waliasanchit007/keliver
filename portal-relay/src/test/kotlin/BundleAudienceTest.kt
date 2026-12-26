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
@file:Suppress("ktlint:standard:property-naming") // Fixture URLs, named like constants.

import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ManifestSigner
import app.cash.zipline.loader.ZiplineHttpClient
import hosttemplate.BundleAudience
import hosttemplate.CrashGuard
import hosttemplate.CrashStore
import hosttemplate.HOST_REQUIREMENTS
import hosttemplate.HostFacts
import hosttemplate.KeptBundle
import hosttemplate.ManifestPinningHttpClient
import hosttemplate.appProblem
import hosttemplate.cachedManifestProblem
import hosttemplate.channelProblem
import hosttemplate.keptForEngine
import hosttemplate.lastGoodForMinimum
import hosttemplate.pickFromIndex
import hosttemplate.reportReason
import hosttemplate.requiresProblem
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import okio.IOException

/**
 * Which signed bundles a host was meant to run: the build's lowest sequence, and the manifest's signed
 * `keliver.channel` and `keliver.requires`, on the hosts' three paths (the network, a cache start,
 * crash rollback's kept copy); and that the publisher writes, reads and refuses the same.
 */
class BundleAudienceTest {
  private val V = "https://cdn.example/bundles/v12/manifest.zipline.json"

  private fun manifest(vararg metadata: Pair<String, String>): String =
    JsonObject(mapOf("modules" to JsonObject(emptyMap()), "metadata" to JsonObject(metadata.toMap().mapValues { JsonPrimitive(it.value) }))).toString()

  private class Serves(private val body: ByteString) : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>) = body
  }

  /** What a host for [audience] does with [manifest] at each path: null when it loads, else why it is refused. */
  private fun verdicts(manifest: String, audience: BundleAudience): List<String?> {
    val metadata = Json.parseToJsonElement(manifest).jsonObject["metadata"]!!.jsonObject.mapValues { (it.value as JsonPrimitive).content }
    val network = ManifestPinningHttpClient(Serves(manifest.encodeUtf8()), V, manifest.encodeUtf8().sha256().hex(), audience = audience)
    val kept = KeptBundle(12, V, manifest)
    val local = ManifestPinningHttpClient(Serves(ByteString.EMPTY), V, null, audience = audience).apply { pinLocal(kept) }
    fun load(client: ManifestPinningHttpClient) = runCatching { runBlocking { client.download(V, emptyList()) } }.exceptionOrNull()?.let {
      assertTrue(it is IOException, "$it")
      it.message
    }
    return listOf(
      load(network),
      load(local),
      cachedManifestProblem(metadata, floor = 0, crash = null, bridges = emptyMap(), engine = DEFAULT_ENGINE, audience = audience),
    )
  }

  private fun assertRefusedEverywhere(text: String, reason: String, manifest: String, audience: BundleAudience) {
    for (why in verdicts(manifest, audience)) {
      assertTrue(why != null && text in why, "$why")
      assertEquals(reason, reportReason("not-loaded", why))
    }
  }

  private fun assertRunsEverywhere(manifest: String, audience: BundleAudience) = assertEquals(listOf(null, null, null), verdicts(manifest, audience))

  /** A new install has floor 0. A bundle server that serves it an old release is refused by the build's minimum alone. */
  @Test
  fun aNewInstallRefusesABundleOlderThanItsBuild() {
    val old = manifest("keliver.sequence" to "12")
    assertRunsEverywhere(old, BundleAudience()) // no minimum set: as before
    assertRefusedEverywhere("rollback refused: sequence 12 is below 80", "below-floor", old, BundleAudience(minSequence = 80))
    assertRunsEverywhere(old, BundleAudience(minSequence = 12))
    // An unsequenced bundle (from before W4) cannot say it is new enough.
    val unsequenced = ManifestPinningHttpClient(Serves(manifest().encodeUtf8()), V, null, audience = BundleAudience(minSequence = 80))
    val e = assertFailsWith<IOException> { runBlocking { unsequenced.download(V, emptyList()) } }
    assertTrue("no signed sequence" in e.message!!, e.message)
  }

  @Test
  fun crashRollbackNeverGoesBelowTheBuildsMinimum() {
    val guard = CrashGuard(
      object : CrashStore {
        private val values = mutableMapOf<String, String>()
        override fun read(key: String) = values[key]
        override fun write(values: Map<String, String?>): Boolean {
          values.forEach { (k, v) -> if (v == null) this.values.remove(k) else this.values[k] = v }
          return true
        }
        override fun <T> locked(block: () -> T): T = block()
      },
      "c",
    )
    val m12 = manifest("keliver.sequence" to "12")
    guard.loadStarting(12)
    guard.loaded(12, V, m12)
    assertTrue(guard.healthy(12))
    guard.loadStarting(13)
    repeat(2) { guard.failed(13, hosttemplate.CrashKind.EXCEPTION) }
    val kept = assertNotNull(guard.rollbackTo(13))
    assertEquals(kept, keptForEngine(kept, DEFAULT_ENGINE, BundleAudience(minSequence = 12)))
    assertNull(keptForEngine(kept, DEFAULT_ENGINE, BundleAudience(minSequence = 13)))
    assertNull(
      keptForEngine(KeptBundle(12, V, manifest("keliver.sequence" to "12", "keliver.channel" to "beta")), DEFAULT_ENGINE, BundleAudience("stable")),
    )
    // The floor lets the rolled-back bundle run below it; the build's minimum does not.
    fun cached(audience: BundleAudience) =
      cachedManifestProblem(mapOf("keliver.sequence" to "12"), 13, guard, emptyMap(), DEFAULT_ENGINE, audience = audience)
    assertNull(cached(BundleAudience()))
    assertTrue("below 13, the lowest this app build runs" in cached(BundleAudience(minSequence = 13))!!)
  }

  /** An app updated past everything it ever ran has nothing cached to start from. */
  @Test
  fun aCacheFromBeforeTheMinimumIsNothingCached() {
    val said = mutableListOf<String>()
    assertNull(lastGoodForMinimum(V, floor = 12, minSequence = 80) { said += it })
    assertTrue("no sequence below 80, and the highest run here is 12" in said.single(), said.toString())
    assertEquals(V, lastGoodForMinimum(V, floor = 80, minSequence = 80))
    assertEquals(V, lastGoodForMinimum(V, floor = 0, minSequence = 0))
    assertNull(lastGoodForMinimum(null, floor = 0, minSequence = 0))
  }

  /** The index lists a beta bundle as stable's: the manifest says otherwise, and it is signed. */
  @Test
  fun aBetaBundleListedAsStableIsRefused() {
    val beta = manifest("keliver.sequence" to "90", "keliver.channel" to "beta")
    val sha = beta.encodeUtf8().sha256().hex()
    val index = """{"format":1,"entries":[{"sequence":90,"channel":"stable","widgetVersion":1,"capabilities":[],
      |"manifest":"v12/manifest.zipline.json","manifestSha256":"$sha"}]}
    """.trimMargin()
    assertEquals(90L, pickFromIndex(index, emptyList()).getOrThrow().sequence) // the index alone cannot tell
    val network = ManifestPinningHttpClient(Serves(beta.encodeUtf8()), V, sha, audience = BundleAudience("stable"))
    val e = assertFailsWith<IOException> { runBlocking { network.download(V, emptyList()) } }
    assertEquals("channel refused: the bundle is signed for beta; this host takes stable", e.message)
    assertNull(network.servedManifest(V))
  }

  @Test
  fun aSignedChannelIsHeldToOnEveryPath() {
    fun signedFor(channel: String) = manifest("keliver.sequence" to "12", "keliver.channel" to channel)
    assertRefusedEverywhere("signed for beta; this host takes stable", "channel", signedFor("beta"), BundleAudience("stable"))
    assertRefusedEverywhere("signed for beta; this host takes canary and stable", "channel", signedFor("beta"), BundleAudience("canary"))
    assertRunsEverywhere(signedFor("beta"), BundleAudience("beta"))
    // Every host takes stable's, as it takes stable's entries; and one signed for several.
    assertRunsEverywhere(signedFor("stable"), BundleAudience("beta"))
    assertRunsEverywhere(signedFor("beta,stable"), BundleAudience("stable"))
    // No channel (an older signing block): any host, as before.
    assertRunsEverywhere(manifest("keliver.sequence" to "12"), BundleAudience("stable"))
    for (bad in listOf("", "Beta", "beta,", "beta, stable", "*")) {
      assertRefusedEverywhere("malformed keliver.channel", "channel", signedFor(bad), BundleAudience("beta"))
    }
  }

  /** One key may sign for two apps: a host that knows its name takes only its own app's bundles. */
  @Test
  fun aSignedAppNameIsHeldToOnEveryPath() {
    fun signedFor(app: String) = manifest("keliver.sequence" to "12", "keliver.app" to app)
    val shop = BundleAudience(app = "shop")
    assertRunsEverywhere(signedFor("shop"), shop)
    assertRefusedEverywhere("app refused: the bundle is signed for the app 'bank'; this host is for 'shop'", "app", signedFor("bank"), shop)
    assertRefusedEverywhere("this host is for 'shop'", "app", signedFor("Shop"), shop)
    // A bundle from before the field, and a host that has no name (a 0.4 one), go on as before.
    assertRunsEverywhere(manifest("keliver.sequence" to "12"), shop)
    assertRunsEverywhere(signedFor("bank"), BundleAudience())
    for (bad in listOf("", "a b", "shop,bank", "-shop", "a".repeat(65))) {
      assertRefusedEverywhere("app refused: malformed keliver.app", "app", signedFor(bad), shop)
    }
  }

  /** A bundle can require the check itself: then a host that cannot make it refuses, and so does one given no name to check. */
  @Test
  fun aBundleThatRequiresItsAppNeedsBothNames() {
    val both = manifest("keliver.sequence" to "12", "keliver.app" to "shop", "keliver.requires" to "app")
    assertRunsEverywhere(both, BundleAudience(app = "shop"))
    assertRefusedEverywhere("requires app, and this host was built without its app's name", "requires", both, BundleAudience())
    val unnamed = manifest("keliver.sequence" to "12", "keliver.requires" to "app")
    assertRefusedEverywhere("requires app, and its manifest names none", "requires", unnamed, BundleAudience(app = "shop"))
  }

  /** The hook for every later check: a host that does not know what a bundle requires refuses it. */
  @Test
  fun anUnknownSignedRequirementRefusesTheBundle() {
    fun requires(value: String) = manifest("keliver.sequence" to "12", "keliver.app" to "shop", "keliver.requires" to value)
    val host = BundleAudience(app = "shop")
    assertRefusedEverywhere("requires attestation@1, which this host does not know", "requires", requires("attestation@1"), host)
    assertRefusedEverywhere("requires attestation@1 and x, which", "requires", requires("attestation@1,channel,x"), host)
    assertRunsEverywhere(requires("channel"), host)
    assertRunsEverywhere(requires(HOST_REQUIREMENTS.joinToString(",")), host)
    assertRunsEverywhere(requires(""), host)
    for (bad in listOf("channel,", "a b", "channel, x")) assertRefusedEverywhere("malformed keliver.requires", "requires", requires(bad), host)
  }

  /** A field that is there but is not a string is malformed, never absent. */
  @Test
  fun aFieldThatIsNotAStringIsRefused() {
    for (field in listOf("keliver.channel", "keliver.requires", "keliver.app")) {
      val body = """{"modules":{},"metadata":{"keliver.sequence":"12","$field":7}}""".encodeUtf8()
      val host = BundleAudience(app = "shop")
      val e = assertFailsWith<IOException> { runBlocking { ManifestPinningHttpClient(Serves(body), V, null, audience = host).download(V, emptyList()) } }
      assertTrue("malformed $field" in e.message!!, e.message)
      assertNotNull(signedAudience(body.utf8()).problem)
    }
  }

  @Test
  fun anIndexEntryThatRequiresAnUnknownCheckIsSkipped() {
    fun index(requires: String) = """{"format":1,"entries":[
      |{"sequence":1,"widgetVersion":1,"capabilities":[],"manifest":"v1/m.json","manifestSha256":"${"ab".repeat(32)}"},
      |{"sequence":2,"widgetVersion":1,"capabilities":[],"manifest":"v2/m.json","manifestSha256":"${"ab".repeat(32)}","constraints":{"requires":$requires}}]}
    """.trimMargin()
    fun picked(requires: String) = pickFromIndex(index(requires), emptyList(), facts = HostFacts("", null, 0)).getOrThrow().sequence
    assertEquals(2L, picked("""["channel"]"""))
    assertEquals(1L, picked("""["attestation@1"]"""))
    assertEquals(1L, picked("\"channel\"")) // malformed: nobody's
    assertEquals(1L, picked("[7]"))
  }

  // --- the publisher ------------------------------------------------------------------------

  private val tmp = Files.createTempDirectory("bundle-audience").toFile()
  private val site = File(tmp, "site")

  @AfterTest fun cleanUp() {
    tmp.deleteRecursively()
  }

  private val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
  private fun raw32(encoded: ByteArray) = encoded.copyOfRange(encoded.size - 32, encoded.size).toByteString()
  private val publicHex = raw32(pair.public.encoded).hex()
  private val signer = ManifestSigner.Builder().addEd25519(PORTAL_SIGNING_KEY_NAME, raw32(pair.private.encoded)).build()

  private fun output(name: String, vararg metadata: Pair<String, String>): File {
    val dir = File(tmp, name).apply { mkdirs() }
    val bytes = "// $name".encodeToByteArray()
    File(dir, "main.zipline").writeBytes(bytes)
    val fields = JsonObject(metadata.toMap().mapValues { JsonPrimitive(it.value) })
    val json = """{"unsigned":{"signatures":{},"freshAtEpochMs":null,"baseUrl":null},
      |"modules":{"./main.js":{"url":"main.zipline","sha256":"${sha256Hex(bytes)}","dependsOnIds":[]}},
      |"mainModuleId":"./main.js","mainFunction":"zipline.ziplineMain","metadata":$fields}
    """.trimMargin()
    File(dir, "manifest.zipline.json").writeText(signer.sign(ZiplineManifest.decodeJson(json)).encodeJson())
    return dir
  }

  private fun entries() = Json.parseToJsonElement(File(site, "bundles/$INDEX_FILE").readText()).jsonObject["entries"]!!.jsonArray.map { it.jsonObject }

  private fun refused(expect: String, publish: () -> Unit) {
    val e = assertFailsWith<PublishRefused> { publish() }
    assertTrue(expect in e.message!!, e.message)
  }

  @Test
  fun aBundleIsPublishedOnlyWhereItWasSignedFor() {
    val beta = output("beta", "keliver.sequence" to "1", "keliver.channel" to "beta")
    refused("signed for channel beta, so hosts on stable would refuse it") { publishStatic(beta, site, publicHex, init = true) }
    publishStatic(beta, site, publicHex, channel = "beta", init = true)
    // Promotion signs nothing, so it cannot widen what was signed.
    refused("--republish <version> --expect-sequence <its sequence> --channel stable") { promoteStatic(site, 1, "stable", publicHex) }
    val both = output("both", "keliver.sequence" to "2", "keliver.channel" to "beta,stable", "keliver.requires" to "channel")
    publishStatic(both, site, publicHex, channel = "beta")
    val promoted = promoteStatic(site, 2, "stable", publicHex).entry
    // `channel` is in the entry's own field: as a constraint it would hide the entry from older hosts.
    assertNull(promoted["constraints"])
    // Signed for stable: every host takes it, so any channel may offer it.
    publishStatic(output("stable", "keliver.sequence" to "3", "keliver.channel" to "stable"), site, publicHex, channel = "canary")
    refused("malformed") { publishStatic(output("bad", "keliver.sequence" to "4", "keliver.channel" to "Beta"), site, publicHex) }
  }

  @Test
  fun aRequirementReachesTheIndexSoHostsWithoutItSkipTheEntry() {
    publishStatic(output("r", "keliver.sequence" to "1", "keliver.requires" to "attestation@1,channel"), site, publicHex, init = true)
    val constraints = entries().single()["constraints"]!!.jsonObject
    assertEquals(JsonObject(mapOf("requires" to JsonArray(listOf(JsonPrimitive("attestation@1"))))), constraints)
    assertTrue(pickFromIndex(File(site, "bundles/$INDEX_FILE").readText(), emptyList()).isFailure)
    assertEquals(HOST_REQUIREMENTS, ENFORCED_BY_EVERY_HOST)
  }

  @Test
  fun aRepublishSignsForItsOwnChannelAndNeverDropsARequirement() {
    publishStatic(output("b", "keliver.sequence" to "1", "keliver.channel" to "beta", "keliver.requires" to "channel"), site, publicHex, channel = "beta", init = true)
    val asked = mutableListOf<List<String>>()
    fun resign(dropRequires: Boolean = false): (File, Long, List<String>) -> Int = { dir, seq, channels ->
      asked += channels
      val f = File(dir, "manifest.zipline.json")
      val m = Json.parseToJsonElement(f.readText()).jsonObject
      val fields = m["metadata"]!!.jsonObject + ("keliver.sequence" to JsonPrimitive("$seq")) + ("keliver.channel" to JsonPrimitive(channels.joinToString(",")))
      val next = JsonObject(m + ("metadata" to JsonObject(if (dropRequires) fields - "keliver.requires" else fields)))
      f.writeText(signer.sign(ZiplineManifest.decodeJson(next.toString())).encodeJson())
      0
    }
    refused("no longer names channel") { republishStatic(site, 1, 1, publicHex, resign = resign(dropRequires = true)) }
    assertEquals(2L, republishStatic(site, 1, 1, publicHex, resign = resign()).sequence)
    assertEquals(3L, republishStatic(site, 1, 1, publicHex, channel = "stable", resign = resign()).sequence)
    republishStatic(site, 1, 1, publicHex, signedChannels = listOf("beta", "stable"), resign = resign())
    republishStatic(site, 4, 4, publicHex, resign = resign()) // keeps what v4 was signed for
    assertEquals(
      listOf(listOf("beta"), listOf("beta"), listOf("stable"), listOf("beta", "stable"), listOf("beta", "stable")),
      asked,
    )
    assertEquals("stable", signedAudience(File(site, "bundles/v3/manifest.zipline.json").readText()).channels!!.single())
  }

  /** The app a bundle was signed for goes with it: a publish refuses a malformed name, and a republish keeps the name as it is. */
  @Test
  fun theSignedAppNameStaysWithTheBundle() {
    refused("keliver.app 'a b' is malformed") { publishStatic(output("bad", "keliver.sequence" to "1", "keliver.app" to "a b"), site, publicHex, init = true) }
    refused("requires app but names no app") {
      publishStatic(output("noname", "keliver.sequence" to "1", "keliver.requires" to "app"), site, publicHex, init = true)
    }
    publishStatic(output("a", "keliver.sequence" to "1", "keliver.app" to "shop", "keliver.requires" to "app"), site, publicHex, init = true)
    fun resign(app: String?): (File, Long, List<String>) -> Int = { dir, seq, channels ->
      val f = File(dir, "manifest.zipline.json")
      val m = Json.parseToJsonElement(f.readText()).jsonObject
      val fields = m["metadata"]!!.jsonObject + ("keliver.sequence" to JsonPrimitive("$seq")) + ("keliver.channel" to JsonPrimitive(channels.joinToString(",")))
      val next = JsonObject(m + ("metadata" to JsonObject(if (app == null) fields - "keliver.app" else fields + ("keliver.app" to JsonPrimitive(app)))))
      f.writeText(signer.sign(ZiplineManifest.decodeJson(next.toString())).encodeJson())
      0
    }
    refused("differs from the original's") { republishStatic(site, 1, 1, publicHex, resign = resign("bank")) }
    refused("differs from the original's") { republishStatic(site, 1, 1, publicHex, resign = resign(null)) }
    assertEquals(2L, republishStatic(site, 1, 1, publicHex, resign = resign("shop")).sequence)
    // Every host that reads the requirement makes the check, so the entry does not repeat it: an older host skips a constraint it does not know.
    assertTrue(entries().none { "constraints" in it }, entries().toString())
  }

  @Test
  fun theBuildIsToldTheSequenceAndTheChannels() {
    assertEquals(
      listOf("-Pkeliver.sequence=7", "-Pkeliver.signedChannels=beta,stable"),
      KeliverPublish.signingProperties(7, listOf("beta", "stable")).toList(),
    )
    assertEquals(listOf("beta", "stable"), parseSignedChannels("beta,stable"))
    for (bad in listOf("", "Beta", "beta,", "beta,beta")) assertNull(parseSignedChannels(bad), bad)
  }

  /** The relay's own index and its legacy answer leave out what their hosts could not run. */
  @Test
  fun theRelayServesOnlyWhatItsHostsMayRun() {
    val store = File(tmp, "store")
    listOf(
      output("s1", "keliver.sequence" to "1", "keliver.channel" to "stable", "keliver.requires" to "channel"),
      output("s2", "keliver.sequence" to "2", "keliver.requires" to "attestation@1"),
      output("s3", "keliver.sequence" to "3", "keliver.channel" to "beta"),
    ).forEachIndexed { i, out ->
      out.copyRecursively(File(store, "v${i + 1}"))
      File(store, "v${i + 1}/meta.json").writeText("""{"widgetVersion":1,"capabilities":[],"createdAt":0}""")
    }
    val index = relayIndexJson(store)
    assertEquals(listOf("1", "2"), Json.parseToJsonElement(index).jsonObject["entries"]!!.jsonArray.map { (it.jsonObject["version"] as JsonPrimitive).content })
    assertEquals(1L, pickFromIndex(index, emptyList()).getOrThrow().sequence)
    assertEquals("v1", legacyLatest(store, 1, emptySet())?.name)
  }

  @Test
  fun thePublisherReadsTheFieldsAsHostsDo() {
    for (value in listOf("beta", "stable", "beta,stable", "", "Beta", "beta,", "a".repeat(33), "a".repeat(32))) {
      val m = manifest("keliver.channel" to value)
      for (channel in listOf("beta", "stable")) {
        assertEquals(channelProblem(value, channel) == null, audienceProblem(m, channel) == null, "'$value' on $channel")
      }
    }
    for (value in listOf("shop", "Shop.app-2", "", "a b", "a,b", "-a", "a".repeat(64), "a".repeat(65))) {
      val malformed = appProblem(value, "shop")?.contains("malformed") == true
      assertEquals(malformed, signedAudience(manifest("keliver.app" to value)).problem != null, "'$value'")
    }
    for (value in listOf("", "channel", "x@2", "x,", "a b", "X", "a".repeat(64), "a".repeat(65))) {
      val malformed = requiresProblem(value)?.contains("malformed") == true
      assertEquals(malformed, signedAudience(manifest("keliver.requires" to value)).problem != null, "'$value'")
    }
  }
}
