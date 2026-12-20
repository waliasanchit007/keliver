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
@file:OptIn(InternalCallApi::class)

package dev.keliver.compose.ui.semantics

import dev.keliver.calls.compose.ui.semantics.RecordingSemanticsPropertyReceiver
import dev.keliver.calls.compose.ui.semantics.SemanticsPropertyReceiver
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.core.compose.ExtraSemanticsImpl
import dev.keliver.compose.internal.ModifierWordsEventElement
import dev.keliver.compose.ui.Modifier

/*
 * MS4-45 (docs/COMPOSE_GENERATOR_DESIGN.md §34): Compose's `Modifier.semantics {}` and `clearAndSetSemantics {}`,
 * written against the guest's recorded `SemanticsPropertyReceiver` (G3's mechanism, keliver-compose-calls). The
 * block runs here, once each time the modifier is written, recording each property it sets; the recording
 * crosses as JSON text on the modifier's wire element and the host replays it inside Compose's own `semantics {}`.
 * Like Compose's, these are plain functions (not composable), so every call site compiles unchanged. A state
 * the block reads is read where the modifier is written: the writer recomposes when it changes.
 */

/**
 * Runs the block once and builds the modifier. A block that set no action is a plain wire element (as in slice 1: its
 * `onAction` handle is -1). A block with actions (`onClick`, `customActions`, …: [SemanticsActions.kt]) is a words-event
 * element: the host sends an action as its position and arguments, then the handle, and [SemanticsActionRecording.dispatch]
 * calls the guest's lambda (K13: the host has already answered `true`).
 */
private fun semanticsModifier(mergeDescendants: Boolean, clear: Boolean, properties: SemanticsPropertyReceiver.() -> Unit): Modifier {
  val scope = RecordingSemanticsPropertyReceiver()
  val recording = SemanticsActionRecording(scope)
  val outer = SemanticsActionRecording.current
  SemanticsActionRecording.current = recording
  try {
    scope.properties()
  } finally {
    SemanticsActionRecording.current = outer
  }
  val block = scope.recorded.toString()
  // The scroll axis ranges' lambdas run HERE, in the writer's composition, so a state they read recomposes the writer and the
  // new numbers cross with the chain (§34, K13: the host cannot call a guest lambda synchronously).
  val h = recording.horizontalRange
  val v = recording.verticalRange
  val hasH = h != null
  val hasV = v != null
  val hValue = h?.value?.invoke().finiteOrZero()
  val hMax = h?.maxValue?.invoke().finiteOrZero()
  val vValue = v?.value?.invoke().finiteOrZero()
  val vMax = v?.maxValue?.invoke().finiteOrZero()
  val hReverse = h?.reverseScrolling ?: false
  val vReverse = v?.reverseScrolling ?: false
  if (recording.entries.isEmpty()) {
    return Modifier.then(
      ExtraSemanticsImpl(
        block = block, mergeDescendants = mergeDescendants, clear = clear, actions = "[]", onAction = -1,
        hasHorizontalRange = hasH, horizontalValue = hValue, horizontalMaxValue = hMax, horizontalReverse = hReverse,
        hasVerticalRange = hasV, verticalValue = vValue, verticalMaxValue = vMax, verticalReverse = vReverse,
      ),
    )
  }
  val actions = recording.toJson()
  return Modifier.then(
    ModifierWordsEventElement(
      feature = null,
      what = "Modifier.semantics",
      lambda = { words -> recording.dispatch(words) },
    ) { handle ->
      ExtraSemanticsImpl(
        block = block, mergeDescendants = mergeDescendants, clear = clear, actions = actions, onAction = handle,
        hasHorizontalRange = hasH, horizontalValue = hValue, horizontalMaxValue = hMax, horizontalReverse = hReverse,
        hasVerticalRange = hasV, verticalValue = vValue, verticalMaxValue = vMax, verticalReverse = vReverse,
      )
    },
  )
}

/** A range a lambda returns NaN or infinity for does not cross as JSON: 0 for NaN, the largest finite float for an infinity. */
private fun Float?.finiteOrZero(): Float = when {
  this == null || isNaN() -> 0f
  this == Float.POSITIVE_INFINITY -> Float.MAX_VALUE
  this == Float.NEGATIVE_INFINITY -> -Float.MAX_VALUE
  else -> this
}

/** `Modifier.semantics`: the properties the block sets (`contentDescription = "…"`) are the node's semantics. */
public fun Modifier.semantics(
  mergeDescendants: Boolean = false,
  properties: SemanticsPropertyReceiver.() -> Unit,
): Modifier = then(semanticsModifier(mergeDescendants, clear = false, properties))

/** `Modifier.clearAndSetSemantics`: drops the semantics of every descendant and sets the block's. */
public fun Modifier.clearAndSetSemantics(properties: SemanticsPropertyReceiver.() -> Unit): Modifier =
  then(semanticsModifier(mergeDescendants = false, clear = true, properties))
