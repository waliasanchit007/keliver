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
 * commands as JSON ([SemanticsBlocks]). The canvas draws no semantics (they have no pixels).
 */
internal object HandModifiers {
  private const val TAG = 511

  /** The editor names of the modifiers whose wire element is semantics: the canvas skips them (nothing to draw). */
  val semanticsNames: Set<String> = setOf("semantics", "clearAndSetSemantics", "testTag")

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
  )
}
