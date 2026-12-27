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

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.widget.ExtraInlineContent
import dev.keliver.compose.ui.unit.TextUnit as K_TextUnit

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38, K8): one entry of a text widget's `inlineContent` map. The guest sent the
 * id, the placeholder's size and alignment, and composed the entry's content as this widget's children; the text widget's
 * renderer ([rememberHostInlineContent]) makes Compose's `InlineTextContent` from them, so the real `Text` reserves the room
 * and places the content in the line.
 */
internal class ComposeUiExtraInlineContent :
  ExtraInlineContent<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier = KeliverModifier
  override var modifierEventSink: ((Int) -> Unit)? = null

  var id: String by mutableStateOf("")
    private set
  var width: K_TextUnit by mutableStateOf(K_TextUnit.Unspecified)
    private set
  var height: K_TextUnit by mutableStateOf(K_TextUnit.Unspecified)
    private set
  private var alignNumber by mutableIntStateOf(1)
  val align: Int get() = alignNumber

  override fun id(id: String) {
    this.id = id
  }

  override fun width(width: K_TextUnit) {
    this.width = width
  }

  override fun height(height: K_TextUnit) {
    this.height = height
  }

  override fun align(align: Int) {
    alignNumber = align
  }

  override val content: ScopedChildren = ScopedChildren()

  override val value: @Composable (Modifier) -> Unit = { content.Render(null) }
}

/** The map a text widget's `inlineContent` children make: an entry per `ExtraInlineContent`, keyed by its id. */
@Composable
internal fun rememberHostInlineContent(children: ScopedChildren): Map<String, InlineTextContent> {
  val entries = children.widgets.filterIsInstance<ComposeUiExtraInlineContent>()
  if (entries.isEmpty()) return emptyMap()
  // The same entries and metrics make the same map, so a recomposition that changed neither does not re-layout the text.
  val keys = entries.map { listOf(it.id, it.width, it.height, it.align, it) }
  return remember(keys) {
    entries.associate { e ->
      e.id to InlineTextContent(
        Placeholder(e.width.toPlaceholderSize(), e.height.toPlaceholderSize(), verticalAlignOf(e.align)),
      ) { e.content.Render(null) }
    }
  }
}

/** Compose refuses a placeholder of no given size, and throws while it lays out on a negative one: no room, reported once. */
private fun K_TextUnit.toPlaceholderSize(): TextUnit {
  val size = toCompose()
  if (size != TextUnit.Unspecified && size.value >= 0f) return size
  reportMismatchOnce("a placeholder's size in a text is negative or not given; it takes no room")
  return 0.sp
}

private fun verticalAlignOf(number: Int): PlaceholderVerticalAlign = when (number) {
  2 -> PlaceholderVerticalAlign.Top
  3 -> PlaceholderVerticalAlign.Bottom
  4 -> PlaceholderVerticalAlign.Center
  5 -> PlaceholderVerticalAlign.TextTop
  6 -> PlaceholderVerticalAlign.TextBottom
  7 -> PlaceholderVerticalAlign.TextCenter
  else -> PlaceholderVerticalAlign.AboveBaseline
}
