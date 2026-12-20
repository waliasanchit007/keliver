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

  /** The key of core's hand-written extras' lock (design §33.2), carried by core's klib beside core's own key. */
  const val EXTRAS_KEY = "extras"
  private const val ITEM_PREFIX = "keliver.compose["
  private val ITEM = Regex("""keliver\.compose\[(values|extras|[1-9][0-9]{0,3})@([1-9][0-9]{0,8})]""")

  /** Whether [key] is a named lock's key (not a dependency tag). */
  private fun isNamedKey(key: String) = key == VALUES_KEY || key == EXTRAS_KEY

  /** A klib's or jar's zip magic: a file of the classpath that starts with it is read entry by entry. */
  private val ZIP_MAGIC = byteArrayOf(0x50, 0x4b, 0x03, 0x04)

  class Malformed(message: String) : Exception(message)

  /** A klib (file or directory) on the classpath, and the `unique_name` its manifest declares (null: none read). */
  class Klib(val path: String, val uniqueName: String?)

  /** One bridge a guest was built against (MS4-26): the contract's `NAME`, `VERSION` and `SHAPE`. */
  data class Bridge(val name: String, val version: Int, val shape: String)

  /**
   * What a scan found: the highest level of each key, every klib whose manifest was read, and the bridge contracts
   * (by name) whose `keliver.bridges[...]` item was found.
   */
  class Scanned(val levels: Map<String, Int>, val klibs: List<Klib>, val bridges: Map<String, Bridge> = emptyMap())

  const val BRIDGES_METADATA_KEY = "keliver.bridges"
  private const val BRIDGE_PREFIX = "keliver.bridges["
  private val BRIDGE_ITEM = Regex("""keliver\.bridges\[([A-Za-z_][A-Za-z0-9_.]*)@([1-9][0-9]{0,8})#([0-9a-f]{16})]""")

  /**
   * The `keliver.bridges` value for [bridges] (design BRIDGE_CODEGEN_DESIGN.md, B4): `name@min#shape` sorted by name,
   * joined by `,`; empty when the guest uses no bridge.
   */
  fun formatBridges(bridges: Map<String, Bridge>): String =
    bridges.values.sortedBy { it.name }.joinToString(",") { "${it.name}@${it.version}#${it.shape}" }

  /**
   * A generated group Keliver ships, known by its klib's `unique_name` (`<Gradle group>:<project name>`, with an
   * optional `-js` suffix). A klib of one of these on a guest's JS classpath MUST carry its `ComposeApi` item
   * ([key]: a dependency tag, `values` for the values lock, or `extras` for core's hand-written extras), or the
   * guest's bundle would go ungated. Core's klib is listed twice: it carries core's key and the extras key.
   */
  class KnownGroup(val artifact: String, val key: String, val label: String)

  val KNOWN_GROUPS = listOf(
    KnownGroup("keliver-compose-core-compose", "10", "core"),
    KnownGroup("keliver-compose-core-compose", EXTRAS_KEY, "core-extras (core's hand-written extras, ExtrasApi)"),
    KnownGroup("keliver-compose-coil-compose", "17", "coil"),
    KnownGroup("keliver-compose-material3-pickers-compose", "18", "material3-pickers"),
    KnownGroup("keliver-compose-material3-overlays-compose", "19", "material3-overlays"),
    KnownGroup("keliver-compose-calls", VALUES_KEY, "values lock (call records)"),
  )

  /** The key the app components' group has (design §27: the app's one group, tags from 100). */
  const val APP_COMPONENTS_KEY = "100"

  /** The known group [uniqueName] names (its first key: a group's own tag), or null. */
  fun knownGroup(uniqueName: String?): KnownGroup? = knownGroups(uniqueName).firstOrNull()

  /** Every key the klib [uniqueName] names must carry (core's: its tag and `extras`); empty for a klib Keliver does not ship. */
  fun knownGroups(uniqueName: String?): List<KnownGroup> {
    val artifact = uniqueName?.substringAfterLast(':')?.removeSuffix("-js") ?: return emptyList()
    return KNOWN_GROUPS.filter { it.artifact == artifact }
  }

  /** Whether [key] is one a `requiredKeys` entry may name: a dependency tag (1 to 2000), `extras` or `values`. */
  fun isValidKey(key: String): Boolean =
    isNamedKey(key) || (Regex("[1-9][0-9]{0,3}").matches(key) && key.toInt() <= 2000)

  /**
   * The messages of a cross-check (design §33, MS4-23 R3): one per known group klib in [scanned] whose key no item
   * was found for, and one per key of [requiredKeys] (the plugin's `requiredKeys` setting, which the app components
   * plugin's presence adds 100 to) that no item was found for. Empty when the guest uses neither. A missing item
   * would otherwise read as "not needed" and the bundle would carry no gate. An item counts from any klib of the
   * classpath, and the highest level wins: the check asks that the key was found, not where.
   */
  fun crossCheck(scanned: Scanned, requiredKeys: Set<String>): List<String> {
    val problems = mutableListOf<String>()
    for (klib in scanned.klibs) {
      for (group in knownGroups(klib.uniqueName)) {
        if (group.key in scanned.levels) continue
        problems += "the JS classpath holds ${klib.uniqueName} (${klib.path}), Keliver's ${group.label} group, but no " +
          "$ITEM_PREFIX${group.key}@<level>] item was found in it or in any other klib of the classpath. Without the " +
          "item this bundle would carry no gate for the group, and a host built without it would load the bundle. " +
          "Use a ${group.artifact} release that carries the group's ComposeApi (0.5.0 or later); if it does, the " +
          "klib is one this plugin cannot read (its strings.knt is not where the scan looks): report it."
      }
    }
    for (key in requiredKeys.sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }) {
      if (key in scanned.levels) continue
      val source = if (key == APP_COMPONENTS_KEY) {
        "the app components' group (design §27), which holds the app's ComposeApi: run generateKeliverAppComponents in " +
          "the module that applies dev.keliver.app-components, and make sure this module depends on the sibling module " +
          "that holds the generated guest group (its guestDir)"
      } else if (isNamedKey(key)) {
        "the module that carries the $key lock's constants (keliver-compose-core-compose for extras, keliver-compose-calls " +
          "for values): make sure this module depends on it"
      } else {
        "the generated group with dependency tag $key: make sure this module depends on the module that holds that " +
          "group's guest code (its ComposeApi)"
      }
      problems += "keliverComposeManifest { requiredKeys } names $key, but no $ITEM_PREFIX$key@<level>] item was found on " +
        "the JS classpath. The item should have come from $source. Without it this bundle would carry no gate for the " +
        "group. If the dependency is there, the klib is one this plugin cannot read: report it."
    }
    return problems
  }

  /** The highest level of each key found in [files]; see [inspect]. */
  fun scan(files: Iterable<File>): Map<String, Int> = inspect(files).levels

  /** A path inside a klib the scan reads: the IR string table, the linkdata, the manifest (a klib's top level). */
  private fun wanted(path: String): Boolean {
    val p = path.replace('\\', '/')
    return p.endsWith("ir/strings.knt") || p.startsWith("linkdata/") || "/linkdata/" in p
  }

  private fun isManifest(path: String): Boolean {
    val p = path.replace('\\', '/')
    return p == "manifest" || (p.endsWith("/manifest") && p.count { it == '/' } <= 1)
  }

  private fun uniqueNameOf(manifest: ByteArray): String? =
    java.util.Properties().apply { load(manifest.inputStream()) }.getProperty("unique_name")

  /**
   * The highest level of each key found in [files] (klib or jar files, klib directories, other files read as
   * bytes; a missing file is skipped), and the klibs seen with their `unique_name`s. Of a klib only
   * `ir/strings.knt`, `linkdata/` and the manifest are read. Throws [Malformed] for an item that does not parse or a
   * tag above 2000.
   */
  fun inspect(files: Iterable<File>): Scanned {
    val klibs = mutableListOf<Klib>()
    val levels = sortedMapOf<String, Int>()
    val bridges = sortedMapOf<String, Bridge>()
    fun readBridges(text: String, where: String) {
      var at = text.indexOf(BRIDGE_PREFIX)
      while (at >= 0) {
        val m = BRIDGE_ITEM.find(text, at)?.takeIf { it.range.first == at }
          ?: throw Malformed("$where holds a malformed keliver.bridges item: '${text.substring(at, minOf(text.length, at + 60)).filter { it in ' '..'~' }}'")
        val found = Bridge(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3])
        val have = bridges[found.name]
        when {
          have == null || found.version > have.version -> bridges[found.name] = found
          // Two contracts of one name and version that differ in shape: the guest was built against one of them,
          // and nothing here can say which. (A lower version is a stale copy of an older contract: the highest wins.)
          found.version == have.version && found.shape != have.shape ->
            throw Malformed("$where and an earlier klib hold two ${found.name}@${found.version} contracts of different shapes (${have.shape} and ${found.shape})")
        }
        at = text.indexOf(BRIDGE_PREFIX, m.range.last + 1)
      }
    }
    fun read(bytes: ByteArray, where: String) {
      // ISO-8859-1 maps each byte to one char, so the regex sees the UTF-8 bytes of an ASCII item as they are.
      val text = String(bytes, Charsets.ISO_8859_1)
      readBridges(text, where)
      var at = text.indexOf(ITEM_PREFIX)
      while (at >= 0) {
        val m = ITEM.find(text, at)?.takeIf { it.range.first == at }
          ?: throw Malformed("$where holds a malformed keliver.compose item: '${text.substring(at, minOf(text.length, at + 40)).filter { it in ' '..'~' }}'")
        val key = m.groupValues[1]
        if (!isNamedKey(key) && key.toInt() > 2000) throw Malformed("$where names dependency tag $key, above Redwood's 2000")
        val level = m.groupValues[2].toInt()
        levels[key] = maxOf(levels[key] ?: 0, level)
        at = text.indexOf(ITEM_PREFIX, m.range.last + 1)
      }
    }
    for (f in files) {
      when {
        f.isDirectory -> {
          var unique: String? = null
          var isKlib = false
          for (file in f.walkTopDown().filter { it.isFile }) {
            val rel = file.relativeTo(f).path
            if (isManifest(rel)) {
              isKlib = true
              unique = uniqueNameOf(file.readBytes())
            } else if (wanted(rel)) {
              read(file.readBytes(), file.path)
            }
          }
          if (isKlib) klibs += Klib(f.path, unique)
        }
        !f.isFile -> Unit
        isZip(f) -> ZipFile(f).use { zip ->
          var unique: String? = null
          var isKlib = false
          for (e in zip.entries().asSequence().filter { !it.isDirectory }) {
            if (isManifest(e.name)) {
              isKlib = true
              unique = uniqueNameOf(zip.getInputStream(e).use { it.readBytes() })
            } else if (wanted(e.name)) {
              read(zip.getInputStream(e).use { it.readBytes() }, "${f.path}!${e.name}")
            }
          }
          if (isKlib) klibs += Klib(f.path, unique)
        }
        else -> read(f.readBytes(), f.path)
      }
    }
    return Scanned(levels, klibs, bridges)
  }

  private fun isZip(f: File): Boolean = f.inputStream().use { s ->
    val head = ByteArray(4)
    s.read(head) == 4 && head.contentEquals(ZIP_MAGIC)
  }

  /**
   * The manifest value for [levels]: tags ascending, then `extras`, then `values` (design §33, §33.2); empty when no
   * group (a numeric key) is among them, since the named locks alone need nothing of a host.
   */
  fun format(levels: Map<String, Int>): String {
    val tags = levels.keys.filter { !isNamedKey(it) }.sortedBy { it.toInt() }
    if (tags.isEmpty()) return ""
    val named = listOf(EXTRAS_KEY, VALUES_KEY).filter { it in levels }
    return (tags + named).joinToString(",") { "$it@${levels.getValue(it)}" }
  }

  private val MANIFEST_VALUE = Regex(""""keliver\.compose"\s*:\s*"([^"\\]*)"""")

  /** The `keliver.compose` a written manifest carries (its JSON text), or null when none. */
  fun manifestValue(manifestJson: String): String? = MANIFEST_VALUE.find(manifestJson)?.groupValues?.get(1)

  private val BRIDGES_VALUE = Regex(""""keliver\.bridges"\s*:\s*"([^"\\]*)"""")

  /** The `keliver.bridges` a written manifest carries (its JSON text), or null when none. */
  fun manifestBridges(manifestJson: String): String? = BRIDGES_VALUE.find(manifestJson)?.groupValues?.get(1)
}
