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
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.LOGIC_NODE_TYPES
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocumentKind
import dev.keliver.portal.document.documentKindOf
import dev.keliver.portal.isValidUnder

/*
 * MS4-30 slice 3 (remainder): inserting a NEW generated widget, adding a modifier element and wiring an event handler, and the
 * catalog each document is typed against. Pure functions over the document and the generated metadata (no DOM), used by the
 * palette and the inspector in Portal.kt and EditorComposeInspector.kt.
 */

/**
 * Whether the document at [root] is a generated (Compose-shaped) screen: it holds a `<fq>#<tag>` widget. A screen with only legacy
 * widgets is legacy; one with neither (empty, only app components or RawCode) is generated unless the editor has legacy plugged in
 * ([legacyPlugged]): the published editor has no legacy grammar, and the in-repo dogfood keeps its legacy default.
 */
internal fun documentIsGenerated(root: DocNode?, legacyPlugged: Boolean): Boolean =
  when (if (root == null) DocumentKind.Neutral else documentKindOf(root)) {
    DocumentKind.Generated -> true
    DocumentKind.Legacy -> false
    DocumentKind.Neutral -> !legacyPlugged
  }

/** The kind a document with no widget takes: generated unless legacy is plugged in. */
internal fun neutralKind(legacyPlugged: Boolean): DocumentKind = if (legacyPlugged) DocumentKind.Legacy else DocumentKind.Generated

/** Whether the app has the icons-core group (the `Icons.Filled.Add` placeholder needs it); no header = every group. */
internal fun composeIconsAvailable(appGroups: List<String>?): Boolean = appGroups == null || "icons-core" in appGroups

/** The Bindings actions a handler can call without a value: the screen's actions that take no parameter. */
internal fun argumentFreeActions(contract: Contract): List<String> = contract.actions.filter { it !in contract.actionParams }

/**
 * [handle] and its ancestors as the keys a scope is given under, innermost first: a widget by its type, a `slot:<name>` node by
 * `<owner>/slot:<name>` ([ComposeWidgetCatalog.slotScopeKey]); `Condition`/`Repeat` are looked through (they give no scope).
 */
internal fun scopeKeysFrom(root: DocNode?, handle: Long): List<String> {
  val keys = mutableListOf<String>()
  var n = findDocNode(root, handle) as? DocNode.Widget
  while (n != null) {
    val up = docParentOf(root, n.handle.v)
    if (!n.synthetic && n.type !in LOGIC_NODE_TYPES) {
      keys += if (n.type.startsWith("slot:") && up != null) ComposeWidgetCatalog.slotScopeKey(up.type, n.type.removePrefix("slot:")) else n.type
    }
    n = up
  }
  return keys
}

/** One palette row: a widget overload, its label and KDoc. */
internal class PaletteRow(val entry: ComposeWidgetCatalog.Entry, val label: String, val title: String)

/** The palette's sections, one per group in the catalog's order. */
internal class PaletteSection(val group: String, val rows: List<PaletteRow>)

/**
 * The generated widgets the palette offers for insertion into content whose enclosing nodes are [ancestors] (innermost first),
 * filtered by [query] (a part of the name or the guest name), by group, each with its KDoc. A widget that is a scope extension
 * (`RowScope.NavigationBarItem`) is offered only where an enclosing node gives its scope (the canvas's `ScopeChain` rule);
 * overloads of one name are told apart by their required parameters (`Text(text)`).
 */
internal fun paletteSections(
  catalog: ComposeWidgetCatalog,
  ancestors: List<String>,
  query: String,
  /** The app's group set from the relay's `X-Keliver-Compose-Groups` header; null = no header = every group the catalog holds. */
  appGroups: List<String>? = null,
): List<PaletteSection> {
  val q = query.trim().lowercase()
  val sameName = catalog.widgetEntries.groupBy { it.guest }
  return catalog.groups.filter { appGroups == null || it in appGroups }.mapNotNull { group ->
    val rows = catalog.offeredUnder(ancestors)
      .filter { it.group == group }
      .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.guest.lowercase().contains(q) }
      .map { e -> PaletteRow(e, paletteLabel(e, sameName.getValue(e.guest).size > 1), paletteTitle(e)) }
    if (rows.isEmpty()) null else PaletteSection(group, rows)
  }
}

private fun paletteLabel(e: ComposeWidgetCatalog.Entry, overloaded: Boolean): String {
  if (!overloaded) return e.name
  val required = e.params.filter { it.kind != "modifier" && it.default == null && !it.optional }.joinToString { it.name }
  return "${e.name}($required)"
}

private fun paletteTitle(e: ComposeWidgetCatalog.Entry): String = buildString {
  append(e.guest.substringAfterLast('.'))
  e.receiverScope?.let { append(" · extends ").append(it.substringAfterLast('.')) }
  e.doc?.let { append("\n").append(it) }
  if (e.optIn.isNotEmpty()) append("\nOpt-in: ").append(e.optIn.joinToString { it.substringAfterLast('.') })
  append("\nClick: add after the selection (or inside it). Drag: drop it where the line shows")
}

/**
 * The modifier elements [node] may take: every generated modifier whose scope its parent gives (a top-level modifier is valid
 * anywhere; `weight` only under a `RowScope`/`ColumnScope` content), one per overload.
 */
internal fun modifiersOffered(catalog: ComposeWidgetCatalog, root: DocNode?, node: DocNode.Widget): List<ComposeWidgetCatalog.Entry> {
  val parentKey = scopeKeysFrom(root, node.handle.v).getOrNull(1)
  return catalog.modifierEntries.filter { m -> catalog.modifierSpec(m.key)?.isValidUnder(parentKey) ?: true }
}

/** A modifier overload's label: `padding(all)`; the required parameters tell the overloads apart. */
internal fun modifierLabel(e: ComposeWidgetCatalog.Entry): String =
  ".${e.name}(" + e.params.filter { it.default == null }.joinToString { it.name } + ")" + (e.scope?.let { " · ${it.substringAfterLast('.')}" } ?: "")
