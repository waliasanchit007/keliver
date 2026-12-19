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
package dev.keliver.portal.document

import dev.keliver.portal.LOGIC_NODE_TYPES
import dev.keliver.portal.WidgetCatalog

/**
 * MS4-30 (MS4-53 precondition (b)): which grammar a document is in, read from its node types, because the wire does not carry the
 * catalog ([UiDocument.decode]). A generated screen's widgets are `<guest fq>#<lock tag>`; a legacy screen's are bare names.
 */
public enum class DocumentKind {
  /** A `<fq>#<tag>` widget is in it: typed against the generated catalog (`ComposeWidgetCatalog`). */
  Generated,

  /** Only legacy widgets: typed against the legacy catalog. */
  Legacy,

  /** No widget of either kind (empty, only app components or RawCode): the caller's default decides. */
  Neutral,
}

/** [root]'s [DocumentKind]. A screen that mixes the two is [DocumentKind.Generated] (the canvas does not draw a mix: decision 7). */
public fun documentKindOf(root: DocNode): DocumentKind {
  var generated = false
  var legacy = false
  fun walk(n: DocNode) {
    if (n !is DocNode.Widget) return
    when {
      n.synthetic || n.type in LOGIC_NODE_TYPES || n.type.startsWith("slot:") || n.type.startsWith("lazy:") -> {}
      '#' in n.type && n.type.substringBefore('#').contains('.') -> generated = true
      else -> legacy = true
    }
    n.children.forEach(::walk)
  }
  walk(root)
  return when {
    generated -> DocumentKind.Generated
    legacy -> DocumentKind.Legacy
    else -> DocumentKind.Neutral
  }
}

/**
 * This document typed against the catalog of its own kind: [generated] for a generated screen, [legacy] for a legacy one, and
 * [neutral] (a [DocumentKind.Generated] or [DocumentKind.Legacy] answer) for a document with no widget. A generated screen with no
 * generated catalog yet (a relay older than `/compose-catalog`) is typed against [WidgetCatalog.Empty], never against legacy's.
 */
public fun UiDocument.typedByItsKind(generated: WidgetCatalog?, legacy: WidgetCatalog, neutral: DocumentKind): UiDocument {
  val kind = documentKindOf(root).let { if (it == DocumentKind.Neutral) neutral else it }
  return copy(catalog = if (kind == DocumentKind.Generated) generated ?: WidgetCatalog.Empty else legacy)
}
