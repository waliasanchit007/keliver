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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.ParagraphStyle as K_ParagraphStyle
import dev.keliver.compose.ui.text.ParagraphStyleCodec
import dev.keliver.compose.ui.text.SpanStyle as K_SpanStyle
import dev.keliver.compose.ui.text.SpanStyleCodec
import dev.keliver.compose.ui.text.TextLinkStyles as K_TextLinkStyles
import dev.keliver.compose.ui.text.TextLinkStylesCodec
import dev.keliver.compose.wire.AnnotatedStringWire
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): a `Text(AnnotatedString)`'s string on the host. Compose's own
 * `AnnotatedString` is built from the wire: the text, a span or paragraph style over its range, a string annotation, and a
 * link, whose listener (where the guest gave one: its id is not -1) sends the link's id back ([send], the widget's event) so
 * the guest runs its own. A `LinkAnnotation.Url` with no listener is Compose's own (it opens the URL with the platform's
 * `UriHandler`), and a `Clickable` with none does nothing, as in Compose. The wire is read once per distinct value; the
 * colours of a style resolve each composition (a theme reference follows the theme), and a link's listener is the same
 * object while the wire is, so an unchanged string is an equal `AnnotatedString`.
 *
 * An annotation this host does not know (a newer guest's kind), or one whose range is outside the text, is skipped and
 * reported once; the rest of the string draws.
 */
@Composable
internal fun rememberHostAnnotatedString(wire: AnnotatedStringWire?, send: (Int) -> Unit): AnnotatedString {
  val latestSend = rememberUpdatedState(send)
  val parsed = remember(wire) { ParsedAnnotatedString.of(wire, latestSend) }
  return parsed.toCompose()
}

internal class ParsedAnnotatedString private constructor(
  private val text: String,
  private val annotations: List<Parsed>,
) {
  sealed interface Parsed {
    val start: Int
    val end: Int
  }

  class Span(override val start: Int, override val end: Int, val style: K_SpanStyle) : Parsed
  class Paragraph(override val start: Int, override val end: Int, val style: K_ParagraphStyle) : Parsed
  class Link(
    override val start: Int,
    override val end: Int,
    val url: String?,
    val tag: String?,
    val styles: K_TextLinkStyles?,
    val listener: LinkInteractionListener?,
  ) : Parsed

  class StringAnnotation(override val start: Int, override val end: Int, val tag: String, val annotation: String) : Parsed

  @Composable
  fun toCompose(): AnnotatedString = buildAnnotatedString {
    append(text)
    for (a in annotations) {
      when (a) {
        is Span -> addStyle(a.style.toCompose(), a.start, a.end)
        is Paragraph -> addStyle(a.style.toCompose(), a.start, a.end)
        is StringAnnotation -> addStringAnnotation(a.tag, a.annotation, a.start, a.end)
        is Link -> if (a.url != null) {
          addLink(LinkAnnotation.Url(a.url, a.styles?.toCompose(), a.listener), a.start, a.end)
        } else {
          addLink(LinkAnnotation.Clickable(a.tag!!, a.styles?.toCompose(), a.listener), a.start, a.end)
        }
      }
    }
  }

  companion object {
    fun of(wire: AnnotatedStringWire?, send: State<(Int) -> Unit>): ParsedAnnotatedString {
      if (wire == null) return ParsedAnnotatedString("", emptyList())
      // The reports name the annotation's kind and the error's class, never the text or the wire (user text must not reach
      // the host's log), so the set of messages is small and `GeneratedMismatches.seen` stays bounded.
      val root: JsonArray
      val text: String
      val annotations: JsonArray
      try {
        root = wire.json.jsonArray
        text = root[0].jsonPrimitive.content
        annotations = root[1].jsonArray
      } catch (e: Exception) {
        reportMismatchOnce("annotated string: the wire is not [text, [annotation…]] (${e::class.simpleName}); drawn as an empty string")
        return ParsedAnnotatedString("", emptyList())
      }
      // One bad annotation (a newer guest's value form inside a known key, a short array) is skipped alone.
      val list = annotations.mapNotNull { json ->
        try {
          parseAnnotation(json, text.length, send)
        } catch (e: Exception) {
          reportMismatchOnce("annotated string: an annotation of kind '${kindOf(json)}' could not be read (${e::class.simpleName}); skipped")
          null
        }
      }
      return ParsedAnnotatedString(text, list)
    }

    /** An annotation's kind for a report: short, and never more than the first element's text. */
    private fun kindOf(json: JsonElement): String = (json as? JsonArray)?.getOrNull(0)?.let { (it as? JsonPrimitive)?.content }?.take(8) ?: "?"

    private fun reportUnknownKeys(json: JsonElement, known: Set<String>, what: String) {
      val keys = (json as? JsonObject)?.keys ?: return
      for (key in keys) if (key !in known) reportMismatchOnce("annotated string: a $what field '${key.take(24)}' is not known to this host (a newer guest's); dropped")
    }

    private fun parseAnnotation(json: JsonElement, length: Int, send: State<(Int) -> Unit>): Parsed? {
      val a: JsonArray = json.jsonArray
      val kind = a[0].jsonPrimitive.content
      val start = a[1].jsonPrimitive.int
      val end = a[2].jsonPrimitive.int
      if (start < 0 || end > length || start > end) {
        reportMismatchOnce("annotated string: a '${kind.take(8)}' annotation outside the text; skipped")
        return null
      }
      fun listener(id: Int): LinkInteractionListener? = if (id < 0) null else LinkInteractionListener { send.value(id) }
      fun styles(i: Int): K_TextLinkStyles? = a.getOrNull(i)?.takeIf { it !is JsonNull }?.let { s ->
        reportUnknownKeys(s, TextLinkStylesCodec.KEYS, "link style")
        (s as? JsonObject)?.values?.forEach { reportUnknownKeys(it, SpanStyleCodec.KEYS, "span style") }
        TextLinkStylesCodec.fromJson(s)
      }
      return when (kind) {
        AnnotatedStringWire.SPAN -> {
          reportUnknownKeys(a[3], SpanStyleCodec.KEYS, "span style")
          Span(start, end, SpanStyleCodec.fromJson(a[3]))
        }
        AnnotatedStringWire.PARAGRAPH -> {
          reportUnknownKeys(a[3], ParagraphStyleCodec.KEYS, "paragraph style")
          Paragraph(start, end, ParagraphStyleCodec.fromJson(a[3]))
        }
        AnnotatedStringWire.URL -> Link(start, end, a[3].jsonPrimitive.content, null, styles(4), listener(a.getOrNull(5)?.jsonPrimitive?.int ?: -1))
        AnnotatedStringWire.CLICKABLE -> Link(start, end, null, a[3].jsonPrimitive.content, styles(4), listener(a.getOrNull(5)?.jsonPrimitive?.int ?: -1))
        AnnotatedStringWire.STRING -> StringAnnotation(start, end, a[3].jsonPrimitive.content, a[4].jsonPrimitive.content)
        else -> {
          reportMismatchOnce("annotated string: an annotation of kind '${kind.take(8)}' (a newer guest) is skipped")
          null
        }
      }
    }
  }
}

@Composable
private fun K_SpanStyle.toCompose(): SpanStyle = SpanStyle(
  color = color.toCompose(),
  fontSize = fontSize.toCompose(),
  fontWeight = fontWeight?.toCompose(),
  fontStyle = fontStyle?.toCompose(),
  fontFamily = fontFamily?.toCompose(),
  letterSpacing = letterSpacing.toCompose(),
  textDecoration = textDecoration?.toCompose(),
  background = background.toCompose(),
)

private fun K_ParagraphStyle.toCompose(): ParagraphStyle = ParagraphStyle(
  textAlign = textAlign.toCompose(),
  lineHeight = lineHeight.toCompose(),
)

@Composable
private fun K_TextLinkStyles.toCompose(): TextLinkStyles = TextLinkStyles(
  style = style?.toCompose(),
  focusedStyle = focusedStyle?.toCompose(),
  hoveredStyle = hoveredStyle?.toCompose(),
  pressedStyle = pressedStyle?.toCompose(),
)
