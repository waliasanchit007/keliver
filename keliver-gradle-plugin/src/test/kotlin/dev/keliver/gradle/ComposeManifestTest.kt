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
