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
package dev.keliver.gradle

import java.io.File
import java.util.zip.ZipFile

/**
 * MS4-23 (docs/COMPOSE_GENERATOR_DESIGN.md §33): the value of a bundle's signed `keliver.compose`, read from the
 * generated `ComposeApi` constants its JS compilation and dependencies carry. Each constant's `MANIFEST_ITEM` is
 * the string `keliver.compose[<key>@<level>]`, kept byte for byte in a klib's metadata and IR string tables.
 */
internal object ComposeManifest {
  const val METADATA_KEY = "keliver.compose"
  const val VALUES_KEY = "values"
  private const val ITEM_PREFIX = "keliver.compose["
  private val ITEM = Regex("""keliver\.compose\[(values|[1-9][0-9]{0,3})@([1-9][0-9]{0,8})]""")

  /** A klib's or jar's zip magic: a file of the classpath that starts with it is read entry by entry. */
  private val ZIP_MAGIC = byteArrayOf(0x50, 0x4b, 0x03, 0x04)

  class Malformed(message: String) : Exception(message)

  /**
   * The highest level of each key found in [files] (klib or jar files, klib directories, other files read as
   * bytes; a missing file is skipped). Throws [Malformed] for an item that does not parse or a tag above 2000.
   */
  fun scan(files: Iterable<File>): Map<String, Int> {
    val levels = sortedMapOf<String, Int>()
    fun read(bytes: ByteArray, where: String) {
      // ISO-8859-1 maps each byte to one char, so the regex sees the UTF-8 bytes of an ASCII item as they are.
      val text = String(bytes, Charsets.ISO_8859_1)
      var at = text.indexOf(ITEM_PREFIX)
      while (at >= 0) {
        val m = ITEM.find(text, at)?.takeIf { it.range.first == at }
          ?: throw Malformed("$where holds a malformed keliver.compose item: '${text.substring(at, minOf(text.length, at + 40)).filter { it in ' '..'~' }}'")
        val key = m.groupValues[1]
        if (key != VALUES_KEY && key.toInt() > 2000) throw Malformed("$where names dependency tag $key, above Redwood's 2000")
        val level = m.groupValues[2].toInt()
        levels[key] = maxOf(levels[key] ?: 0, level)
        at = text.indexOf(ITEM_PREFIX, m.range.last + 1)
      }
    }
    for (f in files) {
      when {
        f.isDirectory -> f.walkTopDown().filter { it.isFile }.forEach { read(it.readBytes(), it.path) }
        !f.isFile -> Unit
        isZip(f) -> ZipFile(f).use { zip ->
          for (e in zip.entries().asSequence().filter { !it.isDirectory }) read(zip.getInputStream(e).use { it.readBytes() }, "${f.path}!${e.name}")
        }
        else -> read(f.readBytes(), f.path)
      }
    }
    return levels
  }

  private fun isZip(f: File): Boolean = f.inputStream().use { s ->
    val head = ByteArray(4)
    s.read(head) == 4 && head.contentEquals(ZIP_MAGIC)
  }

  /**
   * The manifest value for [levels]: tags ascending, then `values`; empty when no group (a numeric key) is among
   * them, since the values lock alone needs nothing of a host.
   */
  fun format(levels: Map<String, Int>): String {
    val tags = levels.keys.filter { it != VALUES_KEY }.sortedBy { it.toInt() }
    if (tags.isEmpty()) return ""
    return (tags + listOfNotNull(VALUES_KEY.takeIf { it in levels })).joinToString(",") { "$it@${levels.getValue(it)}" }
  }

  private val MANIFEST_VALUE = Regex(""""keliver\.compose"\s*:\s*"([^"\\]*)"""")

  /** The `keliver.compose` a written manifest carries (its JSON text), or null when none. */
  fun manifestValue(manifestJson: String): String? = MANIFEST_VALUE.find(manifestJson)?.groupValues?.get(1)
}
