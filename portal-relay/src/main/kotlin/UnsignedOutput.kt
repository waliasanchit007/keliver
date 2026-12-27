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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The output of a build without the key, as `keliver-publish --inspect` shows it to whoever approves
 * it and as `--sign` signs it: one reader for both, so what is approved is what is signed.
 */

/** A finished output, held in memory: its manifest's [sha256] and parsed [root], and each module's bytes by its url. */
internal class UnsignedOutput(val sha256: String, val root: JsonObject, val modules: Map<String, ByteArray>) {
  /** The engine the modules were compiled for, or null for [DEFAULT_ENGINE], which a manifest does not name. */
  val engine: String? = engineOf(modules.values)

  /** [engine], when the manifest does not name one itself: signing adds it. */
  val addedEngine: String? = engine.takeIf { ENGINE_METADATA_KEY !in (root["metadata"] as? JsonObject).orEmpty() }
}

/** Reads the output in [dir]; refused when it is signed already, or a module is missing or is not the one the manifest names. */
internal fun readUnsignedOutput(dir: File): UnsignedOutput {
  val manifestFile = fileInside(dir, "manifest.zipline.json") ?: throw PublishRefused("no manifest.zipline.json in $dir: did the build's output reach this job?")
  bundleSizeProblem(dir)?.let { throw PublishRefused(it) }
  val bytes = manifestFile.readBytes()
  val root = runCatching { Json.parseToJsonElement(bytes.decodeToString()) as JsonObject }.getOrElse { throw PublishRefused("$manifestFile is not a JSON object") }
  val unsigned = (root["unsigned"] as? JsonObject).orEmpty()
  if ((unsigned["signatures"] as? JsonObject).orEmpty().isNotEmpty()) {
    throw PublishRefused("$manifestFile is already signed. --sign signs the output of a build that has no key; publish a signed one with --skip-build alone")
  }
  // Shown, then replaced by --sign: whoever approves the output would approve another value than the one signed.
  (root["metadata"] as? JsonObject).orEmpty().keys.firstOrNull { it == SEQUENCE_METADATA_KEY || it == CHANNEL_METADATA_KEY }?.let {
    throw PublishRefused("$manifestFile already has $it in its metadata, which only signing writes. Take it out of the app's build (--channel and --signed-channels set the channels) and build again without the key")
  }
  signedAudience(bytes.decodeToString()).problem?.let { throw PublishRefused(it) }
  val modules = (root["modules"] as? JsonObject ?: throw PublishRefused("the manifest has no modules")).entries.associate { (id, m) ->
    fun field(name: String) = ((m as? JsonObject)?.get(name) as? JsonPrimitive)?.content ?: throw PublishRefused("module ${shown(id)} has no $name")
    val url = field("url")
    val file = url.takeIf { u -> !u.startsWith("/") && u.split('/').none { it == ".." } }?.let { fileInside(dir, it) }
      ?: throw PublishRefused("module ${shown(id)}: ${shown(url)} is not a file in $dir")
    val content = file.readBytes()
    if (sha256Hex(content) != field("sha256").lowercase()) {
      throw PublishRefused("module ${shown(id)}: ${shown(url)} has sha256 ${sha256Hex(content)}, but the manifest says ${shown(field("sha256"))}. Build again")
    }
    url to content
  }
  return UnsignedOutput(sha256Hex(bytes), root, modules)
}

/** What a person approves in this output, one line each: the hashes, then every field that will be signed. */
internal fun UnsignedOutput.lines(): List<String> =
  listOf("$sha256  manifest.zipline.json (as the build wrote it)") +
    modules.map { (url, bytes) -> "${sha256Hex(bytes)}  ${shown(url)}" } +
    signedFieldLines(root) +
    "engine of the modules  ${engine ?: DEFAULT_ENGINE}" +
    // What signOutput writes over the fields above.
    "--sign adds  $SEQUENCE_METADATA_KEY, $CHANNEL_METADATA_KEY, \"channel\" in $REQUIRES_METADATA_KEY${addedEngine?.let { ", $ENGINE_METADATA_KEY $it" }.orEmpty()}" +
    // Not signed, but published with the manifest.
    (root["unsigned"] as? JsonObject).orEmpty().filter { (k, v) -> k != "signatures" && v != JsonNull }.map { (k, v) -> "not signed: ${shown(k)}  ${shown(v)}" }

/**
 * Every field a signature on the manifest [root] covers, but its modules: a line each. What the
 * bundle asks of a host is always there, "none" included. Names and values are quoted, so none of
 * them can look like another line.
 */
internal fun signedFieldLines(root: JsonObject, except: Set<String> = emptySet()): List<String> {
  val metadata = (root["metadata"] as? JsonObject).orEmpty()
  val asked = listOf(APP_METADATA_KEY, REQUIRES_METADATA_KEY, BRIDGES_METADATA_KEY, COMPOSE_METADATA_KEY, ENGINE_METADATA_KEY)
  return (root - setOf("unsigned", "modules", "metadata")).map { (k, v) -> "${name(k)}  ${shown(v)}" } +
    (asked + (metadata.keys - asked.toSet()).sorted()).filter { it !in except }.map { "metadata ${name(it)}  ${metadata[it]?.let(::shown) ?: "none"}" }
}

private fun name(text: String) = if (Regex("[A-Za-z0-9._-]+").matches(text)) text else shown(text)

/** [text] as a JSON string of printable ASCII. */
internal fun shown(text: String): String = shown(JsonPrimitive(text))

internal fun shown(value: JsonElement): String =
  Json.encodeToString(JsonElement.serializer(), value).map { if (it in ' '..'~') "$it" else "\\u%04x".format(it.code) }.joinToString("")

private fun engineOf(modules: Collection<ByteArray>): String? {
  val versions = modules.mapNotNull(::ziplineBytecodeVersion).toSortedSet()
  if (versions.size > 1) throw PublishRefused("the modules hold QuickJS bytecode of versions $versions: compiled by two engines")
  val version = versions.firstOrNull() ?: return null
  val engine = ENGINE_BYTECODE_VERSIONS.entries.firstOrNull { it.value == version }?.key
    ?: throw PublishRefused("the modules hold QuickJS bytecode version $version, which no engine this tool publishes for compiles")
  return engine.takeIf { it != DEFAULT_ENGINE }
}
