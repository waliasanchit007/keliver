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

/**
 * MS4-17i (docs/COMPOSE_GENERATOR_DESIGN.md §34): the core group's modifiers the guest writes by hand around a recorded
 * element, so the generator's editor metadata does not list them: `Modifier.semantics { … }`, `clearAndSetSemantics { … }` and
 * `testTag(…)`. All three travel as the one wire element `ExtraSemantics` (tag 511, `block`, `mergeDescendants`, `clear`),
 * which is why they share its tag: an editor key is `<name>#<tag>`, so the names keep them apart.
 *
 * `semantics` and `clearAndSetSemantics` take a `properties` block of kind `block`: its value is the block's recorded
 * commands as JSON ([SemanticsBlocks]). The canvas draws no semantics (they have no pixels). `testTag` and
 * `clearAndSetSemantics` are not in 511's wire shape (`testTag(tag)`; `clearAndSetSemantics` is `semantics` with `clear`
 * implied by the name): MS4-30 needs a name-to-wire mapping.
 */
internal object HandModifiers {
  private const val TAG = 511

  private fun entry(name: String, pkg: String, vararg params: ComposeCatalog.Param) = ComposeCatalog.Entry(
    name = name,
    guest = "$pkg.$name",
    tag = TAG,
    scope = null,
    params = params.toList(),
    group = "core",
    doc = null,
  )

  private fun param(name: String, kind: String, type: String, default: String? = null) =
    ComposeCatalog.Param(name, kind, type, false, default, null, false)

  val entries: List<ComposeCatalog.Entry> = listOf(
    entry(
      "semantics",
      SemanticsBlocks.PKG,
      param("mergeDescendants", "boolean", "kotlin.Boolean", default = "false"),
      param("properties", "block", SemanticsBlocks.BLOCK_TYPE),
    ),
    entry("clearAndSetSemantics", SemanticsBlocks.PKG, param("properties", "block", SemanticsBlocks.BLOCK_TYPE)),
    entry("testTag", "dev.keliver.compose.ui.platform", param("tag", "string", "kotlin.String")),
    // NF5 B4c: keliver-nav's `Modifier.revealsPrepared(kind)`. Not a wire element of its own (the guest's composable turns it
    // into the entry's kind marker), so its tag is a placeholder that keeps it apart from the others; the editor keeps the
    // marker where it stands in the chain and its argument as written (a bare name).
    ComposeCatalog.Entry(
      name = REVEALS_PREPARED,
      guest = "dev.keliver.nav.core.$REVEALS_PREPARED",
      tag = REVEALS_TAG,
      scope = null,
      params = listOf(param("kind", KIND_REF, "kotlin.String")),
      group = "core",
      doc = null,
    ),
  )

  const val REVEALS_PREPARED = "revealsPrepared"
  private const val REVEALS_TAG = 520

  /** The param kind of a kind's NAME (`OrderKind`): kept as written, never a literal. */
  const val KIND_REF = "kindref"
}
