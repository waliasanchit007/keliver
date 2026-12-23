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
@file:Suppress("unused")

package dev.keliver.compose.ui.semantics

import dev.keliver.calls.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.autofill.FillableData
import dev.keliver.compose.ui.autofill.fillableDataOf

/*
 * MS4-45 slice 2 (docs/COMPOSE_GENERATOR_DESIGN.md §34): the semantics ACTIONS, written by hand (the generator's
 * `excluded` list leaves them out): `onClick`, `onLongClick`, `customActions`, the scroll, page, text and fill
 * actions of Compose's `SemanticsPropertyReceiver`.
 *
 * K13: the lambdas stay in the guest. The host offers each action on its semantics node, answers `true` at once
 * and sends the action to the guest as an event (a word list, then the modifier's handle: the action's position,
 * the 16-bit hash of its kind and label, then its arguments). The Boolean a guest's lambda returns is DROPPED (the accessibility service has already been
 * told "done"). So an action the guest cannot perform must be LEFT OUT of the block: build the block from state
 * (`if (canPageDown) pageDown { … }`), as a native screen would answer `false`.
 *
 * Left out (no guest mirror, listed in KNOWN_BUGS U54): `getTextLayoutResult`, `scrollByOffset`,
 * `getScrollViewportLength`, `indexForKey` (the host asks the guest and needs the answer in the same call),
 * `onImeAction` (its `ImeAction` argument; permanent gaps for 0.5.0, K13 and U54). The scroll axis ranges
 * (MS4-45's remainder) are in, as numbers the guest evaluates (see [ScrollAxisRange]).
 */

/** One action (or the fill data) a block set: [kind] names Compose's member, [label] is its optional label. */
internal class SemanticsActionEntry(
  val kind: String,
  val label: String?,
  /** Called with the host's event words after the action's position; null for an entry the host does not call back (`fillableData`, an action set to null). */
  val handler: ((ActionWords) -> Unit)?,
  /** `fillableData`'s text. */
  val text: String? = null,
  /** The action was given a null lambda (Compose then holds the action with no handler). */
  val nullAction: Boolean = false,
) {
  /** What the host sends after the position, so a shifted list cannot run another action ([semanticsActionHash]). */
  val hash: Int = semanticsActionHash(kind, label)
}

/**
 * The 16-bit identity of an action on the wire: FNV-1a over `kind`, a NUL and `label`, folded to 16 bits. The host
 * computes the same (keliver-compose-core-composeui's `Semantics.kt`); both are part of the frozen event payload.
 */
internal fun semanticsActionHash(kind: String, label: String?): Int {
  var h = 0x811C9DC5.toInt()
  for (c in kind + "\u0000" + label.orEmpty()) h = (h xor c.code) * 16777619
  return (h xor (h ushr 16)) and 0xFFFF
}

/** The host's words for an action's arguments: 16-bit halves for numbers, a length then one UTF-16 unit per word for text. */
internal class ActionWords(private val words: IntArray, private var at: Int) {
  fun int(): Int {
    val high = words.getOrElse(at++) { 0 }
    val low = words.getOrElse(at++) { 0 }
    return (high shl 16) or (low and 0xFFFF)
  }

  fun float(): Float = Float.fromBits(int())
  fun boolean(): Boolean = words.getOrElse(at++) { 0 } != 0

  fun string(): String {
    val n = words.getOrElse(at++) { 0 }
    return buildString(n) { repeat(n) { append(words.getOrElse(at++) { 0 }.toChar()) } }
  }

  fun annotated(): AnnotatedString = dev.keliver.calls.compose.ui.text.AnnotatedString(string())
}

/** The actions of the block that is running, in the order set; a kind set again replaces the earlier one (Compose's map does). */
internal class SemanticsActionRecording(val scope: SemanticsPropertyReceiver) {
  val entries = ArrayList<SemanticsActionEntry>()

  /** The scroll axis ranges the block set (MS4-45's remainder): evaluated by [dev.keliver.compose.ui.semantics.semantics] after the block. */
  var horizontalRange: ScrollAxisRange? = null
  var verticalRange: ScrollAxisRange? = null

  fun set(entry: SemanticsActionEntry) {
    if (entry.kind == CUSTOM) entries.removeAll { it.kind == CUSTOM } else entries.removeAll { it.kind == entry.kind }
    entries += entry
  }

  /** The entries' wire: `[{"k":kind,"l":label,"n":true,"t":text}]`; an entry's position is its action number.
   *
   * @form semantics-actions v1
   */
  fun toJson(): String = buildString {
    append('[')
    entries.forEachIndexed { i, e ->
      if (i > 0) append(',')
      append("{\"k\":").append(quote(e.kind))
      if (e.label != null) append(",\"l\":").append(quote(e.label))
      if (e.nullAction) append(",\"n\":true")
      if (e.text != null) append(",\"t\":").append(quote(e.text))
      append('}')
    }
    append(']')
  }

  /**
   * Runs the action the host sent: [words] are its position, the 16-bit hash of its kind and label
   * ([semanticsActionHash]), then its arguments. The host built its node from the list it last received, and the guest
   * may have recomposed since, so the position can now name another action: the entry at the position runs only when
   * its hash matches; else the first entry with the hash runs (the list shifted); else the event is DROPPED (the action
   * is gone), and said once.
   */
  fun dispatch(words: IntArray) {
    if (words.size < 2) return
    val position = words[0]
    val hash = words[1]
    val entry = entries.getOrNull(position)?.takeIf { it.hash == hash } ?: entries.firstOrNull { it.hash == hash }
    if (entry == null) {
      if (!droppedSaid) {
        droppedSaid = true
        println("keliver: a semantics action event arrived for an action the guest no longer offers; dropped (the list changed before the host applied it).")
      }
      return
    }
    entry.handler?.invoke(ActionWords(words, 2))
  }

  companion object {
    const val CUSTOM = "custom"

    private var droppedSaid = false

    /** The recording of the block that is running; blocks do not nest and the guest is single-threaded. */
    var current: SemanticsActionRecording? = null

    private fun quote(s: String): String = buildString {
      append('"')
      for (c in s) {
        when {
          c == '"' -> append("\\\"")
          c == '\\' -> append("\\\\")
          c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
          else -> append(c)
        }
      }
      append('"')
    }
  }
}

private fun SemanticsPropertyReceiver.register(
  kind: String,
  label: String?,
  hasAction: Boolean,
  handler: ((ActionWords) -> Unit)?,
) {
  val recording = SemanticsActionRecording.current
  check(recording != null && recording.scope === this) { "Keliver: `$kind` is only available inside a Modifier.semantics {} or clearAndSetSemantics {} block." }
  recording.set(SemanticsActionEntry(kind, label, if (hasAction) handler else null, nullAction = !hasAction))
}

/** Compose's `CustomAccessibilityAction`: a named action in the accessibility service's actions menu. See K13 in the file header: [action]'s result is dropped. */
public class CustomAccessibilityAction(public val label: String, public val action: () -> Boolean)

/** `customActions = listOf(CustomAccessibilityAction(label) { … })`; each is sent to the guest as an event (the result is dropped: K13). A second assignment replaces the first. */
public var SemanticsPropertyReceiver.customActions: List<CustomAccessibilityAction>
  @Deprecated("Keliver: `SemanticsPropertyReceiver.customActions` cannot be read in the guest: it is a setter.", level = DeprecationLevel.ERROR)
  get() = kotlin.error("not readable")
  set(value) {
    val recording = SemanticsActionRecording.current
    check(recording != null && recording.scope === this) { "Keliver: `customActions` is only available inside a semantics block." }
    recording.entries.removeAll { it.kind == SemanticsActionRecording.CUSTOM }
    for (a in value) recording.entries += SemanticsActionEntry(SemanticsActionRecording.CUSTOM, a.label, { _ -> a.action() })
  }

/** `fillableData = FillableData.createFromText(text)`: the data an autofill service may fill in (text only; see KNOWN_BUGS U54). */
public var SemanticsPropertyReceiver.fillableData: FillableData
  @Deprecated("Keliver: `SemanticsPropertyReceiver.fillableData` cannot be read in the guest: it is a setter.", level = DeprecationLevel.ERROR)
  get() = kotlin.error("not readable")
  set(value) {
    val recording = SemanticsActionRecording.current
    check(recording != null && recording.scope === this) { "Keliver: `fillableData` is only available inside a semantics block." }
    recording.set(SemanticsActionEntry("fillableData", null, null, text = value.textValue?.toString() ?: ""))
  }

/**
 * Compose's `ScrollAxisRange`: where a custom scroller is on one axis, for TalkBack's and VoiceOver's "scroll forward/backward"
 * and their scroll position announcements. MS4-45's remainder (§34): [value] and [maxValue] are lambdas the accessibility
 * service reads on the host, synchronously (K13), so the guest evaluates both where the semantics block is written (a state
 * they read recomposes that writer) and sends the numbers; the host's lambdas return the LAST numbers it received, a frame
 * behind the guest's state. A scroller whose position is a host-backed scroll state (`verticalScroll(rememberScrollState())`,
 * the lazy lists) needs none of this: Compose's own modifier sets the range on the host.
 */
public class ScrollAxisRange(
  public val value: () -> Float,
  public val maxValue: () -> Float,
  public val reverseScrolling: Boolean = false,
)

/** `horizontalScrollAxisRange = ScrollAxisRange({ offset }, { max })`: see [ScrollAxisRange]. Pair it with `scrollBy { x, y -> … }`. */
public var SemanticsPropertyReceiver.horizontalScrollAxisRange: ScrollAxisRange
  @Deprecated("Keliver: `SemanticsPropertyReceiver.horizontalScrollAxisRange` cannot be read in the guest: it is a setter.", level = DeprecationLevel.ERROR)
  get() = kotlin.error("not readable")
  set(value) {
    val recording = SemanticsActionRecording.current
    check(recording != null && recording.scope === this) { "Keliver: `horizontalScrollAxisRange` is only available inside a semantics block." }
    recording.horizontalRange = value
  }

/** `verticalScrollAxisRange = ScrollAxisRange({ offset }, { max })`: see [ScrollAxisRange]. */
public var SemanticsPropertyReceiver.verticalScrollAxisRange: ScrollAxisRange
  @Deprecated("Keliver: `SemanticsPropertyReceiver.verticalScrollAxisRange` cannot be read in the guest: it is a setter.", level = DeprecationLevel.ERROR)
  get() = kotlin.error("not readable")
  set(value) {
    val recording = SemanticsActionRecording.current
    check(recording != null && recording.scope === this) { "Keliver: `verticalScrollAxisRange` is only available inside a semantics block." }
    recording.verticalRange = value
  }

/** `toggleableState = ToggleableState.On` (with `role = Role.Checkbox` on a merged custom row): the node's tri-state. */
public var SemanticsPropertyReceiver.toggleableState: dev.keliver.compose.ui.state.ToggleableState
  @Deprecated("Keliver: `SemanticsPropertyReceiver.toggleableState` cannot be read in the guest: it is a setter.", level = DeprecationLevel.ERROR)
  get() = kotlin.error("not readable")
  set(value) {
    val recording = SemanticsActionRecording.current
    check(recording != null && recording.scope === this) { "Keliver: `toggleableState` is only available inside a semantics block." }
    recording.set(SemanticsActionEntry("toggleableState", null, null, text = value.name))
  }

// Actions with no arguments. Each answer is dropped (K13): leave the action out when the guest cannot perform it.

/** `onClick(label) { … }`: the accessibility "click". The host answers `true` at once; [action]'s result is dropped (K13). */
public fun SemanticsPropertyReceiver.onClick(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("onClick", label, action)

/** `onLongClick(label) { … }`: see [onClick]. */
public fun SemanticsPropertyReceiver.onLongClick(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("onLongClick", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.expand(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("expand", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.collapse(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("collapse", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.dismiss(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("dismiss", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.requestFocus(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("requestFocus", label, action)

/** See [onClick]. Compose answers `false` at a list's edge: leave the action out there (K13). */
public fun SemanticsPropertyReceiver.pageUp(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("pageUp", label, action)

/** See [pageUp]. */
public fun SemanticsPropertyReceiver.pageDown(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("pageDown", label, action)

/** See [pageUp]. */
public fun SemanticsPropertyReceiver.pageLeft(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("pageLeft", label, action)

/** See [pageUp]. */
public fun SemanticsPropertyReceiver.pageRight(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("pageRight", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.copyText(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("copyText", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.cutText(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("cutText", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.pasteText(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("pasteText", label, action)

/** See [onClick]. */
public fun SemanticsPropertyReceiver.clearTextSubstitution(label: String? = null, action: (() -> Boolean)?): Unit = noArgs("clearTextSubstitution", label, action)

private fun SemanticsPropertyReceiver.noArgs(kind: String, label: String?, action: (() -> Boolean)?) {
  register(kind, label, action != null) { _ -> action?.invoke() }
}

// Actions with arguments: the host sends them as words (numbers in 16-bit halves, text as UTF-16 units).

/** `scrollBy(label) { x, y -> … }`: the scroll distances in pixels. See [onClick]. */
public fun SemanticsPropertyReceiver.scrollBy(label: String? = null, action: ((x: Float, y: Float) -> Boolean)?) {
  register("scrollBy", label, action != null) { r -> action?.invoke(r.float(), r.float()) }
}

/** `scrollToIndex(label) { index -> … }`. See [onClick]. */
public fun SemanticsPropertyReceiver.scrollToIndex(label: String? = null, action: (Int) -> Boolean) {
  register("scrollToIndex", label, true) { r -> action(r.int()) }
}

/** `setProgress(label) { progress -> … }`. See [onClick]. */
public fun SemanticsPropertyReceiver.setProgress(label: String? = null, action: ((progress: Float) -> Boolean)?) {
  register("setProgress", label, action != null) { r -> action?.invoke(r.float()) }
}

/** `setSelection(label) { start, end, relativeToOriginalText -> … }`. See [onClick]. */
public fun SemanticsPropertyReceiver.setSelection(label: String? = null, action: ((Int, Int, Boolean) -> Boolean)?) {
  register("setSelection", label, action != null) { r -> action?.invoke(r.int(), r.int(), r.boolean()) }
}

/**
 * `setText(label) { text -> … }`. The guest receives the TEXT only (an `AnnotatedString` without its styles: the
 * host sends the string). See [onClick].
 */
public fun SemanticsPropertyReceiver.setText(label: String? = null, action: ((AnnotatedString) -> Boolean)?) {
  register("setText", label, action != null) { r -> action?.invoke(r.annotated()) }
}

/** See [setText]. */
public fun SemanticsPropertyReceiver.insertTextAtCursor(label: String? = null, action: ((AnnotatedString) -> Boolean)?) {
  register("insertTextAtCursor", label, action != null) { r -> action?.invoke(r.annotated()) }
}

/** See [setText]. */
public fun SemanticsPropertyReceiver.onAutofillText(label: String? = null, action: ((AnnotatedString) -> Boolean)?) {
  register("onAutofillText", label, action != null) { r -> action?.invoke(r.annotated()) }
}

/** See [setText]. */
public fun SemanticsPropertyReceiver.setTextSubstitution(label: String? = null, action: ((AnnotatedString) -> Boolean)?) {
  register("setTextSubstitution", label, action != null) { r -> action?.invoke(r.annotated()) }
}

/** `showTextSubstitution(label) { show -> … }`. See [onClick]. */
public fun SemanticsPropertyReceiver.showTextSubstitution(label: String? = null, action: ((Boolean) -> Boolean)?) {
  register("showTextSubstitution", label, action != null) { r -> action?.invoke(r.boolean()) }
}

/**
 * `onFillData(label) { data -> … }`: the autofill service's data. The guest receives text data (`textValue`); other
 * kinds arrive as a [FillableData] whose `textValue` is null (KNOWN_BUGS U54). See [onClick].
 */
public fun SemanticsPropertyReceiver.onFillData(label: String? = null, action: ((FillableData) -> Boolean)?) {
  register("onFillData", label, action != null) { r -> action?.invoke(fillableDataOf(if (r.boolean()) r.string() else null)) }
}
