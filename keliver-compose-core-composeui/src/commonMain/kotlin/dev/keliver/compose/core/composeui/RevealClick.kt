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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraEntryKind
import dev.keliver.compose.core.modifier.ExtraRevealsPrepared

/*
 * NF5 B4c (docs/SHOW_BEFORE_COMPUTE.md 3.2, docs/nf5-b4/DESIGN.md): where the host decides "this click reveals".
 *
 * The decision is made at the one place that knows the click happened: the lambda the generated renderer hands Compose as the
 * row's click, which Compose's own gesture detection calls only for a real click (never for a press a scroll cancelled, a
 * long press, a disabled row, a second finger on another row or a tap on a child). The generated renderer wraps three kinds of
 * lambda, the `clickable` and `combinedClickable` modifiers' `onClick` (not a long press or a double click) and a widget's own
 * `onClick` event, in [RevealClick.click] and only for a widget whose chain carries `Modifier.revealsPrepared`: for every other widget the lambda is the one it always was.
 */

/** The container a click may reveal in (the nearest enclosing retained container), or null outside one. */
internal val LocalRevealHost = staticCompositionLocalOf<RevealHost?> { null }

/** The container's side of a marked click. */
internal interface RevealHost {
  /** [send] is the row's own click (what would go to the guest); the host reveals first when it can, and sends both in one task. */
  fun clickWithReveal(kind: String, send: () -> Unit)

  /**
   * NF5 B4d: where a back button is ([coordinates]), or gone from the composition (null). [owner] is the entry of the container it
   * is composed in ([LocalRevealEntry]): only the displayed entry's buttons count, for a hidden entry stays composed.
   */
  fun revealBackTarget(token: Any, owner: Any?, coordinates: androidx.compose.ui.layout.LayoutCoordinates?)
}

/** The entry (the container's child widget) whose content is composing; set by the container around each entry. */
internal val LocalRevealEntry = staticCompositionLocalOf<Any?> { null }

/** A widget's `revealsPrepared(kind)` mark and the container its click asks. */
internal class RevealClick(val kind: String, val host: RevealHost)

/** The click through the container, or [send] alone for a widget that carries no mark (null). */
internal fun RevealClick?.click(send: () -> Unit) {
  if (this == null) send() else host.clickWithReveal(kind, send)
}

/**
 * The mark of the chain [elements] (a widget's unscoped modifiers, in the guest's order, as the generated applier collected them), or
 * null: no mark, or no container above (a row outside a retained container never reveals). A chain with no mark allocates nothing.
 */
@Composable
internal fun revealOf(elements: List<Any>): RevealClick? {
  // An index loop: `for (e in list)` makes an iterator, and this runs for every widget with a `clickable`.
  var kind: String? = null
  for (i in elements.indices) {
    val e = elements[i]
    if (e is ExtraRevealsPrepared) kind = e.kind
  }
  val k = kind ?: return null
  val host = LocalRevealHost.current ?: return null
  return RevealClick(k, host)
}

// The scan below allocates nothing for a chain with no mark: a lambda that captured a local would make an object per call. Main
// thread only, like every renderer call, so one scratch slot and one lambda for the whole process.
private val scanSlot = arrayOfNulls<String>(1)
private val scanMark: (KeliverModifier.UnscopedElement) -> Unit = { if (it is ExtraRevealsPrepared) scanSlot[0] = it.kind }

/** The kind of the last `revealsPrepared` in [chain], or null; allocates nothing. */
internal fun markOf(chain: KeliverModifier): String? {
  scanSlot[0] = null
  chain.forEachUnscoped(scanMark)
  val kind = scanSlot[0]
  scanSlot[0] = null
  return kind
}

/**
 * The generated renderer's `onClick` event of a widget (a Card, a Button) as Compose gets it: [handler] itself when the widget's
 * chain [chain] carries no mark (the same lambda, so nothing recomposes that did not before), else a click that asks the container first.
 */
@Composable
internal fun revealingClick(chain: KeliverModifier, handler: (() -> Unit)?): (() -> Unit)? =
  revealingClick(chain, LocalRevealHost.current, handler)

/** [revealingClick] with the container given (no composition needed). */
internal fun revealingClick(chain: KeliverModifier, host: RevealHost?, handler: (() -> Unit)?): (() -> Unit)? {
  if (handler == null) return null
  val kind = markOf(chain) ?: return handler
  if (host == null) return handler
  return { host.clickWithReveal(kind, handler) }
}

/** The entry's kind marker draws and lays out nothing: the container reads it from the entry's chain at a tap ([ComposeUiExtraRetainedEntry.kind]). */
@Suppress("UNUSED_PARAMETER")
internal fun androidx.compose.ui.Modifier.applyExtraEntryKind(e: ExtraEntryKind, owner: GeneratedWidget?): androidx.compose.ui.Modifier = this

/** Marks no widget: the host's half of the modifier draws and lays out nothing; the mark is read from the chain at composition. */
@Suppress("UNUSED_PARAMETER")
internal fun androidx.compose.ui.Modifier.applyExtraRevealsPrepared(e: ExtraRevealsPrepared, owner: GeneratedWidget?): androidx.compose.ui.Modifier = this
