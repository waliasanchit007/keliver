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

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): a text widget's `inlineContent` map, composed as the widget's children.
 * Each entry is one `ExtraInlineContent` (the id, the placeholder's size and alignment) whose children are the entry's
 * composable, called with its id; the host's `Text` places each where the string's inline annotation with that id is.
 * The generated stubs call this.
 */
@Composable
public fun ComposeInlineContent(content: Map<String, InlineTextContent>) {
  for ((id, entry) in content) {
    key(id) {
      ExtraInlineContent(
        id = id,
        width = entry.placeholder.width,
        height = entry.placeholder.height,
        align = entry.placeholder.placeholderVerticalAlign.value,
        content = { entry.children(id) },
      )
    }
  }
}
