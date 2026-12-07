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

  @Test fun theValueListsTagsAscendingThenValues() {
    assertThat(ComposeManifest.format(mapOf("values" to 4, "100" to 2, "18" to 3, "10" to 19))).isEqualTo("10@19,18@3,100@2,values@4")
    assertThat(ComposeManifest.format(emptyMap())).isEqualTo("")
    // The values lock alone needs nothing of a host: the guest uses no generated group.
    assertThat(ComposeManifest.format(mapOf("values" to 1))).isEqualTo("")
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

  @Test fun everyKnownGroupsArtifactIsAKeliverModuleWithItsKey() {
    // The names and keys the cross-check hard-codes are the ones the checked-in generated constants carry.
    val roots = mapOf(
      "keliver-compose-core-compose" to "../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/core/api/Generated.kt",
      "keliver-compose-coil-compose" to "../keliver-compose-coil-compose/src/commonMain/kotlin/dev/keliver/compose/coil/api/Generated.kt",
      "keliver-compose-material3-pickers-compose" to "../keliver-compose-material3-pickers-compose/src/commonMain/kotlin/dev/keliver/compose/material3pickers/api/GeneratedPickers.kt",
      "keliver-compose-material3-overlays-compose" to "../keliver-compose-material3-overlays-compose/src/commonMain/kotlin/dev/keliver/compose/material3overlays/api/GeneratedOverlays.kt",
      "keliver-compose-calls" to "../keliver-compose-calls/src/commonMain/kotlin/dev/keliver/calls/api/GeneratedCalls.kt",
    )
    assertThat(ComposeManifest.KNOWN_GROUPS.map { it.artifact }.sorted()).isEqualTo(roots.keys.sorted())
    for (group in ComposeManifest.KNOWN_GROUPS) {
      assertThat(File(roots.getValue(group.artifact)).readText()).contains("keliver.compose[${group.key}@")
    }
  }

  @Test fun theCrossCheckFailsClosedForAKnownGroupWhoseItemIsMissing() {
    val core = klibWithManifest("core", "dev.keliver:keliver-compose-core-compose", "no item here")
    val withItem = klibWithManifest("core2", "dev.keliver:keliver-compose-core-compose", "keliver.compose[10@20]")
    val unknown = klibWithManifest("other", "example:thing", "no item")
    val problems = ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(core, unknown)), appComponents = false)
    for (part in listOf("dev.keliver:keliver-compose-core-compose", "core group", "keliver.compose[10@<level>]")) {
      assertThat(problems.single()).contains(part)
    }
    // Found in any klib of the classpath: fine.
    assertThat(ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(core, withItem)), appComponents = false)).isEmpty()
    // The calls klib needs the values lock's item.
    val calls = klibWithManifest("calls", "dev.keliver:keliver-compose-calls", "nothing")
    assertThat(ComposeManifest.crossCheck(ComposeManifest.inspect(listOf(calls)), appComponents = false).single()).contains("values lock")
  }

  @Test fun theCrossCheckRequiresKey100WhenAppComponentsAreApplied() {
    val none = ComposeManifest.inspect(listOf(klibWithManifest("x", "example:x", "nothing")))
    for (part in listOf("dev.keliver.app-components", "keliver.compose[100@<level>]")) {
      assertThat(ComposeManifest.crossCheck(none, appComponents = true).single()).contains(part)
    }
    val has = ComposeManifest.inspect(listOf(klibWithManifest("y", "example:y", "keliver.compose[100@2]")))
    assertThat(ComposeManifest.crossCheck(has, appComponents = true)).isEmpty()
    // Neither a group nor app components: nothing is asked.
    assertThat(ComposeManifest.crossCheck(none, appComponents = false)).isEmpty()
  }

  @Test fun readsTheValueAWrittenManifestCarries() {
    assertThat(ComposeManifest.manifestValue("""{"unsigned":{},"metadata":{"keliver.sequence":"3","keliver.compose":"10@19,values@1"}}"""))
      .isEqualTo("10@19,values@1")
    assertThat(ComposeManifest.manifestValue("""{"metadata":{ "keliver.compose" : "" }}""")).isEqualTo("")
    assertThat(ComposeManifest.manifestValue("""{"metadata":{}}""")).isNull()
    assertThat(ComposeManifest.manifestValue("""{"metadata":{"keliver.composeX":"1"}}""")).isNull()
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
