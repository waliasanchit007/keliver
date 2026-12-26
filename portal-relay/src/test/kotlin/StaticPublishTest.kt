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
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ManifestSigner
import hosttemplate.HostBridge
import hosttemplate.HostFacts
import hosttemplate.pickFromIndex
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.toByteString

/**
 * W3: keliver-publish's static layout (StaticIndex.kt). Bundles here are
 * signed by Zipline's own ManifestSigner, as a compile task signs them, and
 * read back by the hosts' own index reader (the template's BundleIndex.kt).
 */
class StaticPublishTest {
  private val tmp = Files.createTempDirectory("static-publish").toFile()

  @AfterTest fun cleanUp() {
    tmp.deleteRecursively()
  }

  private class Key(val publicHex: String, val signer: ManifestSigner)

  private fun key(): Key {
    val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    fun raw32(encoded: ByteArray) = encoded.copyOfRange(encoded.size - 32, encoded.size)
    return Key(
      raw32(pair.public.encoded).toByteString().hex(),
      ManifestSigner.Builder().addEd25519(PORTAL_SIGNING_KEY_NAME, raw32(pair.private.encoded).toByteString()).build(),
    )
  }

  private val app = key()

  /**
   * A compile task's output: two modules and a manifest naming them, signed by [by] (or unsigned),
   * with [seq] in the signed metadata as the W4 signing block writes it (none when null).
   */
  private fun output(name: String, title: String = name, by: Key? = app, seq: Long? = 1, bridges: String? = null, compose: String? = null): File {
    val dir = File(tmp, "out-$name").apply { mkdirs() }
    val modules = listOf("lib", "main").associateWith { m ->
      val bytes = "// $m of $title\n".encodeToByteArray()
      File(dir, "$m.zipline").writeBytes(bytes)
      sha256Hex(bytes)
    }
    val json = """{"unsigned":{"signatures":{},"freshAtEpochMs":null,"baseUrl":null},
      |"modules":{${modules.entries.joinToString(",") { (m, sha) -> "\"./$m.js\":{\"url\":\"$m.zipline\",\"sha256\":\"$sha\",\"dependsOnIds\":[]}" }}},
      |"mainModuleId":"./main.js","mainFunction":"zipline.ziplineMain"${metadata(seq, bridges, compose)}}
    """.trimMargin().replace("\n", "")
    val manifest = ZiplineManifest.decodeJson(json)
    File(dir, "manifest.zipline.json").writeText((by?.signer?.sign(manifest) ?: manifest).encodeJson())
    return dir
  }

  private fun metadata(seq: Long?, bridges: String?, compose: String? = null): String {
    val pairs = listOfNotNull(
      seq?.let { "\"$SEQUENCE_METADATA_KEY\":\"$it\"" },
      bridges?.let { "\"$BRIDGES_METADATA_KEY\":\"$it\"" },
      compose?.let { "\"$COMPOSE_METADATA_KEY\":\"$it\"" },
    )
    return if (pairs.isEmpty()) "" else pairs.joinToString(",", ",\"metadata\":{", "}")
  }

  private val site = File(tmp, "site")
  private val bundles = File(site, "bundles")
  private fun index() = Json.parseToJsonElement(File(bundles, INDEX_FILE).readText()).jsonObject
  private fun entries() = index()["entries"]!!.jsonArray.map { it.jsonObject }

  @Test
  fun publishesVersionedDirectoriesAndAnIndexAtTheNextSequence() {
    val at = Instant.parse("2026-10-07T12:00:00Z")
    val first = publishStatic(output("one"), site, app.publicHex, capabilities = listOf("host-sql@1"), now = at, init = true)
    val second = publishStatic(output("two", seq = 2), site, app.publicHex)
    assertEquals(1 to 1L, first.version to first.sequence)
    assertEquals(2 to 2L, second.version to second.sequence)
    assertEquals(1, index()["format"]!!.jsonPrimitive.content.toInt())
    val e = entries()
    assertEquals(listOf(1L, 2L), e.map { it["sequence"]!!.jsonPrimitive.content.toLong() })
    assertEquals("v1/manifest.zipline.json", e[0]["manifest"]!!.jsonPrimitive.content)
    assertEquals("stable", e[0]["channel"]!!.jsonPrimitive.content)
    assertEquals(listOf("host-sql@1"), e[0]["capabilities"]!!.jsonArray.map { it.jsonPrimitive.content })
    assertEquals("2026-10-07T12:00:00Z", e[0]["createdAt"]!!.jsonPrimitive.content)
    for (v in 1..2) {
      val copied = File(bundles, "v$v/manifest.zipline.json")
      assertEquals(sha256Hex(copied.readBytes()), e[v - 1]["manifestSha256"]!!.jsonPrimitive.content)
      assertTrue(File(bundles, "v$v/main.zipline").isFile)
    }
    // No staging directory or temp index is left behind.
    assertEquals(setOf(".publish.lock", "index.json", "v1", "v2"), bundles.list()!!.toSet())
  }

  @Test
  fun theHostsIndexReaderPicksWhatWasPublished() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, capabilities = listOf("host-http@1"))
    val withHttp = pickFromIndex(File(bundles, INDEX_FILE).readText(), listOf("host-sql@1", "host-http@1")).getOrThrow()
    assertEquals(2L, withHttp.sequence)
    assertEquals(sha256Hex(File(bundles, withHttp.manifestPath).readBytes()), withHttp.manifestSha256)
    // A host without HostHttp gets the newest bundle it can run.
    assertEquals(1L, pickFromIndex(File(bundles, INDEX_FILE).readText(), listOf("host-sql@1")).getOrThrow().sequence)
  }

  @Test
  fun existingEntriesAreKeptVerbatimIncludingFieldsThisToolDoesNotKnow() {
    bundles.mkdirs()
    File(bundles, INDEX_FILE).writeText(
      """{"format":1,"note":"kept","entries":[{"sequence":7,"version":3,"channel":"beta","constraints":{"minHostVersion":4},"manifest":"v3/manifest.zipline.json"}]}""",
    )
    // This hand-written index has no v3/ to read its signer from (W8's guard would refuse); not what is tested here.
    val p = publishStatic(output("next", seq = 8), site, app.publicHex, acceptKeyChange = true)
    assertEquals(4 to 8L, p.version to p.sequence) // past the highest version AND the highest sequence
    assertEquals("kept", index()["note"]!!.jsonPrimitive.content)
    assertEquals(JsonObject(mapOf("minHostVersion" to JsonPrimitive(4))), entries()[0]["constraints"])
  }

  @Test
  fun aVersionDirectoryWithoutAnEntryIsNeverReused() {
    File(bundles, "v5").mkdirs()
    assertEquals(6, publishStatic(output("x"), site, app.publicHex, init = true).version)
  }

  @Test
  fun withoutTheLiveIndexItRefusesUnlessThisIsTheFirstPublish() {
    // An empty CI checkout would otherwise write v1 at sequence 1 again and,
    // once uploaded, replace the v1 hosts already load.
    assertRefusedAndNothingWritten("--init") { publishStatic(output("first"), site, app.publicHex) }
    assertFalse(site.exists())
    File(bundles, "v3").mkdirs() // a v<N> downloaded without its index
    assertRefusedAndNothingWritten("download the served bundles/index.json") { publishStatic(output("x"), site, app.publicHex) }
    assertEquals(4, publishStatic(output("x"), site, app.publicHex, init = true).version)
    // From then on the index is there and --init is not needed.
    assertEquals(5, publishStatic(output("y", seq = 2), site, app.publicHex).version)
  }

  @Test
  fun anOutDirectoryInsideTheCompileOutputIsRefused() {
    val out = output("o")
    val before = out.walkTopDown().map { it.relativeTo(out).path }.toSet()
    val e = assertFailsWith<PublishRefused> { publishStatic(out, File(out, "site"), app.publicHex, init = true) }
    assertTrue("inside the compile output" in e.message!!, e.message)
    assertEquals(before, out.walkTopDown().map { it.relativeTo(out).path }.toSet())
  }

  @Test
  fun aSecondPublishHoldingTheLockIsRefusedWithoutASigningHint() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    java.nio.channels.FileChannel.open(
      File(bundles, ".publish.lock").toPath(),
      java.nio.file.StandardOpenOption.WRITE,
    ).use { ch ->
      ch.lock().use {
        val two = output("two", seq = 2)
        val before = snapshot()
        val e = assertFailsWith<PublishRefused> { publishStatic(two, site, app.publicHex) }
        assertTrue(".publish.lock" in e.message!!, e.message)
        assertFalse(e.aboutSigning)
        assertEquals(before, snapshot())
      }
    }
  }

  @Test
  fun refusalsSayWhetherTheBundleItselfWasTheProblem() {
    val unsigned = assertFailsWith<PublishRefused> { publishStatic(output("u", by = null), site, app.publicHex, init = true) }
    assertTrue(unsigned.aboutSigning)
    val noIndex = assertFailsWith<PublishRefused> { publishStatic(output("n"), site, app.publicHex) }
    assertFalse(noIndex.aboutSigning)
  }

  private fun assertRefusedAndNothingWritten(expect: String, publish: () -> Unit) {
    val before = snapshot()
    val e = assertFailsWith<PublishRefused> { publish() }
    assertTrue(expect in e.message!!, e.message)
    assertEquals(before, snapshot(), "the site changed")
  }

  private fun snapshot(): Map<String, String> =
    site.walkTopDown().filter { it.isFile || it.isDirectory }.associate { it.relativeTo(tmp).path to if (it.isFile) sha256Hex(it.readBytes()) else "dir" }

  @Test
  fun anUnsignedBundleIsRefusedAndNoDirectoryIsCreated() {
    assertRefusedAndNothingWritten("UNSIGNED") { publishStatic(output("u", by = null), site, app.publicHex, init = true) }
    assertFalse(site.exists())
  }

  @Test
  fun aBundleSignedByAnotherKeyIsRefusedAndTheIndexIsUnchanged() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    assertRefusedAndNothingWritten("does not verify") { publishStatic(output("f", by = key(), seq = 2), site, app.publicHex) }
  }

  @Test
  fun anIncompleteOrAlteredBundleIsRefused() {
    val missing = output("m").also { File(it, "lib.zipline").delete() }
    assertRefusedAndNothingWritten("missing") { publishStatic(missing, site, app.publicHex, init = true) }
    val altered = output("a").also { File(it, "lib.zipline").appendText("x") }
    assertRefusedAndNothingWritten("signed manifest says") { publishStatic(altered, site, app.publicHex, init = true) }
  }

  /** Hosts refuse a file past their limit while it downloads, so such a bundle is never published. */
  @Test
  fun aFileLargerThanHostsDownloadIsRefused() {
    assertEquals(hosttemplate.MAX_DOWNLOAD_BYTES, MAX_MODULE_BYTES)
    assertEquals(hosttemplate.MAX_MANIFEST_BYTES, MAX_MANIFEST_BYTES)
    assertEquals(hosttemplate.MAX_LOAD_BYTES, MAX_BUNDLE_BYTES)
    val three = output("three")
    for (name in listOf("lib", "b", "c")) java.io.RandomAccessFile(File(three, "$name.zipline"), "rw").use { it.setLength(6L shl 20) }
    assertRefusedAndNothingWritten("in all, and hosts refuse one over $MAX_BUNDLE_BYTES") { publishStatic(three, site, app.publicHex, init = true) }
    val large = output("large")
    java.io.RandomAccessFile(File(large, "lib.zipline"), "rw").use { it.setLength(MAX_MODULE_BYTES + 1) }
    assertRefusedAndNothingWritten("hosts refuse one over $MAX_MODULE_BYTES") { publishStatic(large, site, app.publicHex, init = true) }
    val manifest = output("large-manifest")
    File(manifest, "manifest.zipline.json").appendText(" ".repeat(MAX_MANIFEST_BYTES.toInt()))
    assertRefusedAndNothingWritten("hosts refuse one over $MAX_MANIFEST_BYTES") { publishStatic(manifest, site, app.publicHex, init = true) }
  }

  @Test
  fun aModuleUrlOutsideTheBundleIsRefused() {
    val out = output("escape")
    val m = File(out, "manifest.zipline.json")
    val signed = app.signer.sign(ZiplineManifest.decodeJson(m.readText().replace("\"lib.zipline\"", "\"../lib.zipline\""))).encodeJson()
    m.writeText(signed)
    assertRefusedAndNothingWritten("outside the bundle directory") { publishStatic(out, site, app.publicHex, init = true) }
  }

  @Test
  fun anIndexThisToolCannotReadIsRefusedNotOverwritten() {
    bundles.mkdirs()
    val twoAtSequence3 = """{"format":1,"entries":[{"sequence":3,"version":1},{"sequence":3,"version":2}]}"""
    val twoForV1 = """{"format":1,"entries":[{"sequence":1,"version":1},{"sequence":2,"version":1}]}"""
    val outOfRange = """{"format":1,"entries":[{"sequence":1,"version":2147483647}]}"""
    for (bad in listOf("not json", """{"format":2,"entries":[]}""", """{"format":1}""", """{"format":1,"entries":[{"version":1}]}""", twoAtSequence3, twoForV1, outOfRange)) {
      File(bundles, INDEX_FILE).writeText(bad)
      assertRefusedAndNothingWritten("index.json") { publishStatic(output("i"), site, app.publicHex) }
    }
  }

  @Test
  fun aChannelNameIsChecked() {
    assertRefusedAndNothingWritten("channel") { publishStatic(output("c"), site, app.publicHex, channel = "../beta", init = true) }
    assertEquals("beta", publishStatic(output("b"), site, app.publicHex, channel = "beta", init = true).entry["channel"]!!.jsonPrimitive.content)
  }

  @Test
  fun theRelayServesTheSameFormatFromItsStore() {
    val store = File(tmp, "store-bundles")
    for ((v, caps) in listOf(1 to "", 2 to "\"host-http@1\"")) {
      val dir = File(store, "v$v")
      output("r$v").copyRecursively(dir)
      File(dir, "meta.json").writeText("""{"version":$v,"widgetVersion":1,"capabilities":[$caps],"createdAt":1759838400000}""")
    }
    File(store, "v9-not-a-bundle").mkdirs()
    // Publishes that did not finish (the relay writes meta.json last), and a meta.json without an
    // integer widgetVersion: /bundles/latest never picks these, so the index must not list them.
    output("r3").copyRecursively(File(store, "v3"))
    output("r4").copyRecursively(File(store, "v4"))
    File(store, "v4/meta.json").writeText("""{"version":4,"capabilities":[]}""")
    output("r5").copyRecursively(File(store, "v5"))
    File(store, "v5/meta.json").writeText("not json")
    val idx = Json.parseToJsonElement(relayIndexJson(store)).jsonObject
    val e = idx["entries"]!!.jsonArray.map { it.jsonObject }
    assertEquals(listOf(1L, 2L), e.map { it["sequence"]!!.jsonPrimitive.content.toLong() })
    assertEquals(sha256Hex(File(store, "v2/manifest.zipline.json").readBytes()), e[1]["manifestSha256"]!!.jsonPrimitive.content)
    assertEquals(JsonArray(listOf(JsonPrimitive("host-http@1"))), e[1]["capabilities"])
    assertEquals(2L, pickFromIndex(relayIndexJson(store), listOf("host-http@1")).getOrThrow().sequence)
    assertEquals(1L, pickFromIndex(relayIndexJson(store), emptyList()).getOrThrow().sequence)
  }

  @Test
  fun theSignedSequenceMustBeTheOneThisPublishTakes() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    // Signed for sequence 1 again (a replay of an old build), or for one ahead.
    assertRefusedAndNothingWritten("signed for sequence 1, but this publish is sequence 2") {
      publishStatic(output("stale", seq = 1), site, app.publicHex)
    }
    assertRefusedAndNothingWritten("signed for sequence 3, but this publish is sequence 2") {
      publishStatic(output("ahead", seq = 3), site, app.publicHex)
    }
    assertEquals(2L, publishStatic(output("two", seq = 2), site, app.publicHex).sequence)
  }

  @Test
  fun aManifestWithoutASignedSequenceIsRefusedWithTheUpgradeHint() {
    val e = assertFailsWith<PublishRefused> { publishStatic(output("old-block", seq = null), site, app.publicHex, init = true) }
    assertTrue("no signed $SEQUENCE_METADATA_KEY" in e.message!!, e.message)
    assertFalse(e.aboutSigning) // the fix is the scaffolder upgrade, not the signing key
    assertFalse(site.exists())
  }

  @Test
  fun anInitOverExistingBundlesContinuesTheirSignedSequences() {
    // bundles/v<N>/ downloaded without the index: their signed sequences still bind.
    output("old", seq = 7).copyRecursively(File(bundles, "v3"))
    assertRefusedAndNothingWritten("this publish is sequence 8") { publishStatic(output("x", seq = 1), site, app.publicHex, init = true) }
    val p = publishStatic(output("x8", seq = 8), site, app.publicHex, init = true)
    assertEquals(4 to 8L, p.version to p.sequence)
  }

  /** Changes the index entries for v[version] with [change], as an index edited on the server could say. */
  private fun editEntries(version: Int, change: (JsonObject) -> JsonObject) {
    val i = index()
    val changed = i["entries"]!!.jsonArray.map { it.jsonObject }.map { e -> if (e["version"]!!.jsonPrimitive.int == version) change(e) else e }
    File(bundles, INDEX_FILE).writeText(JsonObject(i + ("entries" to JsonArray(changed))).toString())
  }

  private fun setIndexSequence(version: Int, sequence: Long) = editEntries(version) { JsonObject(it + ("sequence" to JsonPrimitive(sequence))) }

  @Test
  fun anIndexAheadOfItsSignedBundlesIsRefusedAndSaysHowToRepairIt() {
    twoPublished()
    setIndexSequence(2, 999_999_999_999_999_990)
    assertRefusedAndNothingWritten("says sequence 999999999999999990 for v2, but v2's signed manifest says 2") {
      publishStatic(output("next", seq = 999_999_999_999_999_991), site, app.publicHex)
    }
    // Saying that a key change is meant does not make true a number the bundle itself contradicts.
    assertRefusedAndNothingWritten("set that entry's sequence back to 2") {
      publishStatic(output("next2", seq = 999_999_999_999_999_991), site, app.publicHex, acceptKeyChange = true)
    }
    assertRefusedAndNothingWritten("v2's signed manifest says 2") {
      republishStatic(site, 1, 1, app.publicHex) { _, _, _ -> error("re-signed") }
    }
    setIndexSequence(2, 3) // by one is as wrong
    assertRefusedAndNothingWritten("v2's signed manifest says 2") { publishStatic(output("n4", seq = 4), site, app.publicHex) }
    setIndexSequence(2, 2) // repaired as the message says
    assertEquals(3L, publishStatic(output("n3", seq = 3), site, app.publicHex).sequence)
  }

  @Test
  fun aSequenceThatCannotBeCheckedIsRefusedUnlessAKeyChangeIsMeantAndRoomIsLeft() {
    twoPublished()
    File(bundles, "v2").deleteRecursively()
    assertRefusedAndNothingWritten("v2/manifest.zipline.json is not in") { publishStatic(output("n", seq = 3), site, app.publicHex) }
    setIndexSequence(2, 999_999_999_999_999_990)
    assertRefusedAndNothingWritten("would leave too few numbers") {
      publishStatic(output("far", seq = 999_999_999_999_999_991), site, app.publicHex, acceptKeyChange = true)
    }
    setIndexSequence(2, 2)
    // Its directory is gone, so the version comes from the index.
    assertEquals(3L, publishStatic(output("n3", seq = 3), site, app.publicHex, acceptKeyChange = true).sequence)
  }

  @Test
  fun aManifestNoListedKeySignedDoesNotRaiseTheSequence() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    output("foreign", by = key(), seq = 999_999_999_999_999_990).copyRecursively(File(bundles, "v7"))
    assertRefusedAndNothingWritten("v7's manifest says sequence 999999999999999990, but no key in") {
      publishStatic(output("two", seq = 2), site, app.publicHex)
    }
    File(bundles, "v7").deleteRecursively()
    assertEquals(2L, publishStatic(output("two", seq = 2), site, app.publicHex).sequence)
  }

  /** The relay signs a bundle for the version it stores it as. */
  @Test
  fun theRelaysNextVersionStopsAtTheHighestOneADirectoryCanHave() {
    assertEquals(1, nextStoredVersion(bundles))
    for (d in listOf("v2", "v10", "v-3", "v2147483647", "vx")) File(bundles, d).mkdirs()
    assertEquals(11, nextStoredVersion(bundles))
    File(bundles, "v999999999").mkdirs()
    assertRefusedAndNothingWritten("the highest number a bundle can have") { nextStoredVersion(bundles) }
  }

  @Test
  fun anIndexSequenceNoHostReadsIsRefused() {
    twoPublished()
    setIndexSequence(2, 1_000_000_000_000_000_000)
    assertRefusedAndNothingWritten("has sequence 1000000000000000000") { publishStatic(output("n", seq = 3), site, app.publicHex) }
  }

  /** From before W4 the signed manifest has no sequence: the entry's counts only up to what a publisher could have written. */
  @Test
  fun aBundleFromBeforeSignedSequencesCountsUpToItsVersion() {
    output("old", seq = null).copyRecursively(File(bundles, "v3"))
    fun old(seq: Long) = File(bundles, INDEX_FILE).writeText("""{"format":1,"entries":[{"sequence":$seq,"version":3,"channel":"stable"}]}""")
    old(4)
    assertRefusedAndNothingWritten("v3's manifest carries no signed") { publishStatic(output("x5", seq = 5), site, app.publicHex) }
    old(3)
    assertEquals(4L, publishStatic(output("x4", seq = 4), site, app.publicHex).sequence)
  }

  @Test
  fun theCliRefusesAnIndexAheadOfItsBundlesBeforeItBuilds() {
    val appDir = File(tmp, "aheadapp").apply { mkdirs() }
    File(appDir, "keliver.portal.json").writeText("""{"screensDir":"s","publishTask":":t","publishOutput":"build/z"}""")
    twoPublished()
    setIndexSequence(2, 500)
    val before = snapshot()
    for (extra in listOf(emptyList(), listOf("--accept-key-change"), listOf("--republish", "1", "--expect-sequence", "1"))) {
      val code = KeliverPublish.run(
        listOf(appDir.path, "--out", site.path) + extra,
        app.publicHex,
        { _, _, _ -> error("re-signed") },
        build = { _, _, _ -> error("built") },
      )
      assertEquals(4, code, extra.toString())
    }
    assertEquals(before, snapshot())
  }

  /** An app for keliver-publish's command line, whose build and re-sign must never run. */
  private fun refusingCli(vararg args: String): Pair<Int, String> {
    val appDir = File(tmp, "refusing").apply { mkdirs() }
    File(appDir, "keliver.portal.json").writeText("""{"screensDir":"s","publishTask":":t","publishOutput":"build/z"}""")
    val bytes = java.io.ByteArrayOutputStream()
    val (out, err) = System.out to System.err
    val capture = java.io.PrintStream(bytes, true)
    System.setOut(capture)
    System.setErr(capture)
    val code = try {
      KeliverPublish.run(
        listOf(appDir.path, "--out", site.path) + args,
        app.publicHex,
        { _, _, _ -> error("re-signed") },
        build = { _, _, _ -> error("built") },
      )
    } finally {
      System.setOut(out)
      System.setErr(err)
    }
    return code to bytes.toString(Charsets.UTF_8)
  }

  /** A version is as unsigned as the index: one no publisher reached is refused before the build, naming what to repair. */
  @Test
  fun aVersionFarAboveThePublishedOnesIsRefusedBeforeTheBuild() {
    twoPublished()
    val good = File(bundles, INDEX_FILE).readText()
    for (version in listOf(999_999_999, 999_999_998, 50_000)) {
      editEntries(1) { JsonObject(it + ("version" to JsonPrimitive(version))) }
      for (extra in listOf(emptyList(), listOf("--accept-key-change"))) {
        val before = snapshot()
        val (code, log) = refusingCli(*extra.toTypedArray())
        assertEquals(4, code, log)
        assertTrue("the entry for v$version" in log && "Restore index.json from your last publish" in log, log)
        assertEquals(before, snapshot())
      }
      File(bundles, INDEX_FILE).writeText(good)

      val dir = File(bundles, "v$version").apply { mkdirs() }
      val (code, log) = refusingCli()
      assertEquals(4, code, log)
      assertTrue("the directory $dir" in log && "delete it" in log, log)
      // The unnumbered manifest of an old bundle does not lift the sequence to its directory's number either.
      output("old$version", seq = null).copyRecursively(dir)
      editEntries(1) { JsonObject(it + mapOf("version" to JsonPrimitive(version), "sequence" to JsonPrimitive(version))) }
      val (raised, why) = refusingCli()
      assertEquals(4, raised, why)
      assertTrue("v$version" in why, why)
      dir.deleteRecursively()
      File(bundles, INDEX_FILE).writeText(good)
    }
    // Numbers an unfinished publish used up are no reason to refuse.
    File(bundles, "v40").mkdirs()
    assertEquals(41 to 3L, publishStatic(output("three", seq = 3), site, app.publicHex).let { it.version to it.sequence })
  }

  // --- A republish or a promotion takes the bundle its entry names --------------

  /** v[a] and v[b] trade places, directory and index entry both: every unsigned name still agrees. */
  private fun swapBundles(a: Int, b: Int) {
    val held = File(tmp, "held")
    assertTrue(File(bundles, "v$a").renameTo(held) && File(bundles, "v$b").renameTo(File(bundles, "v$a")) && held.renameTo(File(bundles, "v$b")))
    val byVersion = entries().associateBy { it["version"]!!.jsonPrimitive.int }
    for ((version, other) in listOf(a to b, b to a)) {
      editEntries(version) { e -> JsonObject(e + listOf("sequence", "manifestSha256").associateWith { byVersion.getValue(other)[it]!! }) }
    }
  }

  @Test
  fun aRepublishTakesTheSignedSequenceFromThePerson() {
    twoPublished()
    publishStatic(output("three", seq = 3), site, app.publicHex)
    val before = snapshot()
    // Without it: what the bundle is, and what to run. Nothing is signed.
    val (code, log) = refusingCli("--republish", "1")
    assertEquals(2, code, log)
    for (part in listOf("signed sequence  1", "signed channel", "zipline.ziplineMain", "created", "--republish 1 --expect-sequence 1")) assertTrue(part in log, "'$part' is not in: $log")
    val (wrong, why) = refusingCli("--republish", "1", "--expect-sequence", "2")
    assertEquals(4, wrong, why)
    assertTrue("v1 is signed for sequence 1, not 2" in why, why)
    assertEquals(before, snapshot())

    swapBundles(1, 3)
    val swapped = snapshot()
    val (refused, reason) = refusingCli("--republish", "1", "--expect-sequence", "1")
    assertEquals(4, refused, reason)
    assertTrue("v1 is signed for sequence 3, not 1" in reason, reason)
    val (asked, shown) = refusingCli("--republish", "1")
    assertEquals(2, asked, shown)
    assertTrue("signed sequence  3" in shown, shown)
    assertEquals(swapped, snapshot())
  }

  /** v[version]'s directory, and its entry's sha256, replaced by [bundle]: what a server could offer in its place. */
  private fun replaceBundle(version: Int, bundle: File) {
    val dir = File(bundles, "v$version")
    dir.deleteRecursively()
    bundle.copyRecursively(dir)
    val sha = JsonPrimitive(sha256Hex(File(dir, "manifest.zipline.json").readBytes()))
    editEntries(version) { JsonObject(it + ("manifestSha256" to sha)) }
  }

  @Test
  fun aRepublishOfADirectoryHoldingAnotherSignedBundleIsRefused() {
    twoPublished()
    publishStatic(output("three", seq = 3), site, app.publicHex)
    val neverCalled: (File, Long, List<String>) -> Int = { _, _, _ -> error("re-signed") }
    replaceBundle(2, output("other", seq = 1))
    assertRefusedAndNothingWritten("v2's manifest is signed for sequence 1, but its index entry says 2") {
      republishStatic(site, 2, 2, app.publicHex, resign = neverCalled)
    }
    replaceBundle(2, output("unnumbered", seq = null))
    assertRefusedAndNothingWritten("v2's manifest carries no signed $SEQUENCE_METADATA_KEY") {
      republishStatic(site, 2, 2, app.publicHex, resign = neverCalled)
    }
  }

  @Test
  fun aPromotionOfADirectoryHoldingAnotherSignedBundleIsRefused() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, channel = "beta")
    replaceBundle(2, output("other", seq = 1))
    assertRefusedAndNothingWritten("v2's manifest is signed for sequence 1, but its index entry says 2") {
      promoteStatic(site, 2, "stable", app.publicHex)
    }
    replaceBundle(2, output("unnumbered", seq = null))
    assertRefusedAndNothingWritten("v2's manifest carries no signed $SEQUENCE_METADATA_KEY") {
      promoteStatic(site, 2, "stable", app.publicHex)
    }
  }

  @Test
  fun anotherPublishLandingBeforeTheLockIsCaughtUnderIt() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    val e = assertFailsWith<PublishRefused> {
      publishStatic(output("late", seq = 2), site, app.publicHex, beforeLock = {
        // Between this publish's checks and its lock, another takes sequence 2.
        publishStatic(output("early", seq = 2), site, app.publicHex)
      })
    }
    assertTrue("signed for sequence 2, but this publish is sequence 3" in e.message!!, e.message)
    assertEquals(listOf(1L, 2L), entries().map { it["sequence"]!!.jsonPrimitive.content.toLong() })
    assertEquals(setOf(".publish.lock", "index.json", "v1", "v2"), bundles.list()!!.toSet()) // no staging, no v3
  }

  @Test
  fun theSequenceIsInTheSignedPartOfTheManifest() {
    // Rewriting the sequence of a signed manifest breaks its signature: hosts can trust the number.
    val out = output("signed", seq = 1)
    val m = File(out, "manifest.zipline.json")
    m.writeText(m.readText().replace("\"$SEQUENCE_METADATA_KEY\":\"1\"", "\"$SEQUENCE_METADATA_KEY\":\"9\""))
    assertEquals("9", signedSequenceText(m.readText()))
    assertRefusedAndNothingWritten("does not verify") { publishStatic(out, site, app.publicHex, init = true) }
  }

  @Test
  fun theCliPublishesRefusesAndReportsBuildFailures() {
    val appDir = File(tmp, "app").apply { mkdirs() }
    output("cli").copyRecursively(File(appDir, "build/zipline/Development"))
    File(appDir, "keliver.portal.json").writeText(
      """{"screensDir":"src/jsMain/kotlin/screens","publishTask":":compileDevelopmentExecutableKotlinJsZipline","publishOutput":"build/zipline/Development"}""",
    )
    File(appDir, "src/jsMain/kotlin/screens").mkdirs()
    File(appDir, "src/jsMain/kotlin/screens/capabilities.txt").writeText("# required\nhost-sql@1\n")
    val keyFile = File(tmp, "app.pub").apply { writeText(app.publicHex + "\n") }
    val out = File(tmp, "cli-site").path

    var built = emptyList<String>()
    // Without the live index (or --init) nothing is built or published.
    assertEquals(4, KeliverPublish.run(listOf(appDir.path, "--out", out, "--public-key-file", keyFile.path), null) { _, _, _ -> error("built") })
    assertFalse(File(out).exists())
    val ok = KeliverPublish.run(listOf(appDir.path, "--out", out, "--public-key-file", keyFile.path, "--init"), null) { dir, task, seq ->
      built = listOf(dir.path, task, seq.toString())
      0
    }
    assertEquals(0, ok)
    assertEquals(listOf(appDir.absolutePath, ":compileDevelopmentExecutableKotlinJsZipline", "1"), built)
    val e = Json.parseToJsonElement(File(out, "bundles/index.json").readText()).jsonObject["entries"]!!.jsonArray
    assertEquals(listOf("host-sql@1"), e[0].jsonObject["capabilities"]!!.jsonArray.map { it.jsonPrimitive.content })

    assertEquals(3, KeliverPublish.run(listOf(appDir.path, "--out", out, "--public-key-file", keyFile.path), null) { _, _, _ -> 1 })
    assertEquals(1, File(out, "bundles").list()!!.count { it.startsWith("v") })
    // The key from the environment, and a key that is not this app's.
    // --skip-build with the output still signed for sequence 1: the index is at 2 now.
    assertEquals(4, KeliverPublish.run(listOf(appDir.path, "--out", out, "--skip-build"), app.publicHex) { _, _, _ -> error("built") })
    File(appDir, "build/zipline/Development").deleteRecursively()
    output("cli2", seq = 2).copyRecursively(File(appDir, "build/zipline/Development"))
    // An output signed for the right sequence, checked against another app's key: only the key can refuse it.
    assertEquals(4, KeliverPublish.run(listOf(appDir.path, "--out", out, "--skip-build"), key().publicHex) { _, _, _ -> error("built") })
    assertEquals(0, KeliverPublish.run(listOf(appDir.path, "--out", out, "--skip-build"), app.publicHex) { _, _, _ -> error("built") })
    // A build is asked for the next sequence, 3.
    var asked = 0L
    assertEquals(
      0,
      KeliverPublish.run(listOf(appDir.path, "--out", out, "--public-key-file", keyFile.path), null) { _, _, seq ->
        asked = seq
        File(appDir, "build/zipline/Development").deleteRecursively()
        output("cli3", seq = seq).copyRecursively(File(appDir, "build/zipline/Development"))
        0
      },
    )
    assertEquals(3L, asked)
    assertEquals(3, File(out, "bundles").list()!!.count { it.startsWith("v") })
    // Usage.
    assertEquals(2, KeliverPublish.run(listOf(appDir.path, "--public-key-file", keyFile.path), null) { _, _, _ -> 0 })
    assertEquals(2, KeliverPublish.run(listOf(appDir.path, "--out", out), null) { _, _, _ -> 0 })
    assertEquals(2, KeliverPublish.run(listOf(appDir.path, "--out", out, "--bogus"), app.publicHex) { _, _, _ -> 0 })
    assertEquals(2, KeliverPublish.run(listOf(appDir.path, "--out", "", "--skip-build"), app.publicHex) { _, _, _ -> 0 })
    assertEquals(2, KeliverPublish.run(listOf(appDir.path, "--out", out, "--public-key-file", ""), null) { _, _, _ -> 0 })
  }

  // --- W4.3: --republish (rollback as a new sequence) --------------------------

  /**
   * What the signing block's keliverResign does: the sequence into the copy's metadata, signed
   * again by [by]. [edit] stands for a re-sign that changes more than it may.
   */
  private fun resign(by: Key = app, signFor: Long? = null, edit: (JsonObject) -> JsonObject = { it }): (File, Long, List<String>) -> Int =
    { dir, seq, channels ->
      val f = File(dir, "manifest.zipline.json")
      val m = Json.parseToJsonElement(f.readText()).jsonObject
      val before = m["metadata"]?.jsonObject ?: JsonObject(emptyMap())
      val metadata = before + (SEQUENCE_METADATA_KEY to JsonPrimitive((signFor ?: seq).toString())) +
        (CHANNEL_METADATA_KEY to JsonPrimitive(channels.joinToString(",")))
      val next = edit(JsonObject(m + ("metadata" to JsonObject(metadata))))
      f.writeText(by.signer.sign(ZiplineManifest.decodeJson(next.toString())).encodeJson())
      0
    }

  private fun twoPublished() {
    publishStatic(output("one", title = "Depot"), site, app.publicHex, capabilities = listOf("host-sql@1"), init = true)
    publishStatic(output("two", title = "Warehouse", seq = 2), site, app.publicHex, capabilities = listOf("host-sql@1", "host-http@1"))
  }

  @Test
  fun aRepublishIsTheOlderCodeAtTheNextSequence() {
    twoPublished()
    var scratch: File? = null
    val p = republishStatic(site, 1, 1, app.publicHex, now = Instant.parse("2026-10-09T08:00:00Z")) { dir, seq, channels ->
      scratch = dir
      assertEquals(3L to listOf("stable"), seq to channels)
      resign()(dir, seq, channels)
    }
    assertEquals(3 to 3L, p.version to p.sequence)
    for (m in listOf("lib.zipline", "main.zipline")) {
      assertContentEquals(File(bundles, "v1/$m").readBytes(), File(bundles, "v3/$m").readBytes(), m)
    }
    val manifest = File(bundles, "v3/manifest.zipline.json").readText()
    assertEquals("3", signedSequenceText(manifest))
    assertNull(publishedSignatureProblem(manifest, app.publicHex))
    assertNull(republishProblem(File(bundles, "v1/manifest.zipline.json").readText(), manifest))
    val e = entries().last()
    assertEquals(1, e["republishOf"]!!.jsonPrimitive.int)
    assertEquals("stable", e["channel"]!!.jsonPrimitive.content)
    assertEquals(listOf("host-sql@1"), e["capabilities"]!!.jsonArray.map { it.jsonPrimitive.content }) // v1's, not v2's
    assertEquals(1, e["widgetVersion"]!!.jsonPrimitive.int)
    assertEquals(sha256Hex(manifest.encodeToByteArray()), e["manifestSha256"]!!.jsonPrimitive.content)
    assertEquals("2026-10-09T08:00:00Z", e["createdAt"]!!.jsonPrimitive.content)
    assertFalse(scratch!!.exists(), "the scratch copy was left behind")
    assertEquals(setOf(".publish.lock", "index.json", "v1", "v2", "v3"), bundles.list()!!.toSet())
    // A host that has run v2 picks it: it is the newest entry, and above its floor.
    val pick = pickFromIndex(File(bundles, INDEX_FILE).readText(), listOf("host-sql@1", "host-http@1")).getOrThrow()
    assertEquals(3L to "v3/manifest.zipline.json", pick.sequence to pick.manifestPath)
    assertNull(hosttemplate.rollbackProblem(hosttemplate.manifestSequence(manifest), 2))
  }

  @Test
  fun aRepublishKeepsTheOriginalsChannelUnlessGivenOne() {
    publishStatic(output("one"), site, app.publicHex, channel = "beta", init = true)
    assertEquals("beta", republishStatic(site, 1, 1, app.publicHex, resign = resign()).entry["channel"]!!.jsonPrimitive.content)
    assertEquals("stable", republishStatic(site, 1, 1, app.publicHex, channel = "stable", resign = resign()).entry["channel"]!!.jsonPrimitive.content)
    assertEquals(listOf(1L, 2L, 3L), entries().map { it["sequence"]!!.jsonPrimitive.content.toLong() })
  }

  @Test
  fun aRepublishIsRefusedBeforeSigningWhenTheSourceIsNotAPublishedBundle() {
    val neverCalled: (File, Long, List<String>) -> Int = { _, _, _ -> error("re-signed") }
    assertRefusedAndNothingWritten("index.json to republish from") { republishStatic(site, 1, 1, app.publicHex, resign = neverCalled) }
    twoPublished()
    assertRefusedAndNothingWritten("no entry for v9") { republishStatic(site, 9, 9, app.publicHex, resign = neverCalled) }
    output("leftover").copyRecursively(File(bundles, "v7")) // a publish that did not finish
    assertRefusedAndNothingWritten("no entry for v7") { republishStatic(site, 7, 7, app.publicHex, resign = neverCalled) }
    // Checked against another app's key.
    assertRefusedAndNothingWritten("does not verify") { republishStatic(site, 1, 1, key().publicHex, resign = neverCalled) }
    assertTrue(assertFailsWith<PublishRefused> { republishStatic(site, 1, 1, key().publicHex, resign = neverCalled) }.aboutSigning)
    assertRefusedAndNothingWritten("channel 'Beta'") { republishStatic(site, 1, 1, app.publicHex, channel = "Beta", resign = neverCalled) }
    // A v1 directory that is not what the index names.
    val m = File(bundles, "v1/manifest.zipline.json")
    val good = m.readText()
    m.writeText(good + "\n")
    assertRefusedAndNothingWritten("is not the manifest the index entry for v1 names") { republishStatic(site, 1, 1, app.publicHex, resign = neverCalled) }
    m.writeText(good)
    // A module that is not the signed one.
    File(bundles, "v1/lib.zipline").appendText("x")
    assertRefusedAndNothingWritten("signed manifest says") { republishStatic(site, 1, 1, app.publicHex, resign = neverCalled) }
  }

  /** Rewrites v1's index entry with [change]: what a hand edit, or a later tool, may leave there. */
  private fun editFirstEntry(change: (JsonObject) -> JsonObject) {
    val i = index()
    val e = i["entries"]!!.jsonArray.map { it.jsonObject }
    File(bundles, INDEX_FILE).writeText(JsonObject(i + ("entries" to JsonArray(listOf(change(e[0])) + e.drop(1)))).toString())
  }

  @Test
  fun aRepublishKeepsTheOriginalsConstraints() {
    twoPublished()
    val gate = JsonObject(mapOf("minHostVersion" to JsonPrimitive(4)))
    editFirstEntry { JsonObject(it + ("constraints" to gate)) }
    // Hosts that skip the original (a constraint they don't know, or one they fail) skip the republish too.
    assertEquals(gate, republishStatic(site, 1, 1, app.publicHex, resign = resign()).entry["constraints"])
  }

  @Test
  fun aRepublishOfAnEntryHostsWouldReadDifferentlyIsRefused() {
    twoPublished()
    val neverCalled: (File, Long, List<String>) -> Int = { _, _, _ -> error("re-signed") }
    val good = File(bundles, INDEX_FILE).readText()
    for ((change, why) in listOf<Pair<(JsonObject) -> JsonObject, String>>(
      { e: JsonObject -> JsonObject(e - "capabilities") } to "has no capabilities list",
      { e: JsonObject -> JsonObject(e + ("capabilities" to JsonArray(listOf(kotlinx.serialization.json.JsonNull)))) } to "not a string",
      { e: JsonObject -> JsonObject(e - "widgetVersion") } to "no integer widgetVersion",
      { e: JsonObject -> JsonObject(e + ("channel" to JsonPrimitive(3))) } to "malformed channel",
      { e: JsonObject -> JsonObject(e + ("constraints" to JsonPrimitive("x"))) } to "constraints that are not an object",
    )) {
      editFirstEntry(change)
      assertRefusedAndNothingWritten(why) { republishStatic(site, 1, 1, app.publicHex, resign = neverCalled) }
      File(bundles, INDEX_FILE).writeText(good)
    }
  }

  @Test
  fun theScratchCopyIsDeletedWhateverHappens() {
    twoPublished()
    var scratch: File? = null
    assertFailsWith<BuildFailed> {
      republishStatic(site, 1, 1, app.publicHex) { dir, _, _ ->
        scratch = dir
        1
      }
    }
    assertFalse(scratch!!.exists())
    assertFailsWith<PublishRefused> {
      republishStatic(site, 1, 1, app.publicHex) { dir, seq, channels ->
        scratch = dir
        resign(signFor = 1)(dir, seq, channels)
      }
    }
    assertFalse(scratch!!.exists())
  }

  @Test
  fun aRepublishThatLosesTheRaceSaysToRunItAgain() {
    twoPublished()
    val e = assertFailsWith<PublishRefused> {
      republishStatic(site, 1, 1, app.publicHex) { dir, seq, channels ->
        publishStatic(output("early", seq = 3), site, app.publicHex) // another publish takes 3 meanwhile
        resign()(dir, seq, channels)
      }
    }
    assertTrue("Run the same --republish 1 command again" in e.message!!, e.message)
    assertEquals(listOf(1L, 2L, 3L), entries().map { it["sequence"]!!.jsonPrimitive.content.toLong() })
  }

  @Test
  fun aReSignThatChangesMoreThanTheSequenceOrSignsAnotherIsRefused() {
    twoPublished()
    assertRefusedAndNothingWritten("modules differs") {
      republishStatic(site, 1, 1, app.publicHex, resign = resign { JsonObject(it + ("modules" to JsonObject(it["modules"]!!.jsonObject - "./lib.js"))) })
    }
    assertRefusedAndNothingWritten("mainFunction differs") {
      republishStatic(site, 1, 1, app.publicHex, resign = resign { JsonObject(it + ("mainFunction" to JsonPrimitive("other.main"))) })
    }
    assertRefusedAndNothingWritten("metadata differs") {
      republishStatic(site, 1, 1, app.publicHex, resign = resign { JsonObject(it + ("metadata" to JsonObject(it["metadata"]!!.jsonObject + ("extra" to JsonPrimitive("1"))))) })
    }
    assertRefusedAndNothingWritten("signed for sequence 1, but this publish is sequence 3") {
      republishStatic(site, 1, 1, app.publicHex, resign = resign(signFor = 1))
    }
    assertRefusedAndNothingWritten("does not verify") { republishStatic(site, 1, 1, app.publicHex, resign = resign(by = key())) }
    val before = snapshot()
    assertEquals(7, assertFailsWith<BuildFailed> { republishStatic(site, 1, 1, app.publicHex) { _, _, _ -> 7 } }.exitCode)
    assertEquals(before, snapshot())
  }

  @Test
  fun theCliRepublishes() {
    val appDir = File(tmp, "rapp").apply { mkdirs() }
    File(appDir, "keliver.portal.json").writeText(
      """{"screensDir":"src/jsMain/kotlin/screens","publishTask":":compileDevelopmentExecutableKotlinJsZipline","publishOutput":"build/zipline/Development"}""",
    )
    twoPublished()
    val noBuild: (File, String, Long) -> Int = { _, _, _ -> error("built") }
    val noResign: (File, File, Long) -> Int = { _, _, _ -> error("re-signed") }
    fun run(vararg a: String, resign: (File, File, Long) -> Int = noResign) =
      KeliverPublish.run(listOf(appDir.path, "--out", site.path) + a, app.publicHex, resign, build = noBuild)
    // Usage.
    for (bad in listOf(
      listOf("--republish"),
      listOf("--republish", "x"),
      listOf("--republish", "0"),
      listOf("--republish", "1", "--init"),
      listOf("--republish", "1", "--skip-build"),
      listOf("--republish", "1", "--expect-sequence"),
      listOf("--republish", "1", "--expect-sequence", "0"),
      listOf("--expect-sequence", "1"),
    )) {
      assertEquals(2, run(*bad.toTypedArray()), bad.toString())
    }
    assertEquals(4, run("--republish", "9"))
    assertEquals(3, run("--republish", "1", "--expect-sequence", "1") { _, _, _ -> 1 })
    var asked: Triple<File, File, Long>? = null
    assertEquals(
      0,
      run("--republish", "v1", "--expect-sequence", "1") { repo, dir, seq ->
        asked = Triple(repo, dir, seq)
        resign()(dir, seq, listOf("stable"))
      },
    )
    assertEquals(appDir.absoluteFile, asked!!.first)
    assertEquals(3L, asked!!.third)
    assertEquals(listOf(1L, 2L, 3L), entries().map { it["sequence"]!!.jsonPrimitive.content.toLong() })
    assertEquals(1, entries().last()["republishOf"]!!.jsonPrimitive.int)
  }

  // --- W4.4: channels and promotion ---------------------------------------------

  @Test
  fun aPromotionOffersTheSameBundleOnAnotherChannel() {
    publishStatic(output("one"), site, app.publicHex, capabilities = listOf("host-sql@1"), init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, channel = "beta", capabilities = listOf("host-sql@1"))
    val idx = { File(bundles, INDEX_FILE).readText() }
    assertEquals(1L, pickFromIndex(idx(), listOf("host-sql@1")).getOrThrow().sequence) // stable hosts: not yet
    assertEquals(2L, pickFromIndex(idx(), listOf("host-sql@1"), channel = "beta").getOrThrow().sequence)
    val before = File(bundles, "v2").walkTopDown().map { it.relativeTo(bundles).path to it.isFile }.toList()
    val p = promoteStatic(site, 2, "stable", app.publicHex, now = Instant.parse("2026-10-09T09:00:00Z"))
    assertEquals(Triple(2L, 2, "beta"), Triple(p.sequence, p.version, p.from))
    val (beta, stable) = entries().filter { it["sequence"]!!.jsonPrimitive.content == "2" }
    assertEquals("stable", stable["channel"]!!.jsonPrimitive.content)
    assertEquals("beta", stable["promotedFrom"]!!.jsonPrimitive.content)
    assertEquals("2026-10-09T09:00:00Z", stable["createdAt"]!!.jsonPrimitive.content)
    for (k in listOf("version", "manifest", "manifestSha256", "capabilities", "widgetVersion")) assertEquals(beta[k], stable[k], k)
    assertEquals(before, File(bundles, "v2").walkTopDown().map { it.relativeTo(bundles).path to it.isFile }.toList()) // no new v<N>/
    assertEquals(setOf(".publish.lock", "index.json", "v1", "v2"), bundles.list()!!.toSet())
    assertEquals(2L, pickFromIndex(idx(), listOf("host-sql@1")).getOrThrow().sequence) // stable hosts now take it
    // The index stays readable, and the next publish continues after it.
    assertEquals(3L, publishStatic(output("three", seq = 3), site, app.publicHex).sequence)
  }

  @Test
  fun aPromotionKeepsTheConstraintsSoAGateNeverFallsAway() {
    publishStatic(output("one"), site, app.publicHex, channel = "beta", init = true)
    val gate = JsonObject(mapOf("minHostVersion" to JsonPrimitive(4)))
    editFirstEntry { JsonObject(it + ("constraints" to gate)) }
    assertEquals(gate, promoteStatic(site, 1, "stable", app.publicHex).entry["constraints"])
  }

  @Test
  fun aPromotionIsRefusedWithNothingWritten() {
    assertRefusedAndNothingWritten("index.json to promote in") { promoteStatic(site, 1, "stable", app.publicHex) }
    publishStatic(output("one"), site, app.publicHex, init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, channel = "beta")
    publishStatic(output("three", seq = 3), site, app.publicHex)
    assertRefusedAndNothingWritten("no entry at sequence 9") { promoteStatic(site, 9, "stable", app.publicHex) }
    assertRefusedAndNothingWritten("already on channel stable") { promoteStatic(site, 3, "stable", app.publicHex) }
    assertRefusedAndNothingWritten("hosts on channel stable already take sequence 3, above 2") { promoteStatic(site, 2, "stable", app.publicHex) }
    assertRefusedAndNothingWritten("channel 'Stable'") { promoteStatic(site, 2, "Stable", app.publicHex) }
    assertRefusedAndNothingWritten("does not verify") { promoteStatic(site, 3, "canary", key().publicHex) }
    val m = File(bundles, "v3/manifest.zipline.json")
    m.appendText("\n")
    assertRefusedAndNothingWritten("is not the manifest the entry at sequence 3 names") { promoteStatic(site, 3, "canary", app.publicHex) }
    m.writeText(m.readText().trimEnd('\n'))
    // An entry hosts would read differently (the W4.3 lesson applies to promotion too).
    val i = index()
    val e = i["entries"]!!.jsonArray.map { it.jsonObject }
    File(bundles, INDEX_FILE).writeText(JsonObject(i + ("entries" to JsonArray(e.take(2) + JsonObject(e[2] - "capabilities")))).toString())
    assertRefusedAndNothingWritten("has no capabilities list") { promoteStatic(site, 3, "canary", app.publicHex) }
  }

  @Test
  fun theIndexAllowsOneSequenceOnSeveralChannelsButNothingLooser() {
    bundles.mkdirs()
    fun e(seq: Int, v: Int, ch: String) = """{"sequence":$seq,"version":$v,"channel":"$ch"}"""
    File(bundles, INDEX_FILE).writeText("""{"format":1,"entries":[${e(1, 1, "beta")},${e(1, 1, "stable")}]}""")
    output("one").copyRecursively(File(bundles, "v1"))
    assertEquals(2L, nextSequence(readIndex(bundles), bundles, app.publicHex))
    for ((bad, why) in listOf(
      "${e(1, 1, "beta")},${e(1, 1, "beta")}" to "two entries with sequence 1 on channel beta",
      "${e(1, 1, "beta")},${e(1, 2, "stable")}" to "sequence 1 for both v1 and v2",
      "${e(1, 1, "beta")},${e(2, 1, "stable")}" to "two entries for v1, at sequences 1 and 2",
    )) {
      File(bundles, INDEX_FILE).writeText("""{"format":1,"entries":[$bad]}""")
      val ex = assertFailsWith<PublishRefused> { readIndex(bundles) }
      assertTrue(why in ex.message!!, ex.message)
    }
  }

  @Test
  fun theCliPromotes() {
    val appDir = File(tmp, "papp").apply { mkdirs() }
    File(appDir, "keliver.portal.json").writeText(
      """{"screensDir":"src/jsMain/kotlin/screens","publishTask":":compileDevelopmentExecutableKotlinJsZipline","publishOutput":"build/zipline/Development"}""",
    )
    publishStatic(output("one"), site, app.publicHex, init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, channel = "beta")
    fun run(vararg a: String) = KeliverPublish.run(
      listOf(appDir.path, "--out", site.path) + a,
      app.publicHex,
      { _, _, _ -> error("re-signed") },
      build = { _, _, _ -> error("built") },
    )
    for (bad in listOf(
      listOf("--promote", "2"),
      listOf("--promote", "x", "--channel", "stable"),
      listOf("--promote", "2", "--channel", "stable", "--init"),
      listOf("--promote", "2", "--channel", "stable", "--skip-build"),
      listOf("--promote", "2", "--channel", "stable", "--republish", "1"),
    )) {
      assertEquals(2, run(*bad.toTypedArray()), bad.toString())
    }
    assertEquals(4, run("--promote", "7", "--channel", "stable"))
    assertEquals(0, run("--promote", "2", "--channel", "stable"))
    assertEquals(listOf("stable", "beta", "stable"), entries().map { it["channel"]!!.jsonPrimitive.content })
  }

  @Test
  fun aHigherEntryThatSomeHostsSkipDoesNotBlockAPromotion() {
    publishStatic(output("one"), site, app.publicHex, capabilities = listOf("host-sql@1"), init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, channel = "beta", capabilities = listOf("host-sql@1"))
    // Stable's newest needs HostHttp: hosts without it are still on 1, and 2 (beta) is their fix.
    publishStatic(output("three", seq = 3), site, app.publicHex, capabilities = listOf("host-sql@1", "host-http@1"))
    assertEquals("stable", promoteStatic(site, 2, "stable", app.publicHex).entry["channel"]!!.jsonPrimitive.content)
    assertEquals(2L, pickFromIndex(File(bundles, INDEX_FILE).readText(), listOf("host-sql@1")).getOrThrow().sequence)
    assertEquals(3L, pickFromIndex(File(bundles, INDEX_FILE).readText(), listOf("host-sql@1", "host-http@1")).getOrThrow().sequence)
    // To beta, a higher STABLE entry counts too: beta hosts take stable.
    publishStatic(output("four", seq = 4), site, app.publicHex, capabilities = listOf("host-sql@1"))
    publishStatic(output("five", seq = 5), site, app.publicHex, channel = "canary", capabilities = listOf("host-sql@1"))
    assertRefusedAndNothingWritten("hosts on channel beta already take sequence 4") { promoteStatic(site, 3, "beta", app.publicHex) }
  }

  @Test
  fun aRepublishOfAPromotedVersionNamesTheChannel() {
    publishStatic(output("one"), site, app.publicHex, channel = "beta", init = true)
    promoteStatic(site, 1, "stable", app.publicHex)
    assertRefusedAndNothingWritten("is on channels beta, stable") {
      republishStatic(site, 1, 1, app.publicHex) { _, _, _ -> error("re-signed") }
    }
    assertEquals("stable", republishStatic(site, 1, 1, app.publicHex, channel = "stable", resign = resign()).entry["channel"]!!.jsonPrimitive.content)
  }

  @Test
  fun theIndexRefusesAMalformedChannelAndOneSequenceWithTwoManifests() {
    bundles.mkdirs()
    for ((bad, why) in listOf(
      """{"sequence":1,"version":1,"channel":null}""" to "malformed channel",
      """{"sequence":1,"version":1,"channel":"Beta"}""" to "malformed channel",
      """{"sequence":1,"version":1,"channel":"beta","manifestSha256":"aa"},{"sequence":1,"version":1,"channel":"stable","manifestSha256":"bb"}""" to
        "naming different manifests",
    )) {
      File(bundles, INDEX_FILE).writeText("""{"format":1,"entries":[$bad]}""")
      val ex = assertFailsWith<PublishRefused> { readIndex(bundles) }
      assertTrue(why in ex.message!!, ex.message)
    }
  }

  // --- W4.5: rollout and host-version gates ----------------------------------

  @Test
  fun aPublishCarriesTheConstraintsItIsGiven() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    val p = publishStatic(output("two", seq = 2), site, app.publicHex, constraints = Constraints(rollout = 10, minHostVersion = 3))
    assertEquals(JsonObject(mapOf("rollout" to JsonPrimitive(10), "minHostVersion" to JsonPrimitive(3))), p.entry["constraints"])
    assertFalse("constraints" in entries()[0])
    for ((c, why) in listOf(Constraints(rollout = 101) to "0 to 100", Constraints(minHostVersion = 5, maxHostVersion = 4) to "no host could take it")) {
      assertRefusedAndNothingWritten(why) { publishStatic(output("x", seq = 3), site, app.publicHex, constraints = c) }
    }
  }

  @Test
  fun aRepublishOrPromotionSetsConstraintsOnTopOfTheCopiedOnes() {
    publishStatic(output("one"), site, app.publicHex, channel = "beta", init = true, constraints = Constraints(minHostVersion = 2))
    // Signed for both, so that the promotion below, which signs nothing, may offer it on stable.
    val r = republishStatic(site, 1, 1, app.publicHex, constraints = Constraints(rollout = 5), signedChannels = listOf("beta", "stable"), resign = resign())
    assertEquals(JsonObject(mapOf("minHostVersion" to JsonPrimitive(2), "rollout" to JsonPrimitive(5))), r.entry["constraints"])
    val p = promoteStatic(site, 2, "stable", app.publicHex, constraints = Constraints(rollout = 50))
    assertEquals(JsonObject(mapOf("minHostVersion" to JsonPrimitive(2), "rollout" to JsonPrimitive(50))), p.entry["constraints"])
    assertEquals(5, entries()[1]["constraints"]!!.jsonObject["rollout"]!!.jsonPrimitive.int) // beta's own entry unchanged
  }

  @Test
  fun aRolloutIsRaisedOrHaltedInTheIndexOnly() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, constraints = Constraints(rollout = 0, minHostVersion = 4))
    val manifests = File(bundles, "v2").listFiles()!!.associate { it.name to sha256Hex(it.readBytes()) }
    val r = setRolloutStatic(site, 2, 100)
    assertEquals(JsonPrimitive(0), r.from)
    assertEquals(JsonObject(mapOf("rollout" to JsonPrimitive(100), "minHostVersion" to JsonPrimitive(4))), entries()[1]["constraints"])
    assertEquals(manifests, File(bundles, "v2").listFiles()!!.associate { it.name to sha256Hex(it.readBytes()) })
    setRolloutStatic(site, 2, 0) // halted
    assertEquals(0, entries()[1]["constraints"]!!.jsonObject["rollout"]!!.jsonPrimitive.int)
    assertRefusedAndNothingWritten("no entry at sequence 9") { setRolloutStatic(site, 9, 10) }
    assertRefusedAndNothingWritten("0 to 100") { setRolloutStatic(site, 2, 101) }
    assertRefusedAndNothingWritten("not on channel beta") { setRolloutStatic(site, 2, 10, channel = "beta") }
    // An entry without constraints is live for hosts from before W4.5, which skip constrained ones.
    assertRefusedAndNothingWritten("has no constraints") { setRolloutStatic(site, 1, 25) }
  }

  @Test
  fun aRolloutOnAPromotedSequenceNamesTheChannelAndWarnsWhenStableStillAdmits() {
    publishStatic(output("one"), site, app.publicHex, channel = "beta", init = true, constraints = Constraints(rollout = 100))
    promoteStatic(site, 1, "stable", app.publicHex)
    assertRefusedAndNothingWritten("name one with --channel") { setRolloutStatic(site, 1, 10) }
    // Beta hosts take stable's entry too: halting beta alone changes nothing for them.
    val halted = setRolloutStatic(site, 1, 0, channel = "beta")
    assertTrue(halted.note!!.contains("also on stable at rollout 100%"), halted.note)
    assertNull(setRolloutStatic(site, 1, 0, channel = "stable").note)
    assertNull(setRolloutStatic(site, 1, 0, channel = "beta").note) // both halted now
  }

  @Test
  fun aRepublishOrPromotionNeverWidensAHostVersionGate() {
    publishStatic(output("one"), site, app.publicHex, channel = "beta", init = true, constraints = Constraints(minHostVersion = 50, maxHostVersion = 90))
    for (c in listOf(Constraints(minHostVersion = 1), Constraints(maxHostVersion = 999))) {
      assertRefusedAndNothingWritten("hosts") { promoteStatic(site, 1, "stable", app.publicHex, constraints = c) }
      assertRefusedAndNothingWritten("hosts") { republishStatic(site, 1, 1, app.publicHex, constraints = c) { _, _, _ -> error("re-signed") } }
    }
    // Narrowing is fine.
    val p = promoteStatic(site, 1, "stable", app.publicHex, constraints = Constraints(minHostVersion = 60))
    assertEquals(JsonObject(mapOf("minHostVersion" to JsonPrimitive(60), "maxHostVersion" to JsonPrimitive(90))), p.entry["constraints"])
  }

  @Test
  fun aRepublishDoesNotCopyTheRolloutANewSequenceDrawsNewBuckets() {
    publishStatic(output("one"), site, app.publicHex, init = true, constraints = Constraints(rollout = 10, minHostVersion = 2))
    publishStatic(output("two", seq = 2), site, app.publicHex)
    assertEquals(JsonObject(mapOf("minHostVersion" to JsonPrimitive(2))), republishStatic(site, 1, 1, app.publicHex, resign = resign()).entry["constraints"])
    assertEquals(5, republishStatic(site, 1, 1, app.publicHex, constraints = Constraints(rollout = 5), resign = resign()).entry["constraints"]!!.jsonObject["rollout"]!!.jsonPrimitive.int)
  }

  @Test
  fun theCliSetsConstraintsAndRollouts() {
    val appDir = File(tmp, "capp").apply { mkdirs() }
    File(appDir, "keliver.portal.json").writeText(
      """{"screensDir":"src/jsMain/kotlin/screens","publishTask":":compileDevelopmentExecutableKotlinJsZipline","publishOutput":"build/zipline/Development"}""",
    )
    publishStatic(output("one"), site, app.publicHex, init = true)
    publishStatic(output("two", seq = 2), site, app.publicHex, constraints = Constraints(rollout = 0))
    fun run(vararg a: String, key: String? = app.publicHex) = KeliverPublish.run(
      listOf(appDir.path, "--out", site.path) + a,
      key,
      { _, _, _ -> error("re-signed") },
      build = { _, _, _ -> error("built") },
    )
    for (bad in listOf(
      listOf("--rollout", "101"), listOf("--rollout", "x"), listOf("--min-host-version", "-1"),
      listOf("--min-host-version", "5", "--max-host-version", "4"), listOf("--set-rollout", "2"),
      listOf("--set-rollout", "2", "--rollout", "5", "--init"), listOf("--set-rollout", "2", "--rollout", "5", "--min-host-version", "1"),
      listOf("--set-rollout", "2", "--rollout", "5", "--skip-build"), listOf("--set-rollout", "2", "--rollout", "5", "--republish", "1"),
      listOf("--set-rollout", "2", "--rollout", "5", "--promote", "2", "--channel", "beta"),
    )) {
      assertEquals(2, run(*bad.toTypedArray()), bad.toString())
    }
    // --set-rollout needs no key at all.
    assertEquals(0, run("--set-rollout", "2", "--rollout", "20", key = null))
    assertEquals(20, entries()[1]["constraints"]!!.jsonObject["rollout"]!!.jsonPrimitive.int)
    assertEquals(4, run("--set-rollout", "9", "--rollout", "20", key = null))
    assertEquals(0, run("--promote", "2", "--channel", "beta", "--rollout", "100", "--max-host-version", "7"))
    assertEquals(JsonObject(mapOf("rollout" to JsonPrimitive(100), "maxHostVersion" to JsonPrimitive(7))), entries().last()["constraints"])
  }

  // --- The start policy override (docs/DEVICE_HOST.md, "Start policy") ---

  @Test
  fun theStartPolicyOverrideIsWrittenPerChannelAndHostsReadIt() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    val signed = File(bundles, "v1").listFiles()!!.associate { it.name to sha256Hex(it.readBytes()) }
    val entriesBefore = entries()
    val r = setStartPolicyStatic(site, "parallel")
    assertEquals(StaticStartPolicy("stable", null, "parallel"), r)
    assertEquals(JsonObject(mapOf("stable" to JsonPrimitive("parallel"))), index()[START_POLICY_KEY])
    setStartPolicyStatic(site, "cache-first", channel = "beta")
    // The hosts' own reader: each channel its own, else stable's; the pick is unchanged.
    val text = File(bundles, INDEX_FILE).readText()
    assertEquals("parallel", hosttemplate.indexStartPolicy(text, "stable"))
    assertEquals("cache-first", hosttemplate.indexStartPolicy(text, "beta"))
    assertEquals("parallel", hosttemplate.indexStartPolicy(text, "qa"))
    assertEquals(1, pickFromIndex(text, listOf("host-sql@1")).getOrThrow().sequence)
    // Only the top-level object changed: no entry, no signed file.
    assertEquals(entriesBefore, entries())
    assertEquals(signed, File(bundles, "v1").listFiles()!!.associate { it.name to sha256Hex(it.readBytes()) })
    // Later publishes keep it (they rewrite the index from what they read).
    publishStatic(output("two", seq = 2), site, app.publicHex)
    promoteStatic(site, 2, "beta", app.publicHex)
    assertEquals(
      JsonObject(mapOf("beta" to JsonPrimitive("cache-first"), "stable" to JsonPrimitive("parallel"))),
      index()[START_POLICY_KEY],
    )
    // Changed, then removed: back to the app's own setting.
    assertEquals(StaticStartPolicy("stable", "parallel", "network-first"), setStartPolicyStatic(site, "network-first"))
    assertEquals(StaticStartPolicy("beta", "cache-first", null), setStartPolicyStatic(site, null, channel = "beta"))
    setStartPolicyStatic(site, null)
    assertNull(index()[START_POLICY_KEY], "an empty override is no key at all")
    assertEquals(null, hosttemplate.indexStartPolicy(File(bundles, INDEX_FILE).readText(), "stable"))
  }

  @Test
  fun theStartPolicyOverrideRefusesWhatHostsCouldNotRead() {
    publishStatic(output("one"), site, app.publicHex, init = true)
    assertRefusedAndNothingWritten("not one of") { setStartPolicyStatic(site, "warp-speed") }
    assertRefusedAndNothingWritten("must match") { setStartPolicyStatic(site, "parallel", channel = "Beta!") }
    File(bundles, INDEX_FILE).writeText(File(bundles, INDEX_FILE).readText().replaceFirst("{", """{"startPolicy":"parallel","""))
    assertRefusedAndNothingWritten("not an object") { setStartPolicyStatic(site, "parallel") }
    assertRefusedAndNothingWritten("no ") { setStartPolicyStatic(File(tmp, "empty-site"), "parallel") }
  }

  @Test
  fun thePublisherKnowsExactlyTheHostsPolicies() {
    assertEquals(hosttemplate.KeliverStartPolicy.entries.map { it.wireName }, START_POLICIES)
    assertEquals(hosttemplate.START_POLICY_INDEX_KEY, START_POLICY_KEY)
  }

  @Test
  fun theCliSetsTheStartPolicy() {
    val appDir = File(tmp, "spapp").apply { mkdirs() }
    File(appDir, "keliver.portal.json").writeText(
      """{"screensDir":"src/jsMain/kotlin/screens","publishTask":":compileDevelopmentExecutableKotlinJsZipline","publishOutput":"build/zipline/Development"}""",
    )
    publishStatic(output("one"), site, app.publicHex, init = true)
    fun run(vararg a: String) = KeliverPublish.run(
      listOf(appDir.path, "--out", site.path) + a,
      null,
      { _, _, _ -> error("re-signed") },
      build = { _, _, _ -> error("built") },
    )
    for (bad in listOf(
      listOf("--set-start-policy"),
      listOf("--set-start-policy", "fast"),
      listOf("--set-start-policy", "parallel", "--rollout", "5"),
      listOf("--set-start-policy", "parallel", "--init"),
      listOf("--set-start-policy", "parallel", "--republish", "1"),
    )) {
      assertEquals(2, run(*bad.toTypedArray()), bad.toString())
    }
    // No key needed.
    assertEquals(0, run("--set-start-policy", "cache-first"))
    assertEquals(0, run("--set-start-policy", "parallel", "--channel", "beta"))
    assertEquals(JsonObject(mapOf("beta" to JsonPrimitive("parallel"), "stable" to JsonPrimitive("cache-first"))), index()[START_POLICY_KEY])
    assertEquals(0, run("--set-start-policy", "default"))
    assertEquals(JsonObject(mapOf("beta" to JsonPrimitive("parallel"))), index()[START_POLICY_KEY])
    assertEquals(4, run("--set-start-policy", "parallel", "--channel", "BAD"))
  }

  // --- B4: bridges, from the signed manifest into the entry's constraints ---

  private fun bridgesOf(e: JsonObject) = e["constraints"]?.jsonObject?.get("bridges")

  @Test
  fun aPublishCopiesTheSignedBridgesIntoTheEntrysConstraints() {
    val p = publishStatic(output("one", bridges = "ShopActions@2#cd5829702ffe49be,Other@1"), site, app.publicHex, init = true)
    assertEquals(
      Json.parseToJsonElement("""{"ShopActions":{"min":2,"shape":"cd5829702ffe49be"},"Other":{"min":1}}"""),
      bridgesOf(p.entry),
    )
    assertEquals(bridgesOf(p.entry), bridgesOf(entries().single()))
    // A host serving no bridges skips it; one serving them takes it.
    assertTrue(pickFromIndex(File(bundles, INDEX_FILE).readText(), emptyList()).isFailure)
    val served = mapOf("ShopActions" to HostBridge(2, "cd5829702ffe49be"), "Other" to HostBridge(3, null))
    val facts = HostFacts(installId = "", hostVersion = null, floor = 0, bridges = served)
    assertEquals(1L, pickFromIndex(File(bundles, INDEX_FILE).readText(), emptyList(), facts = facts).getOrThrow().sequence)
    // A bundle that needs none has no constraints at all.
    assertNull(publishStatic(output("two", seq = 2), site, app.publicHex).entry["constraints"])
  }

  @Test
  fun aMalformedBridgesValueRefusesThePublish() {
    for (bad in listOf("ShopActions", "ShopActions@0", "Shop Actions@1", "A@1,A@2", "A@1#short")) {
      val e = assertFailsWith<PublishRefused>(bad) { publishStatic(output("bad", bridges = bad), File(tmp, "site-$bad"), app.publicHex, init = true) }
      assertTrue(BRIDGES_METADATA_KEY in e.message!!, e.message)
    }
  }

  @Test
  fun theManifestNotTheCopiedEntryDecidesTheBridgesOnRepublishAndPromotion() {
    // v1 needs ShopActions@2, but its entry (written before B4, say) has no constraint.
    publishStatic(output("one", bridges = "ShopActions@2"), site, app.publicHex, init = true)
    val stripped = JsonObject(index() + ("entries" to JsonArray(entries().map { JsonObject(it - "constraints") })))
    File(bundles, INDEX_FILE).writeText(stripped.toString())
    assertNull(entries().single()["constraints"])
    val republished = republishStatic(site, 1, 1, app.publicHex, resign = resign()).entry
    assertEquals(Json.parseToJsonElement("""{"ShopActions":{"min":2}}"""), bridgesOf(republished))
    val promoted = promoteStatic(site, 1, "beta", app.publicHex).entry
    assertEquals(Json.parseToJsonElement("""{"ShopActions":{"min":2}}"""), bridgesOf(promoted))
  }

  @Test
  fun theRelaysIndexDerivesBridgesAndLeavesOutAMalformedValue() {
    val store = File(tmp, "store").apply { mkdirs() }
    for ((v, b) in listOf(1 to null, 2 to "ShopActions@2", 3 to "not a bridge list")) {
      output("relay$v", seq = v.toLong(), bridges = b).copyRecursively(File(store, "v$v"))
      File(store, "v$v/meta.json").writeText("""{"version":$v,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    }
    val e = Json.parseToJsonElement(relayIndexJson(store)).jsonObject["entries"]!!.jsonArray.map { it.jsonObject }
    assertEquals(listOf(1L, 2L), e.map { it["sequence"]!!.jsonPrimitive.content.toLong() })
    assertNull(e[0]["constraints"])
    assertEquals(Json.parseToJsonElement("""{"ShopActions":{"min":2}}"""), bridgesOf(e[1]))
    // A host without the bridge gets v1; one with it, v2.
    assertEquals(1L, pickFromIndex(relayIndexJson(store), emptyList()).getOrThrow().sequence)
    val facts = HostFacts(installId = "", hostVersion = null, floor = 0, bridges = mapOf("ShopActions" to HostBridge(2, null)))
    assertEquals(2L, pickFromIndex(relayIndexJson(store), emptyList(), facts = facts).getOrThrow().sequence)
  }

  @Test
  fun theLegacyLatestNeverAnswersWithABundleThatNeedsABridge() {
    val store = File(tmp, "legacy").apply { mkdirs() }
    for ((v, b) in listOf(1 to null, 2 to "ShopActions@1", 3 to "not a bridge list")) {
      output("legacy$v", seq = v.toLong(), bridges = b).copyRecursively(File(store, "v$v"))
      File(store, "v$v/meta.json").writeText("""{"version":$v,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    }
    assertEquals("v1", legacyLatest(store, 1, emptySet())?.name)
    // Without the bridged and malformed versions, the newest is still the answer.
    File(store, "v4").mkdirs()
    output("legacy4", seq = 4).copyRecursively(File(store, "v4"), overwrite = true)
    File(store, "v4/meta.json").writeText("""{"version":4,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    assertEquals("v4", legacyLatest(store, 1, emptySet())?.name)
    assertNull(legacyLatest(store, 0, emptySet()), "no bundle at widget version 0")
  }

  @Test
  fun aCopiedBridgesConstraintIsReplacedByTheManifestsAndOtherConstraintsAreKept() {
    publishStatic(output("one", bridges = "ShopActions@2"), site, app.publicHex, init = true)
    // An entry whose bridges were edited to something the manifest does not say.
    val edited = entries().map { e ->
      JsonObject(e + ("constraints" to Json.parseToJsonElement("""{"minHostVersion":3,"bridges":{"Wrong":{"min":9}}}""")))
    }
    File(bundles, INDEX_FILE).writeText(JsonObject(index() + ("entries" to JsonArray(edited))).toString())
    val promoted = promoteStatic(site, 1, "beta", app.publicHex, constraints = Constraints(rollout = 10)).entry
    assertEquals(
      Json.parseToJsonElement("""{"minHostVersion":3,"rollout":10,"bridges":{"ShopActions":{"min":2}}}"""),
      promoted["constraints"],
    )
    val rolled = setRolloutStatic(site, 1, 50, channel = "beta").entry
    assertEquals(Json.parseToJsonElement("""{"ShopActions":{"min":2}}"""), bridgesOf(rolled))
  }

  // --- MS4-23: the generated groups, from the signed manifest into the entry's constraints ---

  private fun composeOf(e: JsonObject) = e["constraints"]?.jsonObject?.get("compose")

  private fun composeFacts(levels: Map<String, Int>) = HostFacts(installId = "", hostVersion = null, floor = 0, compose = levels)

  @Test
  fun aPublishCopiesTheSignedComposeLevelsIntoTheEntrysConstraints() {
    val p = publishStatic(output("one", compose = "10@19,18@2,100@3,values@1"), site, app.publicHex, init = true)
    assertEquals(Json.parseToJsonElement("""{"10":19,"18":2,"100":3,"values":1}"""), composeOf(p.entry))
    assertEquals(composeOf(p.entry), composeOf(entries().single()))
    val indexText = File(bundles, INDEX_FILE).readText()
    // This checkout's templates render no generated group yet (MS4-32): the default facts skip it.
    assertTrue(pickFromIndex(indexText, emptyList()).isFailure)
    assertTrue(pickFromIndex(indexText, emptyList(), facts = composeFacts(mapOf("10" to 19, "100" to 3, "values" to 1))).isFailure, "no pickers group")
    assertEquals(1L, pickFromIndex(indexText, emptyList(), facts = composeFacts(mapOf("10" to 20, "18" to 2, "100" to 3, "values" to 1))).getOrThrow().sequence)
    // A legacy bundle (no keliver.compose) carries no compose constraint.
    assertNull(publishStatic(output("two", seq = 2), site, app.publicHex).entry["constraints"])
  }

  @Test
  fun aMalformedComposeValueRefusesThePublish() {
    for (bad in listOf("core@1", "10@0", "010@1", "10@1,10@2", "2001@1", "10", "10@1,")) {
      val e = assertFailsWith<PublishRefused>(bad) { publishStatic(output("bad", compose = bad), File(tmp, "site-c-$bad"), app.publicHex, init = true) }
      assertTrue(COMPOSE_METADATA_KEY in e.message!!, e.message)
    }
  }

  @Test
  fun theManifestNotTheCopiedEntryDecidesTheComposeLevelsOnRepublishAndPromotion() {
    publishStatic(output("one", compose = "10@19"), site, app.publicHex, init = true)
    // An entry edited to need less than its manifest says, as a careless hand edit would.
    val edited = entries().map { JsonObject(it + ("constraints" to Json.parseToJsonElement("""{"minHostVersion":3,"compose":{"10":1}}"""))) }
    File(bundles, INDEX_FILE).writeText(JsonObject(index() + ("entries" to JsonArray(edited))).toString())
    val republished = republishStatic(site, 1, 1, app.publicHex, resign = resign()).entry
    assertEquals(Json.parseToJsonElement("""{"10":19}"""), composeOf(republished))
    val promoted = promoteStatic(site, 1, "beta", app.publicHex).entry
    assertEquals(Json.parseToJsonElement("""{"minHostVersion":3,"compose":{"10":19}}"""), promoted["constraints"])
  }

  @Test
  fun theRelaysIndexDerivesComposeLevelsAndLeavesOutAMalformedValue() {
    val store = File(tmp, "store-compose").apply { mkdirs() }
    for ((v, c) in listOf(1 to null, 2 to "10@19", 3 to "not a level list")) {
      output("relayc$v", seq = v.toLong(), compose = c).copyRecursively(File(store, "v$v"))
      File(store, "v$v/meta.json").writeText("""{"version":$v,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    }
    val e = Json.parseToJsonElement(relayIndexJson(store)).jsonObject["entries"]!!.jsonArray.map { it.jsonObject }
    assertEquals(listOf(1L, 2L), e.map { it["sequence"]!!.jsonPrimitive.content.toLong() })
    assertNull(e[0]["constraints"])
    assertEquals(Json.parseToJsonElement("""{"10":19}"""), composeOf(e[1]))
    assertEquals(1L, pickFromIndex(relayIndexJson(store), emptyList()).getOrThrow().sequence)
    assertEquals(2L, pickFromIndex(relayIndexJson(store), emptyList(), facts = composeFacts(mapOf("10" to 19))).getOrThrow().sequence)
  }

  @Test
  fun theLegacyLatestNeverAnswersWithABundleThatNamesAGeneratedGroup() {
    val store = File(tmp, "legacy-compose").apply { mkdirs() }
    for ((v, c) in listOf(1 to null, 2 to "10@1", 3 to "not a level list")) {
      output("legacyc$v", seq = v.toLong(), compose = c).copyRecursively(File(store, "v$v"))
      File(store, "v$v/meta.json").writeText("""{"version":$v,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    }
    assertEquals("v1", legacyLatest(store, 1, emptySet())?.name)
  }

  @Test
  fun theLegacyLatestSkipsAVersionWithoutAManifest() {
    val store = File(tmp, "legacy-nomanifest").apply { mkdirs() }
    output("lm1", seq = 1).copyRecursively(File(store, "v1"))
    File(store, "v1/meta.json").writeText("""{"version":1,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    File(store, "v2").mkdirs()
    File(store, "v2/meta.json").writeText("""{"version":2,"widgetVersion":1,"capabilities":[],"createdAt":1759838400000}""")
    assertEquals("v1", legacyLatest(store, 1, emptySet())?.name)
  }
}
