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
 * read: role, content description, state description, text and editable text, the actions present (by name)
 * and custom actions (by label), toggleable and selected state, disabled, test tag, heading, traversal index
 * and group, error, max text length, content type and data type, sensitive data, progress range, password,
 * live region, pane title, hidden from accessibility and the collection info. SemanticsOracleCoverageTest
 * keeps this list complete: every SemanticsProperties and SemanticsActions key is either compared or ignored
 * with a reason.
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

  /** A compared property: its key and how a node's value is written (null: write nothing). */
  private class Prop<T>(val key: SemanticsPropertyKey<T>, val label: String, val render: (T) -> String? = { it.toString() }) {
    fun describe(c: SemanticsConfiguration): String? = c.getOrNull(key)?.let(render)?.let { "$label$it" }
  }

  /**
   * Every compared property of `SemanticsProperties`, in the order a node lists them. A property in neither this
   * list nor [IGNORED] fails `SemanticsOracleCoverageTest`, so a new Compose property cannot be skipped silently.
   */
  private val compared: List<Prop<*>> = listOf(
    Prop(SemanticsProperties.Role, "role="),
    Prop(SemanticsProperties.ContentDescription, "contentDescription="),
    Prop(SemanticsProperties.StateDescription, "stateDescription="),
    Prop(SemanticsProperties.Text, "text=") { list -> list.map { it.text }.toString() },
    Prop(SemanticsProperties.EditableText, "editableText=") { it.text },
    Prop(SemanticsProperties.ToggleableState, "toggleableState="),
    Prop(SemanticsProperties.Selected, "selected="),
    Prop(SemanticsProperties.Disabled, "") { "disabled" },
    Prop(SemanticsProperties.TestTag, "testTag="),
    Prop(SemanticsProperties.Heading, "") { "heading" },
    Prop(SemanticsProperties.TraversalIndex, "traversalIndex="),
    Prop(SemanticsProperties.Error, "error="),
    Prop(SemanticsProperties.MaxTextLength, "maxTextLength="),
    Prop(SemanticsProperties.ContentType, "contentType="),
    Prop(SemanticsProperties.ContentDataType, "contentDataType="),
    Prop(SemanticsProperties.IsSensitiveData, "isSensitiveData="),
    Prop(SemanticsProperties.ProgressBarRangeInfo, "progressBarRangeInfo=") { "${it.current} in ${it.range}, steps ${it.steps}" },
    Prop(SemanticsProperties.IsTraversalGroup, "isTraversalGroup="),
    Prop(SemanticsProperties.Password, "") { "password" },
    Prop(SemanticsProperties.LiveRegion, "liveRegion="),
    Prop(SemanticsProperties.PaneTitle, "paneTitle="),
    Prop(SemanticsProperties.HideFromAccessibility, "") { "hideFromAccessibility" },
    Prop(SemanticsProperties.CollectionInfo, "collectionInfo=") { "${it.rowCount} rows, ${it.columnCount} columns" },
    // MS4-45's remainder: the lambdas' answers now (a guest custom scroller's are the numbers it sent last).
    Prop(SemanticsProperties.VerticalScrollAxisRange, "verticalScrollAxisRange=") { "${it.value()} of ${it.maxValue()}, reverse ${it.reverseScrolling}" },
    Prop(SemanticsProperties.HorizontalScrollAxisRange, "horizontalScrollAxisRange=") { "${it.value()} of ${it.maxValue()}, reverse ${it.reverseScrolling}" },
    Prop(SemanticsProperties.CollectionItemInfo, "collectionItemInfo=") { "row ${it.rowIndex} span ${it.rowSpan}, column ${it.columnIndex} span ${it.columnSpan}" },
  )

  /** `SemanticsProperties` keys the oracle does not compare, each with why. Asserted exactly by `SemanticsOracleCoverageTest`. */
  val IGNORED: Map<String, String> = mapOf(
    "Focused" to "transient focus state: FocusTest and the host's focus tests cover it, and a sample's settled frame has none",
    "IsShowingTextSubstitution" to "set only by the platform's text-substitution feature, never by a sample",
    "IsEditable" to "derived from EditableText and SetText, which are compared",
    "TextSelectionRange" to "a cursor position inside a text field: transient, the pixel oracle sees a selection",
    "ImeAction" to "an IME option of a text field, on the keyboard side: the host's text-field tests cover it",
    "InputText" to "a test-only input hook, not set by a sample",
    "InvisibleToUser" to "deprecated alias of HideFromAccessibility, which is compared",
    "IndexForKey" to "a lazy list's key lookup (an action-like hook); the lazy-list tests cover it",
    "SelectableGroup" to "a grouping hint for accessibility services; a selectable's Selected, Role and OnClick are compared",
    "IsContainer" to "deprecated, replaced by IsTraversalGroup, which is compared",
    "IsDialog" to "set only by a platform Dialog window, which a sample does not open",
    "IsPopup" to "set only by a platform Popup window, which a sample does not open",
    "LinkTestMarker" to "a test marker of links in text, not set by a sample",
    "Shape" to "a visual clip hint for accessibility; the pixel oracle sees the shape",
    "FillableData" to "the value an autofill service fills in at run time, not a static property; ContentType and ContentDataType are compared",
    "InputTextSuggestionState" to "an IME suggestion state of a text field, on the keyboard side",
    "TextCompositionRange" to "an IME composition range inside a text field: transient",
    "TextEntryKey" to "a text field's entry hook, not set by a sample",
    "TextSubstitution" to "set only by the platform's text-substitution feature, never by a sample",
  )

  /** `SemanticsActions` keys the oracle does not list by name, each with why. Asserted exactly. */
  val IGNORED_ACTIONS: Map<String, String> = mapOf(
    "GetTextLayoutResult" to "a query returning a layout, not a user action; text layout is the pixel oracle's",
    "ScrollByOffset" to "the scroll-by-offset variant of ScrollBy, which is compared",
    "InsertTextAtCursor" to "a test and accessibility-service hook, not set by a sample",
    "SetTextSubstitution" to "set only by the platform's text-substitution feature",
    "ShowTextSubstitution" to "set only by the platform's text-substitution feature",
    "ClearTextSubstitution" to "set only by the platform's text-substitution feature",
    "GetScrollViewportLength" to "a query for the viewport's length, not a user action; layout is the pixel oracle's",
    "OnAutofillText" to "an autofill service's hook; ContentType and ContentDataType are compared",
    "OnFillData" to "an autofill service's hook; ContentType and ContentDataType are compared",
  )

  /** The key names of the actions listed in a node's `actions=[...]`. */
  val ACTION_NAMES: List<String> get() = actions.map { it.second.name }

  /** The names of the compared `SemanticsProperties` keys. */
  val COMPARED_NAMES: List<String> get() = compared.map { it.key.name }

  private fun properties(c: SemanticsConfiguration): String {
    val parts = mutableListOf<String>()
    for (p in compared) p.describe(c)?.let { parts += it }
    val present = actions.filter { (_, key) -> key in c }.map { it.first }
    if (present.isNotEmpty()) parts += "actions=$present"
    // Custom actions: their labels (the actions' lambdas are not comparable).
    c.getOrNull(SemanticsActions.CustomActions)?.let { list -> parts += "customActions=${list.map { it.label }}" }
    return if (parts.isEmpty()) "(node)" else parts.joinToString(", ")
  }

  /**
   * EVERY line where two descriptions differ (joined with " | "), so a listed difference is exact: a second
   * difference in the same sample changes the text. Empty when they are equal.
   */
  fun difference(native: String, guest: String): String {
    if (native == guest) return ""
    val a = native.lines()
    val b = guest.lines()
    return (0 until maxOf(a.size, b.size)).filter { a.getOrNull(it) != b.getOrNull(it) }.joinToString(" | ") { i ->
      "line ${i + 1}: native `${a.getOrNull(i)?.trim() ?: "(none)"}`, guest `${b.getOrNull(i)?.trim() ?: "(none)"}`"
    }
  }
}
