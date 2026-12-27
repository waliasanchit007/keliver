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
import app.cash.zipline.loader.ManifestVerifier
import hosttemplate.trustedSignatures
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.KeyPairGenerator
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.toByteString

/**
 * `keliver-publish --skip-build --sign`: a finished, unsigned output signed where no app code runs
 * (docs/KEY_ROTATION.md, "Signing outside the build"). What it signs is held to Zipline's own
 * ManifestVerifier, built as the host templates build it.
 */
class ManifestSigningTest {
  private val tmp = Files.createTempDirectory("manifest-signing").toFile()

  @AfterTest fun cleanUp() {
    tmp.deleteRecursively()
  }

  private class Key(val seedHex: String, val publicHex: String)

  private fun key(): Key {
    val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    fun raw32(encoded: ByteArray) = encoded.copyOfRange(encoded.size - 32, encoded.size).toByteString().hex()
    return Key(raw32(pair.private.encoded), raw32(pair.public.encoded))
  }

  private val first = key()
  private val next = key()
  private val app = File(tmp, "app").apply {
    File(this, "src/jsMain/kotlin/screens").mkdirs()
    File(this, "keliver.portal.json").writeText(
      """{"screensDir":"src/jsMain/kotlin/screens","publishTask":":compile","publishOutput":"build/zipline/Development"}""",
    )
  }
  private val output = File(app, "build/zipline/Development")
  private val site = File(tmp, "site")

  /** A `.zipline` file whose bytecode section says QuickJS bytecode [version]. */
  private fun ziplineFile(version: Int, content: String): ByteArray {
    val code = byteArrayOf(version.toByte()) + content.encodeToByteArray()
    return ByteBuffer.allocate(20 + code.size).put("ZIPLINE\u0000".encodeToByteArray()).putInt(1).putInt(1).putInt(code.size).put(code).array()
  }

  /** What a build without a key leaves: modules, and a manifest nothing signed. */
  private fun unsignedOutput(title: String, vararg bytecode: Int = intArrayOf(1, 1), metadata: String = "") {
    output.deleteRecursively()
    output.mkdirs()
    val modules = bytecode.withIndex().joinToString(",") { (i, version) ->
      val bytes = ziplineFile(version, "$title $i")
      File(output, "m$i.zipline").writeBytes(bytes)
      """"./m$i.js":{"url":"m$i.zipline","sha256":"${sha256Hex(bytes)}","dependsOnIds":[]}"""
    }
    File(output, "manifest.zipline.json").writeText(
      """{"unsigned":{"signatures":{},"freshAtEpochMs":null,"baseUrl":null},"modules":{$modules},""" +
        """"mainModuleId":"./m0.js","mainFunction":"zipline.ziplineMain"$metadata}""",
    )
  }

  private fun file(name: String, vararg lines: String) = File(tmp, name).apply { writeText(lines.joinToString("\n") + "\n") }

  private var log = ""

  /** Runs keliver-publish; its output (both streams) goes to [log]. */
  private fun publish(
    vararg extra: String,
    signingKeys: File? = file("signing.priv", first.seedHex),
    publicKeys: File = file("hosts.pub", first.publicHex),
    sign: Boolean = true,
    // As whoever looked at the output approved it; null leaves the option out.
    approved: String? = sha256Hex(File(output, "manifest.zipline.json").readBytes()),
  ): Int {
    val args = listOf(app.path, "--out", site.path, "--public-key-file", publicKeys.path) +
      (if (sign) listOf("--skip-build", "--sign") + (approved?.let { listOf("--approved-manifest", it) } ?: emptyList()) else emptyList()) + extra
    return run(args, signingKeys)
  }

  private fun run(args: List<String>, signingKeys: File? = null): Int {
    val bytes = ByteArrayOutputStream()
    val (out, err) = System.out to System.err
    val capture = PrintStream(bytes, true)
    System.setOut(capture)
    System.setErr(capture)
    try {
      return KeliverPublish.run(args, null, signingKeyFileEnv = signingKeys?.path) { _, _, _ -> error("a build ran") }
    } finally {
      System.setOut(out)
      System.setErr(err)
      log = bytes.toString(Charsets.UTF_8)
    }
  }

  private fun published(version: Int) = File(site, "bundles/v$version/manifest.zipline.json").readText()
  private fun metadata(version: Int) =
    Json.parseToJsonElement(published(version)).jsonObject["metadata"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }

  private fun hostAccepts(json: String, vararg keys: Key): Boolean {
    val verifier = ManifestVerifier.Builder().apply {
      trustedSignatures(keys.map { it.publicHex }).forEach { (name, hex) -> addEd25519(name, hex.decodeHex()) }
    }.build()
    return runCatching { verifier.verify(json.encodeToByteArray().toByteString(), ZiplineManifest.decodeJson(json)) }.isSuccess
  }

  private fun assertRefused(code: Int, vararg says: String) {
    assertTrue(code == 4 || code == 2, "exit $code: $log")
    for (text in says) assertTrue(text in log, "'$text' is not in: $log")
    assertFalse(File(site, "bundles/v1").exists(), "nothing may be published")
    for (k in listOf(first, next)) assertFalse(k.seedHex in log.lowercase(), "a private key was printed")
  }

  @Test
  fun aFinishedOutputIsSignedAndPublishedAndHostsTakeIt() {
    unsignedOutput("one", metadata = ""","metadata":{"keliver.requires":"bridges","app":"kept"}""")
    val before = File(output, "manifest.zipline.json").readText()
    assertEquals(0, publish("--init"), log)
    assertEquals(mapOf("keliver.requires" to "bridges,channel", "app" to "kept", "keliver.sequence" to "1", "keliver.channel" to "stable"), metadata(1))
    assertTrue(hostAccepts(published(1), first))
    assertFalse(hostAccepts(published(1), next))
    // The artifact is as the build left it; what is signed can be compared with the build's log.
    assertEquals(before, File(output, "manifest.zipline.json").readText())
    assertTrue(sha256Hex(before.encodeToByteArray()) in log, log)
    assertTrue(sha256Hex(File(output, "m0.zipline").readBytes()) in log, log)
    assertFalse(first.seedHex in log)

    unsignedOutput("two")
    assertEquals(0, publish("--channel", "beta", "--signed-channels", "beta,stable"), log)
    assertEquals(mapOf("keliver.sequence" to "2", "keliver.channel" to "beta,stable", "keliver.requires" to "channel"), metadata(2))
  }

  @Test
  fun aRotationsTwoKeysSignInTheSigningBlocksOrder() {
    unsignedOutput("one")
    val both = file("both.pub", first.publicHex, next.publicHex)
    assertEquals(0, publish("--init", signingKeys = file("two.priv", first.seedHex, next.seedHex), publicKeys = both), log)
    val names = Json.parseToJsonElement(published(1)).jsonObject["unsigned"]!!.jsonObject["signatures"]!!.jsonObject.keys.toList()
    assertEquals(listOf(keySignatureName(first.publicHex), keySignatureName(next.publicHex), PORTAL_SIGNING_KEY_NAME), names)
    assertTrue(hostAccepts(published(1), first) && hostAccepts(published(1), next) && hostAccepts(published(1), first, next))
  }

  @Test
  fun theEngineIsNamedFromTheBytecode() {
    unsignedOutput("one", 5, 5)
    assertEquals(0, publish("--init"), log)
    assertEquals("quickjs-2026", metadata(1)[ENGINE_METADATA_KEY])
    val entry = Json.parseToJsonElement(File(site, "bundles/index.json").readText()).jsonObject["entries"]!!.jsonArray.single().jsonObject
    assertEquals("quickjs-2026", entry["constraints"]!!.jsonObject["engine"]!!.jsonPrimitive.content)
  }

  @Test
  fun bytecodeOfTwoEnginesOrOfNoneIsRefused() {
    unsignedOutput("one", 1, 5)
    assertRefused(publish("--init"), "two engines")
    unsignedOutput("one", 9)
    assertRefused(publish("--init"), "bytecode version 9")
  }

  @Test
  fun anOutputThatAlreadyCarriesASignatureIsRefused() {
    unsignedOutput("one")
    val manifest = File(output, "manifest.zipline.json")
    manifest.writeText(manifest.readText().replace(""""signatures":{}""", """"signatures":{"portal-ed25519":"00"}"""))
    assertRefused(publish("--init"), "already signed")
  }

  @Test
  fun anOutputThatAlreadySaysWhatSignWritesIsRefused() {
    for (key in listOf("keliver.channel" to "\"beta\"", "keliver.sequence" to "\"7\"", "keliver.channel" to "null")) {
      unsignedOutput("one", metadata = ""","metadata":{"${key.first}":${key.second}}""")
      assertEquals(4, run(listOf(app.path, "--inspect")), log)
      assertTrue("already has ${key.first} " in log && "--approved-manifest " !in log, log)
      assertRefused(publish("--init"), "already has ${key.first} ")
    }
  }

  @Test
  fun onlyTheHostsKeysMaySign() {
    unsignedOutput("one")
    assertRefused(publish("--init", signingKeys = file("other.priv", next.seedHex)), "not in the public key file")
    assertRefused(publish("--init", signingKeys = null), "KELIVER_SIGNING_KEY_FILE")
    assertRefused(publish("--init", signingKeys = File(tmp, "absent")), "could not read the signing key file")
    assertRefused(publish("--init", signingKeys = file("short.priv", first.seedHex.dropLast(2))), "its content is not shown")
    assertRefused(publish("--init", signingKeys = file("same.priv", first.seedHex, first.seedHex)), "the same key twice")
  }

  @Test
  fun onlyTheModulesTheManifestNamesAreTakenFromTheArtifact() {
    unsignedOutput("one")
    File(output, "notes.txt").writeText("left by the build")
    assertEquals(0, publish("--init"), log)
    assertEquals(setOf("manifest.zipline.json", "m0.zipline", "m1.zipline"), File(site, "bundles/v1").list()!!.toSet())
  }

  @Test
  fun aModuleOutsideTheArtifactIsRefused() {
    val outside = file("outside.zipline", "x")
    unsignedOutput("one", 1)
    val manifest = File(output, "manifest.zipline.json")
    val good = manifest.readText()
    // A link, a path, and a module that is not the one the manifest names.
    File(output, "m0.zipline").delete()
    Files.createSymbolicLink(File(output, "m0.zipline").toPath(), outside.toPath())
    assertRefused(publish("--init"), "m0.zipline")
    manifest.writeText(good.replace("\"m0.zipline\"", "\"../m0.zipline\""))
    assertRefused(publish("--init"), "../m0.zipline")
    unsignedOutput("one", 1)
    File(output, "m0.zipline").appendText("changed")
    assertRefused(publish("--init"), "but the manifest says")
    assertEquals(4, run(listOf(app.path, "--inspect")), log)
  }

  /** What `--inspect` printed as the approval of what it showed. */
  private fun approval() = log.lines().single { it.startsWith("--approved-manifest ") }.removePrefix("--approved-manifest ")

  @Test
  fun inspectShowsWhatWillBeSignedWithoutAKey() {
    unsignedOutput("one", 5, 5, metadata = ""","metadata":{"keliver.requires":"bridges","keliver.bridges":"Shop@2","note":"a\n--approved-manifest 0\u001b[2K\u202e"}""")
    val manifest = File(output, "manifest.zipline.json")
    val before = manifest.readText()
    assertEquals(0, run(listOf(app.path, "--inspect")), log)
    assertEquals(sha256Hex(before.encodeToByteArray()), approval())
    for (line in listOf(
      "  ${sha256Hex(File(output, "m1.zipline").readBytes())}  \"m1.zipline\"",
      "  mainFunction  \"zipline.ziplineMain\"",
      "  mainModuleId  \"./m0.js\"",
      "  metadata keliver.requires  \"bridges\"",
      "  metadata keliver.bridges  \"Shop@2\"",
      "  metadata keliver.compose  none",
      "  metadata keliver.engine  none",
      // A value is one quoted line, whatever it holds.
      "  metadata note  \"a\\n--approved-manifest 0\\u001b[2K\\u202e\"",
      "  engine of the modules  quickjs-2026",
      "  --sign adds  keliver.sequence, keliver.channel, \"channel\" in keliver.requires, keliver.engine quickjs-2026",
    )) {
      assertTrue(line in log.lines(), "'$line' is not a line of: $log")
    }
    assertEquals(before, manifest.readText())
    assertFalse(site.exists())
    // The key's job prints the same before it publishes.
    val shown = log.lines().filter { it.startsWith("  ") }
    assertEquals(0, publish("--init", approved = approval()), log)
    assertTrue(log.lines().containsAll(shown), log)
    // What it said --sign adds is all that differs in the signed metadata.
    assertEquals(
      mapOf("keliver.sequence" to "1", "keliver.channel" to "stable", "keliver.requires" to "bridges,channel", "keliver.engine" to "quickjs-2026"),
      metadata(1) - setOf("keliver.bridges", "note"),
    )
  }

  @Test
  fun onlyTheApprovedManifestIsSigned() {
    unsignedOutput("one")
    assertEquals(0, run(listOf(app.path, "--inspect")), log)
    val approved = approval()
    unsignedOutput("two")
    assertRefused(publish("--init", approved = approved), "but $approved was approved")
    assertRefused(publish("--init", approved = null), "--sign needs --approved-manifest", "--inspect")
    assertRefused(publish("--init", approved = "$approved,$approved"), "names 2 manifest(s)")
    assertRefused(publish("--init", approved = "abc"), "--approved-manifest needs the sha256")
    unsignedOutput("one")
    assertEquals(0, publish("--init", approved = approved), log)
  }

  @Test
  fun signGoesWithSkipBuildAndNothingElse() {
    unsignedOutput("one")
    val hash = "0".repeat(64)
    for (args in listOf(
      listOf("--sign", "--approved-manifest", hash),
      listOf("--sign", "--republish", "1"),
      listOf("--sign", "--skip-build", "--set-rollout", "1", "--rollout", "5"),
      listOf("--sign", "--promote", "1", "--channel", "beta"),
      listOf("--skip-build", "--approved-manifest", hash),
      listOf("--inspect"),
    )) {
      assertEquals(2, publish(*args.toTypedArray(), sign = false), "$args: $log")
    }
    // Without --sign an unsigned output is refused, as before.
    assertRefused(publish("--init", "--skip-build", sign = false), "UNSIGNED")
  }
}
