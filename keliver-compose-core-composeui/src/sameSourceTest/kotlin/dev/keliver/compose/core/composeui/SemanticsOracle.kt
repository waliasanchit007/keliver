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
package dev.keliver.compose.core.composeui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull

/**
 * MS4-05b, the semantics oracle beside the pixel one: a sample's UNMERGED semantics tree, below the harness's
 * wrapper, as one canonical text a native and a guest rendering can be compared by (both are Compose UI in
 * the same process, so both trees are read the same way). Structure-matched: one line per node, indented by
 * depth, children in order; a node lists only the properties it sets, of the ones accessibility and tests
 * read: role, content description, state description, text and editable text, the actions present (by name),
 * toggleable and selected state, disabled, test tag, heading and traversal index.
 *
 * Layout and bounds are the pixel oracle's, not this one's.
 */
internal object SemanticsOracle {
  /** The wrapper's test tag on both sides: its node is the root of what is compared, and is not itself described. */
  const val CONTENT_TAG = "semantics-content"

  fun describe(root: SemanticsNode): String = buildString {
    fun visit(node: SemanticsNode, depth: Int) {
      append("  ".repeat(depth)).append(properties(node.config)).append('\n')
      for (child in node.children) visit(child, depth + 1)
    }
    for (child in root.children) visit(child, 0)
  }

  private val actions: List<Pair<String, SemanticsPropertyKey<*>>> = listOf(
    "OnClick" to SemanticsActions.OnClick,
    "OnLongClick" to SemanticsActions.OnLongClick,
    "ScrollBy" to SemanticsActions.ScrollBy,
    "ScrollToIndex" to SemanticsActions.ScrollToIndex,
    "SetProgress" to SemanticsActions.SetProgress,
    "SetText" to SemanticsActions.SetText,
    "SetSelection" to SemanticsActions.SetSelection,
    "OnImeAction" to SemanticsActions.OnImeAction,
    "CopyText" to SemanticsActions.CopyText,
    "CutText" to SemanticsActions.CutText,
    "PasteText" to SemanticsActions.PasteText,
    "Expand" to SemanticsActions.Expand,
    "Collapse" to SemanticsActions.Collapse,
    "Dismiss" to SemanticsActions.Dismiss,
    "RequestFocus" to SemanticsActions.RequestFocus,
    "PageUp" to SemanticsActions.PageUp,
    "PageDown" to SemanticsActions.PageDown,
    "PageLeft" to SemanticsActions.PageLeft,
    "PageRight" to SemanticsActions.PageRight,
    "CustomActions" to SemanticsActions.CustomActions,
  )

  private fun properties(c: SemanticsConfiguration): String {
    val parts = mutableListOf<String>()
    c.getOrNull(SemanticsProperties.Role)?.let { parts += "role=$it" }
    c.getOrNull(SemanticsProperties.ContentDescription)?.let { parts += "contentDescription=$it" }
    c.getOrNull(SemanticsProperties.StateDescription)?.let { parts += "stateDescription=$it" }
    c.getOrNull(SemanticsProperties.Text)?.let { list -> parts += "text=${list.map { it.text }}" }
    c.getOrNull(SemanticsProperties.EditableText)?.let { parts += "editableText=${it.text}" }
    c.getOrNull(SemanticsProperties.ToggleableState)?.let { parts += "toggleableState=$it" }
    c.getOrNull(SemanticsProperties.Selected)?.let { parts += "selected=$it" }
    if (SemanticsProperties.Disabled in c) parts += "disabled"
    c.getOrNull(SemanticsProperties.TestTag)?.let { parts += "testTag=$it" }
    if (SemanticsProperties.Heading in c) parts += "heading"
    c.getOrNull(SemanticsProperties.TraversalIndex)?.let { parts += "traversalIndex=$it" }
    val present = actions.filter { (_, key) -> key in c }.map { it.first }
    if (present.isNotEmpty()) parts += "actions=$present"
    return if (parts.isEmpty()) "(node)" else parts.joinToString(", ")
  }

  /** The first lines where two descriptions differ, for a failure message; empty when they are equal. */
  fun difference(native: String, guest: String): String {
    if (native == guest) return ""
    val a = native.lines()
    val b = guest.lines()
    val i = (0 until maxOf(a.size, b.size)).first { a.getOrNull(it) != b.getOrNull(it) }
    return "line ${i + 1}: native `${a.getOrNull(i)?.trim() ?: "(none)"}`, guest `${b.getOrNull(i)?.trim() ?: "(none)"}`"
  }
}
