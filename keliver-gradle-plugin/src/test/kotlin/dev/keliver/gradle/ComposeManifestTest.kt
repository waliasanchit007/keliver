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

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.messageContains
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Test

/** MS4-23 (design §33): reading `keliver.compose` from the generated constants a guest's klibs carry. */
class ComposeManifestTest {
  private val dir = Files.createTempDirectory("compose-manifest").toFile()

  /** A string table as a klib's IR holds one: strings concatenated with no separator. */
  private fun table(vararg strings: String) = strings.joinToString("").toByteArray()

  private fun klibDir(name: String, vararg strings: String) = File(dir, name).apply {
    File(this, "default/ir").mkdirs()
    File(this, "default/ir/strings.knt").writeBytes(table(*strings))
  }

  private fun klibFile(name: String, vararg strings: String) = File(dir, name).apply {
    ZipOutputStream(outputStream()).use { zip ->
      zip.putNextEntry(ZipEntry("default/ir/strings.knt"))
      zip.write(table(*strings))
      zip.closeEntry()
    }
  }

  @Test fun readsKlibDirectoriesAndKlibFilesAndKeepsTheHighestLevelPerKey() {
    val core = klibFile("core-compose-js.klib", "Modifier", "keliver.compose[10@19]", "19")
    val pickers = klibDir("pickers", "xkeliver.compose[18@2]y")
    // A module compiled against an older core inlined the constant: never lower than the artifact itself.
    val stale = klibDir("stale", "keliver.compose[10@17]")
    val values = klibFile("calls-js.klib", "keliver.compose[values@1]")
    assertThat(ComposeManifest.scan(listOf(stale, core, pickers, values, File(dir, "missing.klib"))))
      .isEqualTo(mapOf("10" to 19, "18" to 2, "values" to 1))
  }

  @Test fun theValueListsTagsAscendingThenExtrasThenValues() {
    assertThat(ComposeManifest.format(mapOf("values" to 4, "100" to 2, "18" to 3, "10" to 19))).isEqualTo("10@19,18@3,100@2,values@4")
    assertThat(ComposeManifest.format(mapOf("values" to 4, "extras" to 2, "10" to 27))).isEqualTo("10@27,extras@2,values@4")
    assertThat(ComposeManifest.format(emptyMap())).isEqualTo("")
    // The named locks alone need nothing of a host: the guest uses no generated group.
    assertThat(ComposeManifest.format(mapOf("values" to 1))).isEqualTo("")
    assertThat(ComposeManifest.format(mapOf("extras" to 1, "values" to 1))).isEqualTo("")
  }

  /** MS4-23 (design §33.2): core's klib carries core's item and the extras item; the scan reads both. */
  @Test fun readsTheExtrasItemBesideCores() {
    val core = klibFile("core-compose-js.klib", "keliver.compose[10@27]", "keliver.compose[extras@3]")
    val stale = klibDir("stale-extras", "keliver.compose[extras@2]")
    assertThat(ComposeManifest.format(ComposeManifest.scan(listOf(stale, core)))).isEqualTo("10@27,extras@3")
    assertFailure { ComposeManifest.scan(listOf(klibDir("bad-extras", "keliver.compose[extra@1]"))) }
      .messageContains("malformed keliver.compose item")
  }

  @Test fun aGuestWithoutGeneratedGroupsNeedsNothing() {
    val legacy = klibFile("legacy.klib", "dev.keliver.material", "keliver.composeX")
    assertThat(ComposeManifest.format(ComposeManifest.scan(listOf(legacy)))).isEqualTo("")
  }

  @Test fun aMalformedItemFailsTheBuild() {
    for (bad in listOf("keliver.compose[10@0]", "keliver.compose[010@1]", "keliver.compose[core@1]", "keliver.compose[10@]", "keliver.compose[10@1")) {
      assertFailure { ComposeManifest.scan(listOf(klibDir("bad-${bad.hashCode()}", bad))) }
        .isInstanceOf<ComposeManifest.Malformed>()
        .messageContains("malformed keliver.compose item")
    }
    assertFailure { ComposeManifest.scan(listOf(klibDir("big", "keliver.compose[2001@1]"))) }
      .messageContains("above Redwood's 2000")
  }

  private fun klibWithManifest(name: String, unique: String?, vararg strings: String, packed: Boolean = false): File {
    val manifest = if (unique == null) "abi_version=2.4.0\n" else "abi_version=2.4.0\nunique_name=${unique.replace(":", "\\:")}\n"
    if (!packed) {
      return klibDir(name, *strings).also { File(it, "default/manifest").writeText(manifest) }
    }
    return File(dir, name).apply {
      ZipOutputStream(outputStream()).use { zip ->
        zip.putNextEntry(ZipEntry("default/manifest"))
        zip.write(manifest.toByteArray())
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("default/ir/strings.knt"))
        zip.write(table(*strings))
        zip.closeEntry()
      }
    }
  }

  @Test fun onlyTheStringTableAndLinkdataOfAKlibAreRead() {
    // An item in any other entry (a resource, the bodies) is not read: the scan reads what it needs.
    val packed = File(dir, "other.klib").apply {
      ZipOutputStream(outputStream()).use { zip ->
        for (entry in listOf("default/resources/x.txt", "default/ir/bodies.knb", "default/linkdata/module", "default/ir/strings.knt")) {
          zip.putNextEntry(ZipEntry(entry))
          val tag = if (entry.endsWith("module")) {
            18
          } else if (entry.endsWith("knt")) {
            10
          } else {
            19
          }
          zip.write(table("keliver.compose[$tag@1]"))
          zip.closeEntry()
        }
      }
    }
    assertThat(ComposeManifest.scan(listOf(packed))).isEqualTo(mapOf("10" to 1, "18" to 1))
  }

  @Test fun theScanReadsAKlibsUniqueName() {
    val a = klibWithManifest("a", "dev.keliver:keliver-compose-core-compose", "keliver.compose[10@20]")
    val b = klibWithManifest("b.klib", "dev.keliver:keliver-compose-coil-compose-js", "keliver.compose[17@1]", packed = true)
    val c = klibWithManifest("c", null)
    val scanned = ComposeManifest.inspect(listOf(a, b, c))
    assertThat(scanned.klibs.map { it.uniqueName }).isEqualTo(listOf("dev.keliver:keliver-compose-core-compose", "dev.keliver:keliver-compose-coil-compose-js", null))
    assertThat(ComposeManifest.knownGroup(scanned.klibs[0].uniqueName)!!.key).isEqualTo("10")
    assertThat(ComposeManifest.knownGroup(scanned.klibs[1].uniqueName)!!.key).isEqualTo("17")
    assertThat(ComposeManifest.knownGroup(scanned.klibs[2].uniqueName)).isNull()
    assertThat(ComposeManifest.knownGroup("dev.keliver:keliver-compose-core-composeui")).isNull()
  }

  /** The keys each module's checked-in generated guest constants carry, found by walking the modules (not listed here). */
  private fun generatedItemsByModule(): Map<String, Set<String>> {
    val items = Regex("MANIFEST_ITEM: String = \"keliver\\.compose\\[(values|extras|[0-9]+)@[0-9]+]\"")
    val byModule = sortedMapOf<String, Set<String>>()
    for (module in File("..").listFiles()!!.filter { it.isDirectory && it.name.startsWith("keliver-") }) {
      // The generator names every constants file Generated<suffix>.kt in an api package (design §33).
      val files = File(module, "src/commonMain/kotlin").walkTopDown()
        .filter { it.isFile && it.name.startsWith("Generated") && it.extension == "kt" && it.parentFile.name == "api" }
      for (file in files) {
        val keys = items.findAll(file.readText()).map { it.groupValues[1] }.toSet()
        if (keys.isEmpty()) continue
        check(byModule.put(module.name, keys) in listOf(null, keys)) { "${module.name} carries two different key sets" }
      }
    }
    return byModule
  }

  /**
   * The names and keys the cross-check hard-codes are the ones the checked-in generated constants carry, and no others
   * (core's module carries two: its tag and the extras lock's, design §33.2).
   */
  @Test fun theKnownGroupsAreExactlyTheModulesCarryingAGeneratedItem() {
    val known = ComposeManifest.KNOWN_GROUPS.groupBy { it.artifact }.mapValues { (_, g) -> g.map { it.key }.toSet() }
    assertThat(generatedItemsByModule()).isEqualTo(known.toSortedMap())
    assertThat(known.getValue("keliver-compose-core-compose")).isEqualTo(setOf("10", "extras"))
  }

  /** ...and the tags are the ones the root lists (a group added to the root without a KnownGroup line fails here). */
  @Test fun theKnownGroupsTagsAreTheRootsDependencyTags() {
    val root = File("../keliver-compose-generator/root.json").readText()
    val tags = Regex("\"tag\"\\s*:\\s*([0-9]+)").findAll(root).map { it.groupValues[1] }.toSortedSet(compareBy { it.toInt() })
    val numericKeys = ComposeManifest.KNOWN_GROUPS.map { it.key }
      .filter { it != ComposeManifest.VALUES_KEY && it != ComposeManifest.EXTRAS_KEY }.toSortedSet(compareBy { it.toInt() })
    assertThat(numericKeys.toList()).isEqualTo(tags.toList())
  }

  @Test fun theCrossCheckFailsClosedForAKnownGroupWhoseItemIsMissing() {
    val core = klibWithManifest("core", "dev.keliver:keliver-compose-core-compose", "no item here")
    val withItem = klibWithManifest("core2", "dev.keliver:keliver-compose-core-compose", "keliver.compose[10@20]", "keliver.compose[extras@1]")
    val unknown = klibWithManifest("other", "example:thing", "no item")
    // Core's klib must carry both its own item and the extras item (design §33.2): one message each.
    val problems = ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(core, unknown)), emptySet())
    assertThat(problems.size).isEqualTo(2)
    for (part in listOf("dev.keliver:keliver-compose-core-compose", "core group", "keliver.compose[10@<level>]")) {
      assertThat(problems[0]).contains(part)
    }
    for (part in listOf("dev.keliver:keliver-compose-core-compose", "core-extras", "keliver.compose[extras@<level>]")) {
      assertThat(problems[1]).contains(part)
    }
    // A core klib from before the extras key (core's item only) is refused for the extras item alone.
    val oldCore = klibWithManifest("core-old", "dev.keliver:keliver-compose-core-compose", "keliver.compose[10@20]")
    assertThat(ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(oldCore)), emptySet()).single()).contains("keliver.compose[extras@<level>]")
    // Found in any klib of the classpath: fine (the highest level wins; the check asks that the key was found).
    assertThat(ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(core, withItem)), emptySet())).isEmpty()
    // The calls klib needs the values lock's item.
    val calls = klibWithManifest("calls", "dev.keliver:keliver-compose-calls", "nothing")
    assertThat(ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(calls)), emptySet()).single()).contains("values lock")
  }

  @Test fun theCrossCheckRequiresTheRequiredKeys() {
    val none = ComposeManifest.inspect(listOf(klibWithManifest("x", "example:x", "nothing")))
    for (part in listOf("names 100", "keliver.compose[100@<level>]", "generateKeliverAppComponents")) {
      assertThat(ComposeManifest.crossCheck(none, setOf("100")).single()).contains(part)
    }
    val has = ComposeManifest.inspect(listOf(klibWithManifest("y", "example:y", "keliver.compose[100@2]")))
    assertThat(ComposeManifest.crossCheck(has, setOf("100"))).isEmpty()
    // Another key names its group's dependency tag, not the app components.
    assertThat(ComposeManifest.crossCheck(none, setOf("18")).single()).contains("dependency tag 18")
    // Several keys: one message each, tags ascending.
    assertThat(ComposeManifest.crossCheck(none, setOf("100", "18")).map { it.substringAfter("names ").substringBefore(",") }).isEqualTo(listOf("18", "100"))
    // Nothing required, no known group: nothing is asked.
    assertThat(ComposeManifest.crossCheck(none, emptySet())).isEmpty()
  }

  @Test fun aRequiredKeyIsATagExtrasOrValues() {
    for (ok in listOf("1", "10", "100", "2000", "values", "extras")) assertThat(ComposeManifest.isValidKey(ok)).isEqualTo(true)
    for (bad in listOf("", "0", "010", "2001", "core", "10x", "Values", "Extras", "extra")) assertThat(ComposeManifest.isValidKey(bad)).isEqualTo(false)
  }

  @Test fun readsTheValueAWrittenManifestCarries() {
    assertThat(ComposeManifest.manifestValue("""{"unsigned":{},"metadata":{"keliver.sequence":"3","keliver.compose":"10@19,values@1"}}"""))
      .isEqualTo("10@19,values@1")
    assertThat(ComposeManifest.manifestValue("""{"metadata":{ "keliver.compose" : "" }}""")).isEqualTo("")
    assertThat(ComposeManifest.manifestValue("""{"metadata":{}}""")).isNull()
    assertThat(ComposeManifest.manifestValue("""{"metadata":{"keliver.composeX":"1"}}""")).isNull()
  }

  // --- MS4-26: keliver.bridges ---

  @Test fun bridgesAreReadSortedByNameWithTheHighestVersionPerName() {
    val a = klibFile("a.klib", "keliver.bridges[ShopActions@2#41f790d0806bed0b]", "keliver.compose[10@19]")
    val b = klibDir("b", "xkeliver.bridges[Ping@1#57e682e4174104ca]y")
    // A module compiled against an older contract inlined the constant: never lower than the contract's own klib.
    val stale = klibDir("stale", "keliver.bridges[ShopActions@1#0000000000000001]")
    val scanned = ComposeManifest.inspect(listOf(stale, a, b))
    assertThat(ComposeManifest.formatBridges(scanned.bridges)).isEqualTo("Ping@1#57e682e4174104ca,ShopActions@2#41f790d0806bed0b")
    assertThat(scanned.levels).isEqualTo(mapOf("10" to 19))
  }

  @Test fun aGuestWithoutBridgesHasAnEmptyValue() {
    val legacy = klibFile("nobridge.klib", "keliver.bridgesX", "ShopActions")
    assertThat(ComposeManifest.formatBridges(ComposeManifest.inspect(listOf(legacy)).bridges)).isEqualTo("")
  }

  @Test fun aMalformedBridgeItemFailsTheBuild() {
    val bad = listOf(
      "keliver.bridges[Ping@0#57e682e4174104ca]",
      "keliver.bridges[Ping@1]",
      "keliver.bridges[Ping@1#XYZ]",
      "keliver.bridges[1Ping@1#57e682e4174104ca]",
      "keliver.bridges[Ping@1#57e682e4174104ca",
    )
    for (item in bad) {
      assertFailure { ComposeManifest.inspect(listOf(klibDir("badb-${item.hashCode()}", item))) }
        .isInstanceOf<ComposeManifest.Malformed>()
        .messageContains("malformed keliver.bridges item")
    }
  }

  @Test fun twoShapesOfOneNameAndVersionFailTheBuild() {
    val one = klibDir("one", "keliver.bridges[Ping@1#57e682e4174104ca]")
    val two = klibDir("two", "keliver.bridges[Ping@1#0000000000000001]")
    assertFailure { ComposeManifest.inspect(listOf(one, two)) }.messageContains("two Ping@1 contracts of different shapes")
    // The same item twice (a copy inlined elsewhere) is fine.
    assertThat(ComposeManifest.inspect(listOf(one, klibDir("copy", "keliver.bridges[Ping@1#57e682e4174104ca]"))).bridges.size).isEqualTo(1)
  }

  @Test fun theValueIsWhatTheHostsAndTheRelayParse() {
    // The relay's BRIDGE_ITEM_RE (StaticIndex.kt) and the hosts' parseBridges: name@min[#shape], names unique.
    // Read from their sources, so a change to either one fails here instead of drifting from the scan's regex.
    val relayText = File("../portal-relay/src/main/kotlin/StaticIndex.kt").readText()
    val relayPattern = Regex("BRIDGE_ITEM_RE = Regex\\(\"(.*)\"\\)").find(relayText)!!.groupValues[1].replace("\\\\", "\\")
    val re = Regex(relayPattern)
    assertThat(relayPattern).isEqualTo("([A-Za-z_][A-Za-z0-9_.]*)@([1-9][0-9]{0,8})(?:#([0-9a-f]{16}))?")
    for (host in listOf("production-host/src/main/kotlin", "ios-host/src/iosMain/kotlin")) {
      val text = File("../scripts/templates/$host/BundleIndex.kt").readText()
      assertThat(Regex("BRIDGE_NAME = Regex\\(\"(.*)\"\\)").find(text)!!.groupValues[1]).isEqualTo("[A-Za-z_][A-Za-z0-9_.]*")
      assertThat(text).contains("""@([1-9][0-9]{0,8})(?:#([0-9a-f]{16}))?""")
    }
    val value = ComposeManifest.formatBridges(mapOf("B" to ComposeManifest.Bridge("B", 3, "0123456789abcdef"), "A" to ComposeManifest.Bridge("A", 1, "fedcba9876543210")))
    assertThat(value).isEqualTo("A@1#fedcba9876543210,B@3#0123456789abcdef")
    assertThat(value.split(',').all { re.matchEntire(it) != null }).isEqualTo(true)
  }

  @Test fun readsTheBridgesAWrittenManifestCarries() {
    assertThat(ComposeManifest.manifestBridges("""{"metadata":{"keliver.sequence":"3","keliver.bridges":"A@1#0123456789abcdef"}}""")).isEqualTo("A@1#0123456789abcdef")
    assertThat(ComposeManifest.manifestBridges("""{"metadata":{}}""")).isNull()
  }

  @Test fun theBridgeCodegensItemIsTheOneTheScanReads() {
    // keliver-bridge-codegen's BridgeEmitter writes `keliver.bridges[<NAME>@<VERSION>#<SHAPE>]`; its checked-in golden
    // output is the evidence (the processor is not on this module's classpath).
    val golden = File("../keliver-bridge-codegen/src/test/resources/golden/shop/expected/com/example/shop/ShopActionsBridge.kt")
    val item = Regex("MANIFEST_ITEM: String = \"([^\"]+)\"").find(golden.readText())!!.groupValues[1]
    assertThat(ComposeManifest.formatBridges(ComposeManifest.inspect(listOf(klibDir("realb", item))).bridges))
      .isEqualTo("ShopActions@2#41f790d0806bed0b")
  }

  @Test fun theGeneratorsItemIsTheOneTheScanReads() {
    // keliver-compose-generator's ComposeApiEmit.manifestItem writes `keliver.compose[<key>@<level>]`; a checked-in
    // generated constant is the evidence (the generator is not on this module's classpath).
    val core = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/core/api/Generated.kt")
    val item = Regex("MANIFEST_ITEM: String = \"([^\"]+)\"").find(core.readText())!!.groupValues[1]
    assertThat(item).contains("keliver.compose[10@")
    assertThat(ComposeManifest.scan(listOf(klibDir("real", item))).keys.single()).isEqualTo("10")
  }
}
