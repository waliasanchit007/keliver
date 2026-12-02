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
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * A lambda modifier (`Modifier.clickable { … }`) before it reaches the protocol: the lambda stays
 * in the guest, and [factory] builds the wire element from the handle the widget assigns
 * (docs/COMPOSE_GENERATOR_DESIGN.md §8). Never sent: [splitModifierEvents] replaces it.
 */
public class ModifierEventElement(
  public val lambda: () -> Unit,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  // Equal to any other event element: what goes on the wire is the factory's element, and the
  // lambda may change on every recomposition without resending the chain.
  override fun equals(other: Any?): Boolean = other is ModifierEventElement
  override fun hashCode(): Int = 1
}

/**
 * A lambda modifier with two lambdas (the press signal's press and cancel): as
 * [ModifierEventElement], with [factory] given both handles.
 */
public class ModifierEventPairElement(
  public val first: () -> Unit,
  public val second: () -> Unit,
  public val factory: (first: Int, second: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierEventPairElement
  override fun hashCode(): Int = 2
}

/**
 * MS4-46 (K11): a lambda modifier whose event carries a host value (`Modifier.onSizeChanged { size -> … }`).
 * As [ModifierEventElement], but the host sends the value with the handle, as the JSON of the guest's
 * mirror, on the widget's value-event channel; [lambda] decodes it and calls the guest's lambda. Its
 * handles are counted apart from [ModifierEventElement]'s: the two channels are separate properties.
 */
public class ModifierValueEventElement(
  public val lambda: (JsonElement) -> Unit,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierValueEventElement
  override fun hashCode(): Int = 3
}

/**
 * A widget's chain without lambdas, the event sink that calls them by handle and (MS4-46) the sink for
 * events that carry a host value.
 */
public class SplitModifier(
  public val modifier: Modifier,
  public val events: ((Int) -> Unit)?,
  public val valueEvents: ((Int, JsonElement) -> Unit)? = null,
)

public fun splitModifierEvents(modifier: Modifier): SplitModifier {
  var hasEvents = false
  modifier.forEach { if (it is ModifierEventElement || it is ModifierEventPairElement || it is ModifierValueEventElement) hasEvents = true }
  if (!hasEvents) return SplitModifier(modifier, null)
  val lambdas = ArrayList<() -> Unit>()
  var valueLambdas: ArrayList<(JsonElement) -> Unit>? = null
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
      is ModifierValueEventElement -> {
        val values = valueLambdas ?: ArrayList<(JsonElement) -> Unit>().also { valueLambdas = it }
        values += e.lambda
        e.factory(values.size - 1)
      }
      else -> e
    }
  }
  val events: ((Int) -> Unit)? = if (lambdas.isEmpty()) null else { handle -> lambdas.getOrNull(handle)?.invoke() }
  val values = valueLambdas
  return SplitModifier(out, events, values?.let { v -> { handle, value -> v.getOrNull(handle)?.invoke(value) } })
}

/** MS4-46 (K11): the guest's mirror of a host value from its JSON on the value-event channel. */
public fun <T> decodeHostValue(serializer: KSerializer<T>, value: JsonElement): T = Json.decodeFromJsonElement(serializer, value)

/** Compose's `model: Any?` on the wire: a URL. Other models are Gate B. */
public fun imageModel(model: Any?): String? = when (model) {
  null -> null
  is String -> model
  else -> model.toString()
}
