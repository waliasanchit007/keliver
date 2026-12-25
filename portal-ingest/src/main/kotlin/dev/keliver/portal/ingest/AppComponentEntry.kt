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

import dev.keliver.portal.ComponentSpec
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue

/**
 * MS4-30: an app component's call written like a generated widget's. A component whose instance carries a Compose value
 * (`color = Color(0xFF…)`, `pad = 12.dp`) or a Compose modifier chain is edited through [ComposeWriteBack] with an
 * [ComposeCatalog.Entry] made from its signature, so the edit is as surgical as a generated widget's.
 */
internal object AppComponentEntry {
  /** The generated value type a component parameter's declared [typeText] (`Color`, `Dp?`, …) names, or null. */
  fun composeParamType(typeText: String): String? {
    val text = typeText.removeSuffix("?").trim()
    // Spelled fully qualified: only the guest's own type (`dev.keliver.compose.ui.graphics.Color`) is the generated value type;
    // an `androidx.compose.*` one is not (an edit would write the guest's `Color(0xFF…)` into it), nor is a typealias or a shape
    // subtype (`RoundedCornerShape` is read as a plain `Shape`, which the parameter would reject): those stay refused.
    if ('.' in text) return text.takeIf { it in GUEST_VALUE_TYPES }
    return when (text) {
      "Color" -> ComposeValues.COLOR
      "Dp" -> ComposeValues.DP
      "TextUnit" -> ComposeValues.TEXT_UNIT
      "Shape" -> ComposeValues.SHAPE
      "TextFieldValue" -> TEXT_FIELD_VALUE
      else -> null
    }
  }

  /** U76: a text field's `value` of the class type, so a binding of this type never takes the `String` overload. */
  const val TEXT_FIELD_VALUE = "dev.keliver.compose.ui.text.input.TextFieldValue"

  private val GUEST_VALUE_TYPES = setOf(ComposeValues.COLOR, ComposeValues.DP, ComposeValues.TEXT_UNIT, ComposeValues.SHAPE, TEXT_FIELD_VALUE)

  /** Whether the instance [n] is written through [entry]: it holds a Compose value or a Compose modifier chain. */
  fun routes(n: DocNode.Widget): Boolean =
    n.props.values.any { it is PropValue.Lit && it.tag == "c" } || n.modifiers.keys.any { ComposeSyntax.isElementKey(it) }

  /** [spec]'s signature as a catalog entry; its `guest` is the component's name and it has no lock tag. */
  fun entry(spec: ComponentSpec): ComposeCatalog.Entry {
    val events = spec.events.associateBy { it.name }
    val slots = spec.slots.map { it.name }.toSet()
    val params = spec.paramTypes.map { (name, typeText) ->
      val hasDefault = name in spec.defaults
      val nullable = typeText.trim().endsWith("?")
      when {
        name == "modifier" && typeText.trim().removeSuffix("?").endsWith("Modifier") ->
          ComposeCatalog.Param(name, "modifier", null, false, "Modifier", null, true)
        name in slots -> ComposeCatalog.Param(name, "slot", null, false, null, null, false)
        name in events -> ComposeCatalog.Param(name, "event", null, nullable, if (events.getValue(name).required) null else "{}", null, false)
        else -> {
          val type = composeParamType(typeText) ?: when (typeText.removeSuffix("?").trim()) {
            "String" -> "kotlin.String"
            "Int" -> "kotlin.Int"
            "Boolean" -> "kotlin.Boolean"
            "Float" -> "kotlin.Float"
            "Double" -> "kotlin.Double"
            // A List parameter is a binding a Repeat iterates; the entry only has to bind the argument (an edit of it is a binding's).
            else -> if (typeText.removeSuffix("?").trim().startsWith("List<")) "kotlin.collections.List" else null
          }
          val kind = if (type == TEXT_FIELD_VALUE) "textFieldValue" else type?.substringAfterLast('.')?.lowercase()
          ComposeCatalog.Param(name, kind ?: "unsupported", type, nullable, if (hasDefault) "default" else null, null, false)
        }
      }
    }
    return ComposeCatalog.Entry(spec.name, spec.name, 0, null, params)
  }
}
