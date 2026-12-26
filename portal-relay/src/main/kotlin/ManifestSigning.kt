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
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * `keliver-publish --skip-build --sign`: signs a finished output outside the build that made it, so
 * the job that holds the key runs neither the app's Gradle nor any of its code (docs/KEY_ROTATION.md,
 * "Signing outside the build"). It writes what the signing block (templates/publish/signing.gradle)
 * writes, in the same order. Every check of a publish then runs on the result.
 */

/** A private key of the signing key file, and the public key it belongs to. A key service would stand here. */
internal class SigningKey(private val key: PrivateKey, val publicKeyHex: String) {
  fun sign(payload: ByteArray): String = signHex(key, payload)
}

/** DER prefix that wraps a raw 32-byte Ed25519 private key as PKCS#8. */
private val ED25519_PKCS8_PREFIX = "302e020100300506032b657004220420".decodeHexBytes()

private fun String.decodeHexBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private fun signHex(key: PrivateKey, payload: ByteArray): String =
  Signature.getInstance("Ed25519").run {
    initSign(key)
    update(payload)
    sign()
  }.joinToString("") { "%02x".format(it) }

/**
 * The keys in [file], one per line, at most two (this app's key, then the next one during a
 * rotation). Each must be one [publicKeysText] lists: that is what the hosts trust. No message
 * repeats what the file holds.
 */
internal fun readSigningKeys(file: File, publicKeysText: String): List<SigningKey> {
  val public = parsePublicKeys(publicKeysText).getOrElse { throw PublishRefused(it.message ?: "this app's public key is not usable") }
  val lines = runCatching { file.readLines() }.getOrElse { throw PublishRefused("could not read the signing key file $file") }
    .map { it.trim().lowercase() }.filter { it.isNotEmpty() }
  if (lines.isEmpty() || !lines.all { Regex("[0-9a-f]{64}").matches(it) }) {
    throw PublishRefused("$file is not a 64-hex-digit Ed25519 private key on each line (its content is not shown)")
  }
  if (lines.size > 2) throw PublishRefused("$file holds ${lines.size} keys; at most two (this app's key, then the next one during a rotation)")
  if (lines.toSet().size != lines.size) throw PublishRefused("$file holds the same key twice")
  return lines.mapIndexed { i, seed ->
    val key = KeyFactory.getInstance("Ed25519").generatePrivate(PKCS8EncodedKeySpec(ED25519_PKCS8_PREFIX + seed.decodeHexBytes()))
    // The JDK derives no public key from a private one: the listed key that verifies its signature is its own.
    val probe = "keliver signing key".encodeToByteArray()
    val signature = signHex(key, probe)
    val publicHex = public.firstOrNull { verifies(probe, it, signature) }
      ?: throw PublishRefused("key ${i + 1} in $file is not in the public key file, so the hosts that file is for would refuse the bundle")
    SigningKey(key, publicHex)
  }
}

/** What [signOutput] signed: the [unsignedSha256] of the manifest the build wrote, and each module's sha256 by its url. */
internal class SignedOutput(val dir: File, val unsignedSha256: String, val modules: Map<String, String>)

/**
 * Copies the manifest in [output] and the modules it names into [into], and signs that copy with
 * [keys] for [sequence] and [channels]. [output] stays as it is, and nothing else in it is taken.
 */
internal fun signOutput(output: File, into: File, keys: List<SigningKey>, sequence: Long, channels: List<String>): SignedOutput {
  val manifestFile = fileInside(output, "manifest.zipline.json") ?: throw PublishRefused("no manifest.zipline.json in $output: did the build's output reach this job?")
  bundleSizeProblem(output)?.let { throw PublishRefused(it) }
  val bytes = manifestFile.readBytes()
  val root = runCatching { Json.parseToJsonElement(bytes.decodeToString()) as JsonObject }.getOrElse { throw PublishRefused("$manifestFile is not a JSON object") }
  val unsigned = (root["unsigned"] as? JsonObject).orEmpty()
  if ((unsigned["signatures"] as? JsonObject).orEmpty().isNotEmpty()) {
    throw PublishRefused("$manifestFile is already signed. --sign signs the output of a build that has no key; publish a signed one with --skip-build alone")
  }
  signedAudience(bytes.decodeToString()).problem?.let { throw PublishRefused(it) }

  into.mkdirs()
  val modules = (root["modules"] as? JsonObject ?: throw PublishRefused("the manifest has no modules")).entries.associate { (id, m) ->
    val url = ((m as? JsonObject)?.get("url") as? JsonPrimitive)?.content ?: throw PublishRefused("module $id has no url")
    val file = url.takeIf { u -> !u.startsWith("/") && u.split('/').none { it == ".." } }?.let { fileInside(output, it) }
      ?: throw PublishRefused("module $id: $url is not a file in $output")
    val copy = File(into, url).apply { parentFile.mkdirs() }
    copy.writeBytes(file.readBytes())
    url to sha256Hex(copy.readBytes())
  }

  val metadata = (root["metadata"] as? JsonObject).orEmpty()
  val requires = signedAudience(bytes.decodeToString()).requires + "channel"
  val added = mapOf(
    SEQUENCE_METADATA_KEY to sequence.toString(),
    CHANNEL_METADATA_KEY to channels.joinToString(","),
    REQUIRES_METADATA_KEY to requires.toSortedSet().joinToString(","),
  ) + listOfNotNull(engineOf(into, modules.keys)?.takeIf { ENGINE_METADATA_KEY !in metadata }?.let { ENGINE_METADATA_KEY to it })
  val signedPart = JsonObject(root - "unsigned" + ("metadata" to JsonObject(metadata + added.mapValues { JsonPrimitive(it.value) })))
  val payload = Json.encodeToString(JsonElement.serializer(), signedPart).encodeToByteArray()
  // Each key under its own name, then the first one again as portal-ed25519, last (PublishSignature.kt).
  val signatures = keys.associate { keySignatureName(it.publicKeyHex) to JsonPrimitive(it.sign(payload)) } +
    (PORTAL_SIGNING_KEY_NAME to JsonPrimitive(keys.first().sign(payload)))
  val signed = JsonObject(mapOf("unsigned" to JsonObject(unsigned + ("signatures" to JsonObject(signatures)))) + signedPart)
  File(into, "manifest.zipline.json").writeText(Json.encodeToString(JsonElement.serializer(), signed))
  return SignedOutput(into, sha256Hex(bytes), modules)
}

/** The engine the modules in [dir] were compiled for, or null for [DEFAULT_ENGINE], which a manifest does not name. */
private fun engineOf(dir: File, urls: Set<String>): String? {
  val versions = urls.mapNotNull { ziplineBytecodeVersion(File(dir, it).readBytes()) }.toSortedSet()
  if (versions.size > 1) throw PublishRefused("the modules hold QuickJS bytecode of versions $versions: compiled by two engines")
  val version = versions.firstOrNull() ?: return null
  val engine = ENGINE_BYTECODE_VERSIONS.entries.firstOrNull { it.value == version }?.key
    ?: throw PublishRefused("the modules hold QuickJS bytecode version $version, which no engine this tool publishes for compiles")
  return engine.takeIf { it != DEFAULT_ENGINE }
}
