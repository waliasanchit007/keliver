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
package dev.keliver.compose.foundation.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.Placeholder
import dev.keliver.compose.ui.text.withAnnotation

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): Compose's `InlineTextContent`, a composable placed in a line of text.
 * [placeholder] is the room text layout reserves, and [children] is composed in the guest (it is passed the id) and placed by the
 * host's `Text` where the string's [appendInlineContent] annotation is. The entries of a text's `inlineContent` map are
 * children of the text widget (`ExtraInlineContent`), so their content is composed with the guest's state like any other.
 */
@Immutable
public class InlineTextContent(
  public val placeholder: Placeholder,
  public val children: @Composable (String) -> Unit,
)

/** The annotation tag Compose's text layout reads an inline content id from. */
public const val INLINE_CONTENT_TAG: String = "androidx.compose.foundation.text.inlineContent"

/**
 * Compose's `appendInlineContent`: appends [alternateText] (what a layout without the entry, or a screen reader, sees)
 * annotated with the entry's [id].
 */
public fun AnnotatedString.Builder.appendInlineContent(id: String, alternateText: String = "�") {
  withAnnotation(INLINE_CONTENT_TAG, id) { append(alternateText) }
}
