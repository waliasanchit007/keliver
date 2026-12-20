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
package dev.keliver.compose.internal

import dev.keliver.Modifier

/**
 * A lambda modifier (`Modifier.clickable { … }`) before it reaches the protocol: the lambda stays
 * in the guest, and [factory] builds the wire element from the handle the widget assigns
 * (docs/COMPOSE_GENERATOR_DESIGN.md §8). Never sent: [splitModifierEvents] replaces it.
 *
 * Equal when the lambda is the same instance (as Compose's own `ClickableElement` compares its
 * `onClick`) AND the wire element is equal: a generated stub takes the modifier as a parameter, so a
 * modifier equal to the old one skips the stub, and then neither a new lambda (a tap would act on stale
 * captures) nor a changed value the factory captures (`clickable(enabled)`, `selectable(selected)`)
 * would reach the widget. A new lambda recomposes the stub, which replaces the lambda in its table;
 * the wire modifier (the [factory]'s element, the handle by position) is unchanged, so nothing is
 * resent. A changed value changes the wire element, and that is sent.
 *
 * The wire element is compared as `factory(0)`: two small allocations, made only when the lambdas
 * are already the same instance, and the generated wire elements have value equality. The hash is
 * the lambda's, which equal elements share.
 *
 * [identity]: what stands for the user's callback when [lambda] is an adapter built on each call
 * (`toggleable`'s `{ onValueChange(!value) }`). A modifier built outside composition (a plain
 * helper function) is a new lambda on each call, which recomposes the stub (no wire change).
 */
public class ModifierEventElement(
  public val lambda: () -> Unit,
  public val identity: Any? = null,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean =
    other is ModifierEventElement && other.key === key && other.factory(0) == factory(0)

  override fun hashCode(): Int = key.hashCode()

  private val key: Any get() = identity ?: lambda
}

/**
 * A lambda modifier with two lambdas (the press signal's press and cancel): as
 * [ModifierEventElement], with [factory] given both handles; equal when both lambdas are the same
 * instances and the wire element (`factory(0, 1)`) is equal.
 */
public class ModifierEventPairElement(
  public val first: () -> Unit,
  public val second: () -> Unit,
  public val factory: (first: Int, second: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean =
    other is ModifierEventPairElement && other.first === first && other.second === second && other.factory(0, 1) == factory(0, 1)

  override fun hashCode(): Int = 31 * first.hashCode() + second.hashCode()
}

/** A widget's chain without lambdas, and the event sink that calls them by handle. */
public class SplitModifier(public val modifier: Modifier, public val events: ((Int) -> Unit)?)

public fun splitModifierEvents(modifier: Modifier): SplitModifier {
  var hasEvents = false
  modifier.forEach { if (it is ModifierEventElement || it is ModifierEventPairElement) hasEvents = true }
  if (!hasEvents) return SplitModifier(modifier, null)
  val lambdas = ArrayList<() -> Unit>()
  var out: Modifier = Modifier
  modifier.forEach { e ->
    out = out then when (e) {
      is ModifierEventElement -> {
        lambdas += e.lambda
        e.factory(lambdas.size - 1)
      }
      is ModifierEventPairElement -> {
        lambdas += e.first
        lambdas += e.second
        e.factory(lambdas.size - 2, lambdas.size - 1)
      }
      else -> e
    }
  }
  return SplitModifier(out) { handle -> lambdas.getOrNull(handle)?.invoke() }
}

/** Compose's `model: Any?` on the wire: a URL. Other models are Gate B. */
public fun imageModel(model: Any?): String? = when (model) {
  null -> null
  is String -> model
  else -> model.toString()
}
