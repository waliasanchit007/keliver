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
package dev.keliver.portal.migrate

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.ComposeCatalog
import dev.keliver.portal.ingest.ComposeIngest
import dev.keliver.portal.ingest.Recognizer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MS4-32 slice 2: the reference app's PORT (`reference/inventory/app-0.5`, which the local-maven route lays over the
 * legacy app) is what the migration tool writes, and nothing a person edited. The two screens are held to the tool's
 * OUTPUT (Gradle's `convertScreens` ran the command on the legacy screens): the tool's output with one deterministic
 * rewrite, [withoutTheStyledTextRecipe].
 *
 * Why the one rewrite: the tool converts the legacy `StyledText` to its recipe (an app component, key 100,
 * `dev.keliver.legacy.recipes.StyledText`), and a host renders an app component only with the app's own group on the
 * classpath and its level declared (MS4-32 slice 3, "key 100 on the host"). Until then the port writes the plain
 * Material 3 `Text` the recipe stands for (`fontSize = N.sp`, `fontWeight = FontWeight.Bold` for `bold = true`; the
 * recipe's other parameters are unused by these screens, and a screen that uses one fails here). Slice 3 deletes the
 * rewrite and takes the tool's output as it is.
 *
 * The overlay's files are declared inputs of this task (build.gradle), so a changed overlay reruns the test (a test that
 * reads checked-in files through File() is otherwise UP-TO-DATE or FROM-CACHE). Its screens are also compiled
 * against the generated guest API (build.gradle's `copyPortOverlay`, package inventory.port.screens) and ingested here.
 */
class PortOverlayTest {
  private val converted = File(System.getProperty("dev.keliver.migrate.converted") ?: error("converted dir not set"))
  private val overlay = File(System.getProperty("dev.keliver.migrate.portOverlay") ?: error("port overlay dir not set"))

  private fun screen(name: String) = File(overlay, "src/jsMain/kotlin/screens/$name").readText()

  @Test fun theOverlaysScreensAreTheToolsOutputWithTheStyledTextRecipeSpelledOut() {
    for (name in listOf("item.kt", "inventory.kt")) {
      val tool = File(converted, "s0/$name").readText()
      assertTrue("dev.keliver.legacy.recipes.StyledText" in tool, "$name: the tool no longer writes the recipe; this rewrite (and this test's reason) is gone")
      assertEquals(withoutTheStyledTextRecipe(tool), screen(name), "$name: reference/inventory/app-0.5 differs from the tool's output; regenerate it from convertScreens' s0/$name")
    }
  }

  @Test fun theOverlayHasNothingOfTheLegacySchemasOrTheRecipes() {
    val files = overlay.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "gradle") }.toList()
    assertTrue(files.size >= 4, files.toString())
    for (f in files) {
      val text = f.readText()
      for (legacy in listOf("dev.keliver.material", "dev.keliver.layout", "dev.keliver.lazylayout", "keliver-material", "keliver-layout", "StyledText(", "legacy.recipes")) {
        assertFalse(legacy in text, "${f.relativeTo(overlay)} still names $legacy")
      }
    }
  }

  @Test fun theDeviceMainSpeaksTheGeneratedRootsProtocol() {
    val main = File(overlay, "src/jsMain/kotlin/device/Main.kt").readText()
    assertTrue("dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory" in main)
    // The MS4-04 probe (ci/ms4-04) delegates to the root's factory, and its switch is off in the file the route lays down.
    assertTrue("ProtocolWidgetSystemFactory by KeliverComposeProtocolWidgetSystemFactory" in main)
    assertTrue("\nprivate const val SCHEMA_MISMATCH_PROBE = false\n" in main)
  }

  @Test fun theBuildNamesTheGeneratedGuestLibraries() {
    val build = File(overlay, "build.gradle").readText()
    for (want in listOf("keliver-compose-core-compose", "keliver-compose-icons-core-compose", "keliver-compose-root-protocol-guest", "keliver-protocol-guest", "keliver-treehouse-guest")) {
      assertTrue("'dev.keliver:$want:" in build, want)
    }
    // The anchors the route's lm_move_app edits (exactly one each).
    assertEquals(1, Regex("""id 'app\.cash\.zipline'\n""").findAll(build).count())
    assertEquals(1, Regex("""'app\.cash\.zipline:zipline:[^']+'""").findAll(build).count())
    assertEquals(1, Regex("""\n\s*binaries\.executable\(\)""").findAll(build).count())
  }

  @Test fun theOverlayScreensIngestWithNoRawCode() {
    // The product groups only: the port uses no recipe, so it needs no app group.
    val catalog = ComposeCatalog.loadGroups(File(System.getProperty("dev.keliver.migrate.repoRoot") ?: error("repo root not set")))
    fun raws(n: DocNode): List<DocNode.RawCode> = when (n) {
      is DocNode.RawCode -> listOf(n)
      is DocNode.Widget -> n.children.flatMap(::raws)
    }
    for (name in listOf("item.kt", "inventory.kt")) {
      val recognized = ComposeIngest.with(catalog) { Recognizer.recognize(name, screen(name)) } ?: error("$name: no screen")
      assertEquals(emptyList(), raws(recognized.root).map { it.toString() }, "$name: 0 RawCode: ${recognized.rawReasons}")
    }
  }

  companion object {
    /**
     * The tool's output with each `StyledText(text = .., fontSize = N[, bold = true])` call written as the Material 3
     * `Text(text = .., fontSize = N.sp[, fontWeight = FontWeight.Bold])` it stands for, its import replaced by `sp` (and
     * `FontWeight`), the import block sorted as the tool writes it. A parameter this does not know fails the rewrite.
     */
    fun withoutTheStyledTextRecipe(source: String): String {
      val lines = source.lines()
      val out = mutableListOf<String>()
      var bold = false
      var i = 0
      while (i < lines.size) {
        val start = Regex("""^( *)StyledText\($""").matchEntire(lines[i])
        if (start == null) {
          out += lines[i++]
          continue
        }
        val indent = start.groupValues[1]
        out += "${indent}Text("
        i++
        while (lines[i] != "$indent)") {
          val (name, value) = Regex("""^ *(\w+) = (.+),$""").matchEntire(lines[i])?.destructured ?: error("StyledText: unreadable line '${lines[i]}'")
          when (name) {
            "text" -> out += lines[i]
            "fontSize" -> out += "$indent  fontSize = $value.sp,"
            "bold" -> if (value == "true") {
              bold = true
              out += "$indent  fontWeight = FontWeight.Bold,"
            } else {
              check(value == "false") { "StyledText: bold = $value" }
            }
            else -> error("StyledText: the port rewrite does not know `$name`; slice 3's recipe route takes it")
          }
          i++
        }
        out += "$indent)"
        i++
      }
      val imports = out.filter { it.startsWith("import ") && it != "import dev.keliver.legacy.recipes.StyledText" }.toMutableList()
      imports += "import dev.keliver.compose.ui.unit.sp"
      if (bold) imports += "import dev.keliver.compose.ui.text.font.FontWeight"
      val body = out.filterNot { it.startsWith("import ") }.toMutableList()
      body.addAll(out.indexOfFirst { it.startsWith("import ") }.coerceAtLeast(0), imports.sorted())
      return body.joinToString("\n")
    }
  }
}
