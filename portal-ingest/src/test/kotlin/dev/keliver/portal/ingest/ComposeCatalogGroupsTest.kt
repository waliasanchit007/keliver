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
  private val rootGroups by lazy {
    Json.parseToJsonElement(File(root, "keliver-compose-generator/root.json").readText())
      .jsonObject["dependencies"]!!.jsonArray
      .map { it.jsonObject["type"]!!.jsonPrimitive.content.substringAfter("dev.keliver.compose.").substringBefore('.') }
      .toSet()
  }

  @Test fun everyProductGroupIsRead() {
    assertEquals(rootGroups, (catalog.widgets + catalog.modifiers).map { it.group }.toSet())
    assertTrue(rootGroups.isNotEmpty())
    val available = ComposeCatalog.groupFiles(root).map { it.name }.toSet()
    assertTrue(rootGroups.all { "$it.editor.json" in available }, "missing groups from generated metadata")
  }

  @Test fun combiningThePrototypeGroupWithCoreIsRefused() {
    val e = assertFailsWith<IllegalStateException> { ComposeCatalog.loadGroups(root, setOf("core", "gatea")) }
    assertTrue("core" in e.message.orEmpty() && "gatea" in e.message.orEmpty(), e.message)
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
