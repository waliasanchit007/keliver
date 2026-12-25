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

import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.PropKind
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
 * MS4-53 slice 2: the shared reader ([ComposeWidgetCatalog], portal-core) over the product groups'
 * packaged editor metadata (what `GET /compose-catalog` serves), and the app's group set
 * ([ComposeCatalog.appGroupDocuments]). The snapshot (`src/test/resources/compose-widget-catalog-snapshot.txt`)
 * fails when what the editor would be offered changes; update it by deleting it and running this test
 * once (it writes the file, then fails to say so).
 */
class ComposeWidgetCatalogSnapshotTest {
  private val packaged: String by lazy {
    javaClass.getResourceAsStream("/compose-editor/catalog.json")!!.bufferedReader().use { it.readText() }
  }
  private val reader by lazy { ComposeWidgetCatalog.parseCatalog(packaged) }
  private val recognizer by lazy { ComposeCatalog.parse(*Json.parseToJsonElement(packaged).jsonArray.map { it.toString() }.toTypedArray()) }

  @Test fun theReaderKnowsWhatTheRecognizerKnows() {
    assertEquals(listOf("core", "coil", "material3-pickers", "material3-overlays"), reader.groups)
    assertEquals(recognizer.widgets.map { it.type }, reader.widgets.map { it.type })
    assertEquals(recognizer.modifiers.map { it.key }, reader.modifiers.map { it.name })
    for (w in recognizer.widgets) {
      val spec = reader.widgetSpec(w.type)!!
      assertEquals(w.group, spec.category)
      assertEquals(w.slots.isNotEmpty() || w.params.any { it.kind == LAZY_CONTENT }, spec.acceptsChildren, w.type)
      assertEquals(w.params.filter { it.kind == "event" }.map { it.name }, spec.events, w.type)
      // Every parameter is a prop, a slot, an event, the modifier, or one the generator cannot express.
      val notProps = setOf("modifier", "slot", LAZY_CONTENT, "event", "unsupported")
      assertEquals(w.params.filter { it.kind !in notProps }.map { it.name }, spec.props.map { it.name }, w.type)
    }
  }

  @Test fun everyComposeKindIsUsedByTheProductGroups() {
    val kinds = (reader.widgets.flatMap { it.props } + reader.modifiers.flatMap { it.props }).map { it.kind }.toSet()
    for (k in listOf(PropKind.Dp, PropKind.TextUnit, PropKind.Shape, PropKind.Alignment, PropKind.Arrangement, PropKind.Icon, PropKind.Code)) {
      assertTrue(k in kinds, "$k")
    }
    // A RowScope modifier is offered under Row (its single content slot gives the scope).
    val weight = reader.modifierEntries.first { it.name == "weight" && it.scope == "dev.keliver.compose.foundation.layout.RowScope" }
    val row = reader.widgetEntries.first { it.guest == "dev.keliver.compose.foundation.layout.Row" && it.singleContentSlot != null }
    assertTrue(row.type in reader.modifierSpec(weight.key)!!.scopes)
  }

  /**
   * M2 (review of slice 2): for every widget slot that gives a scope, the reader offers a scoped modifier
   * under that slot exactly when the recognizer resolves the modifier's scope there (the recognizer's
   * `<owner>/<slot>` parent, ComposeSyntax.scopeOf), so a document typed with the reader never carries a
   * modifier the recognizer would read under another tag.
   */
  @Test fun scopedModifiersAreOfferedWhereTheRecognizerResolvesThem() {
    val scoped = reader.modifierEntries.filter { it.scope != null }
    assertTrue(scoped.size > 10, "the product groups have scoped modifiers")
    var checked = 0
    for (w in recognizer.widgets) {
      val single = w.singleContentSlot
      val slots = if (single != null) listOf(single to w.type) else w.slots.map { it to ComposeWidgetCatalog.slotScopeKey(w.type, it.name) }
      for ((slot, parent) in slots) {
        for (m in scoped) {
          val offered = parent in reader.modifierSpec(m.key)!!.scopes
          assertEquals(m.scope == slot.scope, offered, "${m.key} (${m.scope}) under ${w.type}'s ${slot.name} (${slot.scope})")
          checked++
        }
      }
    }
    assertTrue(checked > 1000, "checked $checked pairs")
    // A modifier name with one tag per scope (`weight`, `align`) resolves to exactly one tag under a given slot.
    for (name in listOf("weight", "align")) {
      for (w in recognizer.widgets) {
        if (w.singleContentSlot == null) continue
        val offered = scoped.filter { it.name == name && w.type in reader.modifierSpec(it.key)!!.scopes }
        assertTrue(offered.size <= 1, "$name under ${w.type}: ${offered.map { it.key }}")
      }
    }
  }

  @Test fun snapshot() {
    val text = buildString {
      for (w in reader.widgets) {
        append("W ").append(w.type).append(" [").append(w.category).append(']')
        if (w.acceptsChildren) append(" children")
        if (w.events.isNotEmpty()) append(" events=").append(w.events.joinToString(","))
        appendLine()
        for (p in w.props) append("  ").append(p.name).append(": ").append(p.kind).append(" (").append(reader.widgetPropSourceType(w.type, p.name)).appendLine(')')
        if (w.sampleProps.isNotEmpty()) append("  sample ").appendLine(w.sampleProps)
      }
      for (m in reader.modifiers) {
        append("M ").append(m.name).append(" .").append(m.extension)
        if (m.scopes.isNotEmpty()) append(" scopes=").append(m.scopes.joinToString(","))
        appendLine()
        m.props.forEachIndexed { i, p -> append("  ").append(p.name).append(": ").append(p.kind).append(" (").append(m.argTypes[i]).appendLine(')') }
      }
    }
    val file = File("src/test/resources/compose-widget-catalog-snapshot.txt")
    if (!file.isFile) {
      file.parentFile.mkdirs()
      file.writeText(text)
      error("snapshot written to ${file.path}: review it and rerun")
    }
    assertEquals(file.readText(), text, "what the editor is offered changed: delete compose-widget-catalog-snapshot.txt, rerun, review the diff")
  }

  @Test fun theAppsGroupSet() {
    fun groups(json: String) = Json.parseToJsonElement(json).jsonArray.map { it.jsonObject["group"]!!.jsonPrimitive.content }
    assertEquals(listOf("core", "coil"), groups(ComposeCatalog.appGroupDocuments(packaged, null)))
    assertEquals(listOf("core", "coil"), groups(ComposeCatalog.appGroupDocuments(packaged, ComposeCatalog.DEFAULT_APP_GROUPS)))
    assertEquals(listOf("core", "material3-overlays"), groups(ComposeCatalog.appGroupDocuments(packaged, listOf("material3-overlays", "core"))))
    val withPickers = ComposeCatalog.appGroupDocuments(packaged, ComposeCatalog.DEFAULT_APP_GROUPS + "material3-pickers")
    assertTrue(ComposeWidgetCatalog.parseCatalog(withPickers).widgets.any { it.type.startsWith("dev.keliver.compose.material3.TimeInput#") })
    assertTrue(ComposeWidgetCatalog.parseCatalog(ComposeCatalog.appGroupDocuments(packaged, null)).widgets.none { it.type.startsWith("dev.keliver.compose.material3.TimeInput#") })
    // icons-extended carries no metadata, so it is accepted and adds nothing.
    assertEquals(listOf("core"), groups(ComposeCatalog.appGroupDocuments(packaged, listOf("core", "icons-extended"))))
    assertFailsWith<IllegalArgumentException> { ComposeCatalog.appGroupDocuments(packaged, listOf("core", "unknown")) }
    assertFailsWith<IllegalArgumentException> { ComposeCatalog.appGroupDocuments(packaged, listOf("core", "coil", "core")) }
    assertFailsWith<IllegalArgumentException> { ComposeCatalog.appGroupDocuments(packaged, listOf("coil")) }
  }
}
