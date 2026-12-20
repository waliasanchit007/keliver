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
 * MS4-32 slices 2 and 3b: the reference app's PORT (`reference/inventory/app-0.5`, which the local-maven route lays over the
 * legacy app) is what the migration tool writes, and nothing a person edited. The two screens are held to the tool's
 * OUTPUT (Gradle's `convertScreens` ran the command on the legacy screens), byte for byte. Since slice 3b they keep the
 * tool's `StyledText` call as it writes it (the recipe, an app component, key 100, `dev.keliver.legacy.recipes.StyledText`),
 * and the port's `components` module holds that recipe, the migration-recipes module's own source of it, as the app's ONE
 * app component: a host renders it with the app's own group on the classpath and its level declared.
 *
 * The overlay's files are declared inputs of this task (build.gradle), so a changed overlay reruns the test (a test that
 * reads checked-in files through File() is otherwise UP-TO-DATE or FROM-CACHE). Its screens are also compiled
 * against the generated guest API (build.gradle's `copyPortOverlay`, package inventory.port.screens) and ingested here.
 */
class PortOverlayTest {
  private val converted = File(System.getProperty("dev.keliver.migrate.converted") ?: error("converted dir not set"))
  private val overlay = File(System.getProperty("dev.keliver.migrate.portOverlay") ?: error("port overlay dir not set"))

  private fun screen(name: String) = File(overlay, "src/jsMain/kotlin/screens/$name").readText()

  @Test fun theOverlaysScreensAreTheToolsOutputAsItIs() {
    for (name in listOf("item.kt", "inventory.kt")) {
      val tool = File(converted, "s0/$name").readText()
      assertTrue("import dev.keliver.legacy.recipes.StyledText" in tool, "$name: the tool no longer writes the StyledText recipe; the port's one component is then no longer needed")
      assertEquals(tool, screen(name), "$name: reference/inventory/app-0.5 differs from the tool's output; regenerate it from convertScreens' s0/$name")
    }
  }

  @Test fun theOneAppComponentIsTheToolsStyledTextRecipe() {
    val root = File(System.getProperty("dev.keliver.migrate.repoRoot") ?: error("repo root not set"))
    val recipe = "legacy/recipes/StyledText.kt"
    assertEquals(
      File(root, "migration-recipes/src/commonMain/kotlin/$recipe").readText(),
      File(overlay, "components/src/commonMain/kotlin/$recipe").readText(),
      "the port's components module differs from migration-recipes' StyledText (the tool's recipe)",
    )
    // ONE component: the group's schema names exactly StyledText.
    val widgets = Regex("""@Widget\(""").findAll(File(overlay, "schema/src/main/kotlin/inventory/app/schema/Generated.kt").readText()).count()
    assertEquals(1, widgets, "the port's app group holds exactly one component")
    val lock = File(overlay, "components/keliver-app.lock.json").readText()
    assertEquals(1, Regex(""""legacy\.recipes/(\w+)\(""").findAll(lock).count(), "the app lock holds exactly one component")
    assertTrue("\"legacy.recipes/StyledText(" in lock, "the app lock does not name StyledText")
    assertTrue("\"level\": 1," in lock, "the app lock is at level 1 (the host declares 100@1; MS4-23's R2b raises it to 100@2)")
    // jvm() (the generator reads the JVM classes) and the iOS targets (the iOS host builds the module), on the host's module.
    for (module in listOf("components", "composeui")) {
      val build = File(overlay, "$module/build.gradle").readText()
      for (target in listOf("jvm()", "iosArm64()", "iosSimulatorArm64()")) assertTrue(target in build, "$module/build.gradle lacks $target")
    }
  }

  @Test fun theOverlayHasNothingOfTheLegacySchemas() {
    val files = overlay.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "gradle") }.toList()
    assertTrue(files.size >= 12, files.toString())
    for (f in files) {
      val text = f.readText()
      for (legacy in listOf("dev.keliver.material", "dev.keliver.layout", "dev.keliver.lazylayout", "keliver-material", "keliver-layout")) {
        assertFalse(legacy in text, "${f.relativeTo(overlay)} still names $legacy")
      }
    }
  }

  @Test fun theDeviceMainSpeaksTheAppRootsProtocol() {
    val main = File(overlay, "src/jsMain/kotlin/device/Main.kt").readText()
    // The app's own root (core at 10, the component's group at 100), not Keliver's generated root.
    assertTrue("inventory.app.root.protocol.guest.InventoryRootProtocolWidgetSystemFactory" in main)
    assertFalse("KeliverComposeProtocolWidgetSystemFactory" in main)
    // The MS4-04 probe (ci/ms4-04) delegates to the root's factory, and its switch is off in the file the route lays down.
    assertTrue("ProtocolWidgetSystemFactory by InventoryRootProtocolWidgetSystemFactory" in main)
    assertTrue("\nprivate const val SCHEMA_MISMATCH_PROBE = false\n" in main)
  }

  @Test fun theBuildNamesTheGeneratedGuestLibrariesAndTheAppsOwnModules() {
    val build = File(overlay, "build.gradle").readText()
    for (want in listOf("keliver-compose-core-compose", "keliver-compose-icons-core-compose", "keliver-protocol-guest", "keliver-treehouse-guest")) {
      assertTrue("'dev.keliver:$want:" in build, want)
    }
    assertFalse("keliver-compose-root-protocol-guest" in build, "the app's root protocol replaces Keliver's generated root")
    for (want in listOf("api project(':compose')", "implementation project(':root-protocol-guest')")) assertTrue(want in build, want)
    // The anchors the route's lm_move_app edits (exactly one each).
    assertEquals(1, Regex("""id 'app\.cash\.zipline'\n""").findAll(build).count())
    assertEquals(1, Regex("""'app\.cash\.zipline:zipline:[^']+'""").findAll(build).count())
    assertEquals(1, Regex("""\n\s*binaries\.executable\(\)""").findAll(build).count())
  }

  @Test fun theOverlayScreensIngestWithNoRawCode() {
    // The product groups plus the app's own group (its editor metadata, written by the app-components plugin): StyledText.
    val product = ComposeCatalog.loadGroups(File(System.getProperty("dev.keliver.migrate.repoRoot") ?: error("repo root not set")))
    val app = ComposeCatalog.load(listOf(File(overlay, "schema/inventory.editor.json")))
    val catalog = ComposeCatalog(product.widgets + app.widgets, product.modifiers + app.modifiers, factories = product.factories + app.factories)
    fun raws(n: DocNode): List<DocNode.RawCode> = when (n) {
      is DocNode.RawCode -> listOf(n)
      is DocNode.Widget -> n.children.flatMap(::raws)
    }
    for (name in listOf("item.kt", "inventory.kt")) {
      val recognized = ComposeIngest.with(catalog) { Recognizer.recognize(name, screen(name)) } ?: error("$name: no screen")
      assertEquals(emptyList(), raws(recognized.root).map { it.toString() }, "$name: 0 RawCode: ${recognized.rawReasons}")
    }
  }
}
