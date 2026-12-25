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
package dev.keliver.compose.ui.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.compose.KeliverErrorStub
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.text.style.TextOverflow

/**
 * The guest's `androidx.compose.ui.text.TextMeasurer`: what `drawText(textMeasurer, …)` takes, as in Compose. The guest has no fonts,
 * so it measures nothing: the host draws the text with a measurer of its own, which it makes where the drawing's modifier is composed,
 * as Compose's `rememberTextMeasurer()` does. [measure] therefore does not compile: its result is the host's.
 *
 * [cacheSize] is Compose's argument and has no effect here: the host's measurer has Compose's own cache.
 */
public class TextMeasurer internal constructor(internal val cacheSize: Int) {
  @Deprecated(MEASURE_MESSAGE, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public fun measure(
    text: Any?,
    style: Any? = null,
    overflow: Any? = null,
    softWrap: Any? = null,
    maxLines: Any? = null,
    placeholders: Any? = null,
    constraints: Any? = null,
    layoutDirection: Any? = null,
    density: Any? = null,
    fontFamilyResolver: Any? = null,
    skipCache: Any? = null,
  ): Nothing = throw UnsupportedOperationException()
}

private const val MEASURE_MESSAGE: String =
  "Keliver: `TextMeasurer.measure` needs the host's fonts and answers at once, which a guest cannot do. Draw the text with " +
    "`drawText(textMeasurer, text, topLeft, style, …)`, which the host measures (`size`, `maxLines`, `overflow` and the style's `textAlign` place it), " +
    "or lay out a `Text` over the drawing in a `Box`, whose size `Modifier.onSizeChanged` gives."

/** As `androidx.compose.ui.text.rememberTextMeasurer` (see [TextMeasurer]). */
@Composable
public fun rememberTextMeasurer(cacheSize: Int = 8): TextMeasurer = remember(cacheSize) { TextMeasurer(cacheSize) }

/** As Compose's `DrawScope.drawText(textMeasurer, text, …)`: recorded, and drawn by the host, which measures the text with its own fonts. */
@OptIn(KeliverExperimentalApi::class)
@Suppress("UNUSED_PARAMETER")
public fun DrawScope.drawText(
  textMeasurer: TextMeasurer,
  text: String,
  topLeft: Offset = Offset.Zero,
  style: TextStyle = TextStyle.Default,
  overflow: TextOverflow = TextOverflow.Clip,
  softWrap: Boolean = true,
  maxLines: Int = Int.MAX_VALUE,
  size: Size = Size.Unspecified,
  blendMode: BlendMode = DrawScope.DefaultBlendMode,
) {
  // What is Compose's default is left out of the command: the host has the same one.
  drawText(
    text = text,
    topLeft = topLeft.takeIf { it != Offset.Zero },
    style = style.takeIf { it != TextStyle.Default },
    overflow = overflow.takeIf { it != TextOverflow.Clip },
    softWrap = softWrap.takeIf { !it },
    maxLines = maxLines.takeIf { it != Int.MAX_VALUE },
    size = size.takeIf { it.isSpecified },
    blendMode = blendMode.takeIf { it != DrawScope.DefaultBlendMode },
  )
}

/** The same with an [AnnotatedString]: plain text only for now (spans are refused where the text is passed, with the reason). */
@OptIn(KeliverExperimentalApi::class)
@Suppress("UNUSED_PARAMETER")
public fun DrawScope.drawText(
  textMeasurer: TextMeasurer,
  text: AnnotatedString,
  topLeft: Offset = Offset.Zero,
  style: TextStyle = TextStyle.Default,
  overflow: TextOverflow = TextOverflow.Clip,
  softWrap: Boolean = true,
  maxLines: Int = Int.MAX_VALUE,
  size: Size = Size.Unspecified,
  blendMode: BlendMode = DrawScope.DefaultBlendMode,
) {
  drawText(
    text = text,
    topLeft = topLeft.takeIf { it != Offset.Zero },
    style = style.takeIf { it != TextStyle.Default },
    overflow = overflow.takeIf { it != TextOverflow.Clip },
    softWrap = softWrap.takeIf { !it },
    maxLines = maxLines.takeIf { it != Int.MAX_VALUE },
    size = size.takeIf { it.isSpecified },
    blendMode = blendMode.takeIf { it != DrawScope.DefaultBlendMode },
  )
}

/** Compose's form with `placeholders`: inline content has no form in a recorded drawing. */
@Deprecated(
  "Keliver: `placeholders` do not cross in a drawing. Leave them out, or lay out a `Text` with `inlineContent` over the drawing in a `Box`.",
  level = DeprecationLevel.ERROR,
)
@KeliverErrorStub
@Suppress("UNUSED_PARAMETER")
public fun DrawScope.drawText(
  textMeasurer: TextMeasurer,
  text: AnnotatedString,
  topLeft: Any? = null,
  style: Any? = null,
  overflow: Any? = null,
  softWrap: Any? = null,
  maxLines: Any? = null,
  placeholders: Any?,
  size: Any? = null,
  blendMode: Any? = null,
): Nothing = throw UnsupportedOperationException()
