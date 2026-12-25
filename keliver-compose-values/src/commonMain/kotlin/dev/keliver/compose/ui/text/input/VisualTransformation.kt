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
package dev.keliver.compose.ui.text.input

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.text.AnnotatedString

/**
 * Compose's `VisualTransformation`: what a text field shows for the text it holds. An app writes its own as in Compose (a card number in
 * groups of four, an amount with separators); [filter] runs in the guest and its result crosses, with the offset mapping as numbers
 * (docs/COMPOSE_GENERATOR_DESIGN.md §59). Between a keystroke and the guest's answer the host draws the result the guest sent ahead for
 * that text or, for a text it did not foresee, the last one carried over the edit. In that one a new character is drawn as typed only when
 * [filter] was found to hide none; otherwise it is drawn as the mask beside it, or not until the answer.
 *
 * [filter] is asked about more texts than the field ever holds: the likely next ones, and a few that show whether it hides characters. So
 * it only computes, as Compose asks of it; what it throws for a text nobody typed is ignored.
 */
@Immutable
public fun interface VisualTransformation {
  /** What to show for [text], and where each of its offsets is in what is shown. */
  public fun filter(text: AnnotatedString): TransformedText

  public companion object {
    /** Shows the text as it is. */
    @Stable
    public val None: VisualTransformation = VisualTransformation { text -> TransformedText(text, OffsetMapping.Identity) }
  }
}

/** Compose's `TransformedText`: the [text] shown and the [offsetMapping] between it and the original one. */
public class TransformedText(public val text: AnnotatedString, public val offsetMapping: OffsetMapping) {
  override fun equals(other: Any?): Boolean = other is TransformedText && other.text == text && other.offsetMapping == offsetMapping
  override fun hashCode(): Int = 31 * text.hashCode() + offsetMapping.hashCode()
  override fun toString(): String = "TransformedText(text=$text, offsetMapping=$offsetMapping)"
}

/** Compose's `OffsetMapping`: where an offset of the original text is in the transformed one, and back. Both must rise with the offset. */
public interface OffsetMapping {
  public fun originalToTransformed(offset: Int): Int
  public fun transformedToOriginal(offset: Int): Int

  public companion object {
    /** For a transformation that leaves every character where it is. */
    public val Identity: OffsetMapping = object : OffsetMapping {
      override fun originalToTransformed(offset: Int): Int = offset
      override fun transformedToOriginal(offset: Int): Int = offset
    }
  }
}

/** Compose's `PasswordVisualTransformation`: a [mask] for each character. The host's own Compose runs it, on every keystroke. */
@Immutable
public class PasswordVisualTransformation(public val mask: Char = '\u2022') : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText =
    TransformedText(AnnotatedString(mask.toString().repeat(text.text.length)), OffsetMapping.Identity)

  override fun equals(other: Any?): Boolean = other is PasswordVisualTransformation && other.mask == mask
  override fun hashCode(): Int = mask.hashCode()
}
