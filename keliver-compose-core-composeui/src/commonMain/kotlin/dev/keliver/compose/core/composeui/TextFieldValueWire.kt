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

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.keliver.compose.wire.TextFieldValueWire

/**
 * U76 (design §45.2): the host's side of a text field's `TextFieldValue` on the wire. The guest's value becomes Compose's
 * (the constructor keeps both ranges inside the text), and a value the field reports goes back as the event's argument:
 * text, selection (its ends as held: a reversed one is a drag's direction) and composing region (an input method's).
 * Annotations do not cross: the wire is plain text.
 */
internal fun TextFieldValueWire.toCompose(): TextFieldValue = TextFieldValue(
  text,
  TextRange(selectionStart, selectionEnd),
  if (hasComposition) TextRange(compositionStart, compositionEnd) else null,
)

internal fun TextFieldValue.toWire(): TextFieldValueWire {
  val c = composition
  return TextFieldValueWire(
    text,
    selection.start,
    selection.end,
    c?.start ?: TextFieldValueWire.NO_COMPOSITION,
    c?.end ?: TextFieldValueWire.NO_COMPOSITION,
  )
}
