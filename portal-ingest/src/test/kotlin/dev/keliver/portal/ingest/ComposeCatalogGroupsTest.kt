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
import kotlin.test.assertTrue

/**
 * MS4-10: the catalog reads every group's editor metadata, and a snapshot of what it carries
 * (`src/test/resources/catalog-snapshot.txt`) fails when the generated metadata changes. Update the
 * snapshot by deleting it and running this test once (it writes the file, then fails to say so).
 */
class ComposeCatalogGroupsTest {
  private val root = File(System.getProperty("dev.keliver.portal.ms410.schemaRoot"))
  private val catalog by lazy { ComposeCatalog.loadGroups(root) }

  @Test fun everyGroupIsRead() {
    assertEquals(listOf("coil.editor.json", "core.editor.json", "gatea.editor.json"), ComposeCatalog.groupFiles(root).map { it.name })
    assertEquals(setOf("coil", "core", "gatea"), (catalog.widgets + catalog.modifiers).map { it.group }.toSet())
  }

  @Test fun entriesCarryDocsAndOptIns() {
    val all = catalog.widgets + catalog.modifiers
    assertTrue(all.any { it.doc != null }, "KDoc reaches the catalog")
    assertTrue(all.any { it.params.any { p -> p.doc != null } }, "parameter KDoc reaches the catalog")
    assertTrue(all.any { "ExperimentalMaterial3Api" in it.optIn.joinToString() }, "an opt-in marker reaches the catalog")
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
