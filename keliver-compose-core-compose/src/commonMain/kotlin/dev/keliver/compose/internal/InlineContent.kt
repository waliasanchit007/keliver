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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.keliver.compose.core.compose.ExtraInlineContent
import dev.keliver.compose.foundation.text.InlineTextContent
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): a text widget's inline content, composed as the widget's children as
 * Compose composes it: ONE child per OCCURRENCE of an inline annotation in [text] (so an id used twice has two
 * instances, each with its own state), the entry's composable called with that occurrence's ALTERNATE TEXT, and an entry
 * no annotation names not composed at all. Each child is an `ExtraInlineContent` carrying the occurrence's wire id (the
 * one `AnnotatedString.toWire` writes into the annotation), the placeholder's size and alignment. The generated stubs call this.
 */
@Composable
@OptIn(KeliverGeneratedApi::class)
public fun ComposeInlineContent(text: AnnotatedString, content: Map<String, InlineTextContent>) {
  for (occurrence in text.inlineOccurrences()) {
    val entry = content[occurrence.id] ?: continue
    key(occurrence.wireId) {
      ExtraInlineContent(
        id = occurrence.wireId,
        width = entry.placeholder.width,
        height = entry.placeholder.height,
        align = entry.placeholder.placeholderVerticalAlign.value,
        content = { entry.children(occurrence.alternateText) },
      )
    }
  }
}
