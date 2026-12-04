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
 * Equal when the [lambda] is the same instance (as Compose's own `ClickableElement` compares its
 * `onClick`): a generated stub takes the modifier as a parameter, so a modifier equal to the old one
 * skips the stub and the split's table keeps calling the OLD lambda (a tap would act on stale
 * captures). A new lambda recomposes the stub, which replaces the lambda in its table; the wire
 * modifier (the [factory]'s element, the handle by position) is unchanged, so nothing is resent.
 * Cost: with strong skipping the compiler memoizes a lambda by its captures, so a new instance
 * appears only when a capture changes; a lambda that captures an unstable value is new on every
 * recomposition, which recomposes the stub (still no wire change).
 */
public class ModifierEventElement(
  public val lambda: () -> Unit,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierEventElement && other.lambda === lambda
  override fun hashCode(): Int = lambda.hashCode()
}

/**
 * A lambda modifier with two lambdas (the press signal's press and cancel): as
 * [ModifierEventElement], with [factory] given both handles; equal when both lambdas are the same instances.
 */
public class ModifierEventPairElement(
  public val first: () -> Unit,
  public val second: () -> Unit,
  public val factory: (first: Int, second: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierEventPairElement && other.first === first && other.second === second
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
