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
package dev.keliver.portal.ingest

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-10: the catalog reads every group's editor metadata, and a snapshot of what it carries
 * (`src/test/resources/catalog-snapshot.txt`) fails when the generated metadata changes. Update the
 * snapshot by deleting it and running this test once (it writes the file, then fails to say so).
 */
class ComposeCatalogGroupsTest {
  private val root = File(System.getProperty("dev.keliver.portal.ms410.schemaRoot"))
  private val catalog by lazy { ComposeCatalog.loadGroups(root) }

  /**
   * The groups the root declares, read independently of production code: a dependency's package
   * segment (`material3pickers`) names the editor file whose own `group` field (`material3-pickers`),
   * hyphens removed, equals it. An unmatched or ambiguous dependency fails.
   */
  private val rootGroups by lazy {
    val groups = ComposeCatalog.groupFiles(root).map { Json.parseToJsonElement(it.readText()).jsonObject["group"]!!.jsonPrimitive.content }
    val declared = groups.groupBy { it.replace("-", "") }.mapValues { (segment, same) ->
      same.singleOrNull() ?: error("package segment '$segment' is ambiguous between groups $same")
    }
    Json.parseToJsonElement(File(root, "keliver-compose-generator/root.json").readText())
      .jsonObject["dependencies"]!!.jsonArray
      .map {
        val type = it.jsonObject["type"]!!.jsonPrimitive.content
        val segment = type.substringAfter("dev.keliver.compose.").substringBefore('.')
        declared[segment] ?: error("root dependency $type matches no editor file group among ${declared.values}")
      }
      .toSet()
  }

  @Test fun everyProductGroupIsRead() {
    assertEquals(
      listOf("coil.editor.json", "core.editor.json", "material3-overlays.editor.json", "material3-pickers.editor.json"),
      ComposeCatalog.groupFiles(root).map { it.name },
    )
    // The root declares all four product groups, hyphenated names included.
    assertEquals(setOf("core", "coil", "material3-pickers", "material3-overlays"), rootGroups)
    // The catalog loads every one of those groups' files (a group missing its file would fail the load)...
    assertEquals(rootGroups, ComposeCatalog.declaredProductGroups(root))
    // ...and each has entries in widgets/modifiers: TimeInput and MS4-18's pickers are the pickers group's, MS4-18's sheets,
    // dialogs, menus and search bars the overlays group's (SIZE_OPTIONS step 3).
    val withEntries = (catalog.widgets + catalog.modifiers).map { it.group }.toSet()
    assertEquals(setOf("coil", "core", "material3-overlays", "material3-pickers"), withEntries)
    assertEquals(rootGroups, withEntries)
    assertTrue(rootGroups.isNotEmpty())
  }

  @Test fun twoGroupsDefiningOneWidgetAreRefused() {
    fun group(name: String) =
      """{"group":"$name","widgets":[{"name":"Thing","guest":"a.Thing","tag":1,"params":[]}],"modifiers":[]}"""
    val e = assertFailsWith<IllegalStateException> { ComposeCatalog.parse(group("core"), group("other")) }
    assertTrue("core" in e.message.orEmpty() && "other" in e.message.orEmpty(), e.message)
  }

  @Test fun recognisesCoreAndCoilCallsWithTheirOwnTags() {
    val src = """
      package app.screens

      import androidx.compose.runtime.Composable
      import dev.keliver.coil3.compose.AsyncImage
      import dev.keliver.compose.foundation.layout.Column
      import dev.keliver.compose.material3.Text

      @Composable
      fun PhotoScreen(b: PhotoScreenBindings) {
        Column {
          Text("hello")
          // `placeholder` exists on overload #2 only, which settles the overload.
          AsyncImage(model = "u", contentDescription = "d", placeholder = null)
        }
      }
    """.trimIndent()
    val r = ComposeIngest.with(catalog) { Recognizer.recognize("app/screens/PhotoScreen.kt", src) } ?: error("no screen")
    assertEquals(emptyList(), ComposeFixtures.raws(r.root).map { it.toString() }, "0 RawCode")
    val types = ComposeFixtures.widgets(r.root).map { it.type }
    assertTrue("dev.keliver.compose.material3.Text#7" in types, types.toString())
    assertTrue(types.any { it.startsWith("dev.keliver.coil3.compose.AsyncImage#") }, types.toString())
  }

  /**
   * The optional pickers group is in the default catalog (its package segment `material3pickers`
   * resolves to the group `material3-pickers`), and a screen that uses its `TimeInput` is read
   * against it: the call resolves to the pickers entry and, because its required `state` is a
   * `TimePickerState` the value table does not read, stays visible as RawCode with that reason.
   */
  @Test fun aTimeInputScreenIsReadAgainstThePickersGroup() {
    val entry = catalog.widgets.single { it.name == "TimeInput" }
    assertEquals("material3-pickers", entry.group)
    val src = """
      package app.screens

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.foundation.layout.Column
      import dev.keliver.compose.material3.ExperimentalMaterial3Api
      import dev.keliver.compose.material3.TimeInput
      import dev.keliver.compose.material3.rememberTimePickerState

      @OptIn(ExperimentalMaterial3Api::class)
      @Composable
      fun TimeScreen(b: TimeScreenBindings) {
        Column {
          TimeInput(state = rememberTimePickerState())
        }
      }
    """.trimIndent()
    val r = ComposeIngest.with(catalog) { Recognizer.recognize("app/screens/TimeScreen.kt", src) } ?: error("no screen")
    // MS4-29c: `rememberTimePickerState()` is a `remember<X>State` factory, a code-reference value the editor keeps verbatim.
    assertEquals(emptyList(), r.rawReasons)
    assertEquals(0, ComposeFixtures.raws(r.root).size)
    val node = ComposeFixtures.widgets(r.root).single { it.type.startsWith("${entry.guest}#") }
    assertEquals(dev.keliver.portal.document.PropValue.Lit("c", s = "{\"code\":\"rememberTimePickerState()\"}"), node.props["state"])
  }

  @Test fun anUnmatchedRootDependencyFailsLoudly() {
    val dir = java.nio.file.Files.createTempDirectory("groups").toFile()
    try {
      File(dir, "keliver-compose-generator").mkdirs()
      File(dir, "keliver-compose-generator/root.json").writeText("""{"dependencies":[{"tag":1,"type":"dev.keliver.compose.nosuchgroup.KeliverComposeNoSuch"}]}""")
      File(dir, "keliver-compose-core-schema").mkdirs()
      File(dir, "keliver-compose-core-schema/core.editor.json").writeText("""{"group":"core","widgets":[],"modifiers":[]}""")
      val e = assertFailsWith<IllegalStateException> { ComposeCatalog.declaredProductGroups(dir) }
      assertTrue("nosuchgroup" in e.message.orEmpty(), e.message)
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test fun entriesCarryDocsAndOptIns() {
    val all = catalog.widgets + catalog.modifiers
    assertTrue(all.any { it.doc != null }, "KDoc reaches the catalog")
    assertTrue(all.any { it.params.any { p -> p.doc != null } }, "parameter KDoc reaches the catalog")
    assertTrue(all.any { "androidx.compose.material3.ExperimentalMaterial3Api" in it.optIn }, "a fully qualified opt-in marker reaches the catalog")
    assertTrue(all.flatMap { it.optIn }.all { '.' in it }, "every opt-in marker is fully qualified")
  }

  @Test fun snapshot() {
    val text = buildString {
      for (e in (catalog.widgets + catalog.modifiers).sortedWith(compareBy({ it.group }, { it.guest }, { it.tag }))) {
        append(e.group).append(' ').append(e.type)
        if (e.optIn.isNotEmpty()) append(" optIn=").append(e.optIn.joinToString(","))
        appendLine()
        for (p in e.params) {
          append("  ").append(p.name).append(": ").append(p.kind)
          p.default?.let { append(" = ").append(it) }
          if (p.optional) append(" [optional]")
          p.scope?.let { append(" [scope ").append(it).append(']') }
          if (p.doc != null) append(" (doc)")
          appendLine()
        }
      }
    }
    val file = File("src/test/resources/catalog-snapshot.txt")
    if (!file.isFile) {
      file.parentFile.mkdirs()
      file.writeText(text)
      error("snapshot written to ${file.path}: review it and rerun")
    }
    assertEquals(file.readText(), text, "the generated editor metadata changed: delete catalog-snapshot.txt, rerun, review the diff")
  }
}
