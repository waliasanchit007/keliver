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

import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.clearTextSubstitution
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.copyText
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.cutText
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.fillableData
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.insertTextAtCursor
import androidx.compose.ui.semantics.onAutofillText
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onFillData
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.pageDown
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.pageUp
import androidx.compose.ui.semantics.pasteText
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.setSelection
import androidx.compose.ui.semantics.setText
import androidx.compose.ui.semantics.setTextSubstitution
import androidx.compose.ui.semantics.showTextSubstitution
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import dev.keliver.calls.composeui.replaySemanticsPropertyReceiver
import dev.keliver.compose.core.modifier.ExtraProgressSemantics
import dev.keliver.compose.core.modifier.ExtraSemantics
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireDepth
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalFrameReplay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-45 (docs/COMPOSE_GENERATOR_DESIGN.md §34): the host's half of `Modifier.semantics {}` and
 * `clearAndSetSemantics {}`. The guest's recorded block is parsed once per change and replayed inside Compose's
 * own `semantics {}`, so the node's semantics are what Compose gives the same properties set natively.
 * Slice 2 adds the actions (K13): each is offered on the node by Compose's own `onClick`, `scrollBy`, … and
 * answers `true` at once; its call is sent to the guest as an event (see [SemanticsActionOut]).
 */
/** `Modifier.progressSemantics`: Compose's own modifier, called with the guest's values. */
@Composable
internal fun Modifier.applyExtraProgressSemantics(p: ExtraProgressSemantics, owner: GeneratedWidget?): Modifier =
  if (p.indeterminate) progressSemantics() else progressSemantics(p.value, p.rangeStart..p.rangeEnd, p.steps)

@OptIn(KeliverFrameWidgetApi::class)
@Composable
internal fun Modifier.applyExtraSemantics(s: ExtraSemantics, owner: GeneratedWidget?): Modifier {
  ReportUnknownCommandsToTheHost()
  val replaying = LocalFrameReplay.current
  val commands = remember(s.block) { parseBlock(s.block) }
  val actions = remember(s.actions) { parseActions(s.actions) }
  // The handle and the owner are read when an action is invoked, not when the node was built (a new handle must not rebuild the node).
  val handle by rememberUpdatedState(s.onAction)
  val sink by rememberUpdatedState(owner)
  val fire: (Int, SemanticsActionOut.() -> Unit) -> Unit = { index, args ->
    // The action number and the hash of its kind and label (so a guest whose list has shifted since runs the right action or none), then the arguments.
    val out = SemanticsActionOut().also {
      it.int16(index)
      it.int16(actions.getOrNull(index)?.hash ?: 0)
    }
    out.args()
    sink?.modifierEventSink?.let { send ->
      if (handle >= 0) send.report(out.words.toIntArray(), handle)
    }
  }
  // K13: the accessibility service reads a scroll axis range's lambdas on the host, synchronously; they answer the numbers the
  // guest evaluated and sent last (a frame behind its state). They read State objects, so the answer is the latest numbers even
  // for a node built earlier (every message does bring a new `s` and so rebuilds the node's semantics; the States are what a
  // service that holds the older node still reads).
  val hValue = rememberUpdatedState(s.horizontalValue)
  val hMax = rememberUpdatedState(s.horizontalMaxValue)
  val vValue = rememberUpdatedState(s.verticalValue)
  val vMax = rememberUpdatedState(s.verticalMaxValue)
  val content by rememberUpdatedState(androidx.compose.material3.LocalContentColor.current)
  val place = LocalHostPlace.current
  val replay: SemanticsPropertyReceiver.() -> Unit = {
    commands?.let { c -> dev.keliver.calls.composeui.ReplayContentColor.provide(content, place) { replaySemanticsPropertyReceiver(c) } }
    // MS4-36 (8): a replayed frame has no guest to answer an action, and its labels may be placeholders: it offers none.
    if (!replaying) applySemanticsActions(actions, fire)
    if (s.hasHorizontalRange) horizontalScrollAxisRange = ScrollAxisRange({ hValue.value }, { hMax.value }, s.horizontalReverse)
    if (s.hasVerticalRange) verticalScrollAxisRange = ScrollAxisRange({ vValue.value }, { vMax.value }, s.verticalReverse)
  }
  return if (s.clear) clearAndSetSemantics(replay) else semantics(mergeDescendants = s.mergeDescendants, properties = replay)
}

/** The words of one action event: the action number first, then its arguments; every word is >= 0 (the sink sends `-1 - word`). */
internal class SemanticsActionOut {
  val words = ArrayList<Int>()

  /** The action number: one word (an action list is short). */
  fun int16(v: Int) {
    words += v and 0xFFFF
  }

  fun int(v: Int) {
    words += (v ushr 16) and 0xFFFF
    words += v and 0xFFFF
  }

  fun float(v: Float) = int(v.toRawBits())
  fun boolean(v: Boolean) {
    words += if (v) 1 else 0
  }

  fun string(v: String) {
    words += v.length
    for (c in v) words += c.code
  }
}

internal class SemanticsActionSpec(val kind: String, val label: String?, val nullAction: Boolean, val text: String?) {
  /** The guest's `semanticsActionHash(kind, label)`: FNV-1a over `kind`, a NUL and `label`, folded to 16 bits (part of the frozen event payload). */
  val hash: Int = run {
    var h = 0x811C9DC5.toInt()
    for (c in kind + "\u0000" + label.orEmpty()) h = (h xor c.code) * 16777619
    (h xor (h ushr 16)) and 0xFFFF
  }
}

/**
 * The guest's `actions` text. Malformed JSON, or an entry with no `k`, is skipped and reported once (a position is kept
 * for a skipped entry, as the guest numbers its entries by position).
 */
@OptIn(KeliverGeneratedApi::class)
internal fun parseActions(text: String): List<SemanticsActionSpec> {
  if (text.isEmpty()) return emptyList()
  val array = runCatching { WireDepth.parse(text) as? JsonArray }.getOrNull()
  if (array == null) {
    reportMismatchOnce("a guest's semantics actions are not a JSON array; skipped")
    return emptyList()
  }
  return array.map { e ->
    runCatching {
      val o = e.jsonObject
      SemanticsActionSpec(
        kind = o.getValue("k").jsonPrimitive.content,
        label = o["l"]?.jsonPrimitive?.contentOrNull,
        nullAction = o["n"]?.jsonPrimitive?.booleanOrNull == true,
        text = o["t"]?.jsonPrimitive?.contentOrNull,
      )
    }.getOrElse {
      reportMismatchOnce("a guest's semantics action entry is malformed; skipped")
      SemanticsActionSpec(kind = "", label = null, nullAction = true, text = null)
    }
  }
}

/**
 * Offers each action the guest's block set, on Compose's own receiver. Every handler answers `true` (K13) after sending
 * the event: the guest's lambda runs later, in the guest, and its Boolean is dropped.
 */
internal fun SemanticsPropertyReceiver.applySemanticsActions(specs: List<SemanticsActionSpec>, fire: (Int, SemanticsActionOut.() -> Unit) -> Unit) {
  val custom = ArrayList<CustomAccessibilityAction>()
  specs.forEachIndexed { i, a ->
    fun plain(): (() -> Boolean)? = if (a.nullAction) {
      null
    } else {
      (
        {
          fire(i) {}
          true
        }
        )
    }
    when (a.kind) {
      "custom" -> custom += CustomAccessibilityAction(a.label.orEmpty()) {
        fire(i) {}
        true
      }
      "onClick" -> onClick(a.label, plain())
      "onLongClick" -> onLongClick(a.label, plain())
      "expand" -> expand(a.label, plain())
      "collapse" -> collapse(a.label, plain())
      "dismiss" -> dismiss(a.label, plain())
      "requestFocus" -> requestFocus(a.label, plain())
      "pageUp" -> pageUp(a.label, plain())
      "pageDown" -> pageDown(a.label, plain())
      "pageLeft" -> pageLeft(a.label, plain())
      "pageRight" -> pageRight(a.label, plain())
      "copyText" -> copyText(a.label, plain())
      "cutText" -> cutText(a.label, plain())
      "pasteText" -> pasteText(a.label, plain())
      "clearTextSubstitution" -> clearTextSubstitution(a.label, plain())
      "scrollBy" -> scrollBy(
        a.label,
        if (a.nullAction) {
          null
        } else {
          { x, y ->
            fire(i) {
              float(x)
              float(y)
            }
            true
          }
        },
      )
      "scrollToIndex" -> scrollToIndex(a.label) { index ->
        fire(i) { int(index) }
        true
      }
      "setProgress" -> setProgress(
        a.label,
        if (a.nullAction) {
          null
        } else {
          { p ->
            fire(i) { float(p) }
            true
          }
        },
      )
      "setSelection" -> setSelection(
        a.label,
        if (a.nullAction) {
          null
        } else {
          { s, e, r ->
            fire(i) {
              int(s)
              int(e)
              boolean(r)
            }
            true
          }
        },
      )
      "setText" -> setText(a.label, text(a, i, fire))
      "insertTextAtCursor" -> insertTextAtCursor(a.label, text(a, i, fire))
      "onAutofillText" -> onAutofillText(a.label, text(a, i, fire))
      "setTextSubstitution" -> setTextSubstitution(a.label, text(a, i, fire))
      "showTextSubstitution" -> showTextSubstitution(
        a.label,
        if (a.nullAction) {
          null
        } else {
          { show ->
            fire(i) { boolean(show) }
            true
          }
        },
      )
      "onFillData" -> onFillData(
        a.label,
        if (a.nullAction) {
          null
        } else {
          { data ->
            val t = data.textValue
            fire(i) {
              boolean(t != null)
              if (t != null) string(t.toString())
            }
            true
          }
        },
      )
      "toggleableState" -> ToggleableState.entries.firstOrNull { it.name == a.text }?.let { toggleableState = it }
      "fillableData" -> FillableData.createFromText(a.text.orEmpty())?.let { fillableData = it }
      else -> reportMismatchOnce("unknown semantics action `${dev.keliver.compose.wire.wireName(a.kind)}` in a guest's semantics block; skipped (the guest is newer than this host)")
    }
  }
  if (custom.isNotEmpty()) customActions = custom
}

private fun text(a: SemanticsActionSpec, i: Int, fire: (Int, SemanticsActionOut.() -> Unit) -> Unit): ((AnnotatedString) -> Boolean)? =
  if (a.nullAction) {
    null
  } else {
    { t ->
      fire(i) { string(t.text) }
      true
    }
  }
