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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.ui.text

import androidx.compose.runtime.Immutable
import dev.keliver.compose.foundation.text.INLINE_CONTENT_TAG
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import kotlinx.serialization.json.JsonElement

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest's `AnnotatedString`, Compose's names. It is built in the
 * guest (`buildAnnotatedString { … }`, `AnnotatedString(text, spanStyle)`) and crosses as [AnnotatedStringWire] when it
 * is a widget's own parameter (`Text(annotated)`); a link's listener stays in the guest and the host's `Text` sends the
 * tapped link's id back. It holds the text and its annotations only: it has no span or paragraph accessors, as a value
 * Compose computes (`spanStyles`) is not readable in the guest.
 */
@Immutable
public class AnnotatedString internal constructor(
  public val text: String,
  internal val annotations: List<Annotated>,
) : CharSequence {
  public constructor(text: String) : this(text, emptyList())

  override val length: Int get() = text.length

  override fun get(index: Int): Char = text[index]

  /** Compose's `subSequence`: the part of the text, with the annotations that overlap it, clipped and moved. */
  override fun subSequence(startIndex: Int, endIndex: Int): AnnotatedString {
    require(startIndex <= endIndex) { "start ($startIndex) should be less or equal to end ($endIndex)" }
    if (startIndex == 0 && endIndex == text.length) return this
    return AnnotatedString(
      text.substring(startIndex, endIndex),
      annotations.filter { it.start < endIndex && it.end > startIndex }.map {
        it.moved(maxOf(it.start, startIndex) - startIndex, minOf(it.end, endIndex) - startIndex)
      },
    )
  }

  /** Compose's `plus`: this text then [other], [other]'s annotations moved past this text. */
  public operator fun plus(other: AnnotatedString): AnnotatedString =
    AnnotatedString(text + other.text, annotations + other.annotations.map { it.moved(it.start + text.length, it.end + text.length) })

  override fun equals(other: Any?): Boolean = other is AnnotatedString && other.text == text && other.annotations == annotations
  override fun hashCode(): Int = 31 * text.hashCode() + annotations.hashCode()
  override fun toString(): String = text

  /**
   * The wire, with each link that has a listener given an id (its position among those) in [links]. For the generated
   * stubs' binding (`rememberAnnotatedStringBinding`) and the wire's tests; a screen never calls it.
   */
  public fun toWire(links: MutableList<LinkAnnotation>): AnnotatedStringWire = toWire(links, place = null)

  /** [toWire] for a widget in [place]: a span's colour read in another place says so (docs/COMPOSE_GENERATOR_DESIGN.md §51). */
  @KeliverGeneratedApi
  public fun toWire(links: MutableList<LinkAnnotation>, place: Place?): AnnotatedStringWire {
    var occurrence = 0
    return AnnotatedStringWire.of(
      text,
      annotations.map { a ->
        // An inline content annotation goes out under the id of its OCCURRENCE (`id#n`, n counting them in this string), so
        // the host's map has an entry per occurrence, as Compose composes one (design §38).
        if (a is Annotated.Text && a.tag == INLINE_CONTENT_TAG) {
          AnnotatedStringWire.string(a.start, a.end, a.tag, inlineOccurrenceId(a.annotation, occurrence++))
        } else {
          a.toWire(links, place)
        }
      },
    )
  }

  /** Whether any span, paragraph style, link or string annotation is attached. For the guest's encoders, which refuse what has no wire; a screen never calls it. */
  @KeliverGeneratedApi
  public fun hasAnnotations(): Boolean = annotations.isNotEmpty()

  /** The inline content occurrences of this string, in order: the id the wire carries, the guest's id and the alternate text. */
  @KeliverGeneratedApi
  public fun inlineOccurrences(): List<InlineOccurrence> = annotations
    .filterIsInstance<Annotated.Text>()
    .filter { it.tag == INLINE_CONTENT_TAG }
    .mapIndexed { n, a -> InlineOccurrence(inlineOccurrenceId(a.annotation, n), a.annotation, text.substring(a.start, a.end)) }

  /** One inline content occurrence ([inlineOccurrences]). */
  @KeliverGeneratedApi
  public class InlineOccurrence(public val wireId: String, public val id: String, public val alternateText: String)

  private fun inlineOccurrenceId(id: String, occurrence: Int) = "$id#$occurrence"

  /** One annotation over `start` until `end`. Internal: the guest names them by building them (`withStyle`, `withLink`, …). */
  internal sealed class Annotated(val start: Int, val end: Int) {
    abstract fun moved(start: Int, end: Int): Annotated
    abstract fun toWire(links: MutableList<LinkAnnotation>, place: Place?): JsonElement

    class Span(val style: SpanStyle, start: Int, end: Int) : Annotated(start, end) {
      override fun moved(start: Int, end: Int) = Span(style, start, end)
      override fun toWire(links: MutableList<LinkAnnotation>, place: Place?): JsonElement {
        val here = if (place != null && style.placed) style.inPlace(place) else style
        return AnnotatedStringWire.styled(AnnotatedStringWire.SPAN, start, end, SpanStyleCodec.toJson(here))
      }
      override fun equals(other: Any?) = other is Span && other.start == start && other.end == end && other.style == style
      override fun hashCode() = 31 * (31 * start + end) + style.hashCode()
    }

    class Paragraph(val style: ParagraphStyle, start: Int, end: Int) : Annotated(start, end) {
      override fun moved(start: Int, end: Int) = Paragraph(style, start, end)
      override fun toWire(links: MutableList<LinkAnnotation>, place: Place?) =
        AnnotatedStringWire.styled(AnnotatedStringWire.PARAGRAPH, start, end, ParagraphStyleCodec.toJson(style))
      override fun equals(other: Any?) = other is Paragraph && other.start == start && other.end == end && other.style == style
      override fun hashCode() = 31 * (31 * start + end) + style.hashCode() + 1
    }

    class Link(val link: LinkAnnotation, start: Int, end: Int) : Annotated(start, end) {
      override fun moved(start: Int, end: Int) = Link(link, start, end)
      override fun toWire(links: MutableList<LinkAnnotation>, place: Place?): JsonElement {
        val id = if (link.linkInteractionListener != null) links.size.also { links += link } else -1
        val styles = link.styles?.let { TextLinkStylesCodec.toJson(if (place != null) it.at(place) else it) }
        return when (link) {
          is LinkAnnotation.Url -> AnnotatedStringWire.link(AnnotatedStringWire.URL, start, end, link.url, styles, id)
          is LinkAnnotation.Clickable -> AnnotatedStringWire.link(AnnotatedStringWire.CLICKABLE, start, end, link.tag, styles, id)
        }
      }
      override fun equals(other: Any?) = other is Link && other.start == start && other.end == end && other.link == link
      override fun hashCode() = 31 * (31 * start + end) + link.hashCode()
    }

    class Text(val tag: String, val annotation: String, start: Int, end: Int) : Annotated(start, end) {
      override fun moved(start: Int, end: Int) = Text(tag, annotation, start, end)
      override fun toWire(links: MutableList<LinkAnnotation>, place: Place?) = AnnotatedStringWire.string(start, end, tag, annotation)
      override fun equals(other: Any?) = other is Text && other.start == start && other.end == end && other.tag == tag && other.annotation == annotation
      override fun hashCode() = 31 * (31 * (31 * start + end) + tag.hashCode()) + annotation.hashCode()
    }
  }

  /** Compose's `AnnotatedString.Builder`: text appended, annotations pushed and popped (a stack) or added over a range. */
  public class Builder(capacity: Int = 16) : Appendable {
    private val text = StringBuilder(capacity)

    /**
     * The annotations in APPLICATION order: the order they were pushed or added, as Compose's builder keeps them (a later
     * style wins where styles overlap, and that is how the host applies them). A pushed one is in the list from its push;
     * its end is set when it is popped.
     */
    private val entries = mutableListOf<Entry>()
    private val open = mutableListOf<Entry>()

    private class Entry(val make: (Int, Int) -> Annotated, val start: Int, var end: Int)

    private fun done(a: Annotated) {
      entries += Entry({ _, _ -> a }, a.start, a.end)
    }

    /** The length of the text so far. */
    public val length: Int get() = text.length

    override fun append(value: CharSequence?): Builder = apply { text.append(value) }
    override fun append(value: CharSequence?, startIndex: Int, endIndex: Int): Builder = apply { text.append(value, startIndex, endIndex) }
    override fun append(value: Char): Builder = apply { text.append(value) }

    public fun append(text: String) {
      this.text.append(text)
    }

    /** Appends [text] with its annotations, moved to where it lands. */
    public fun append(text: AnnotatedString) {
      val offset = this.text.length
      this.text.append(text.text)
      text.annotations.forEach { done(it.moved(it.start + offset, it.end + offset)) }
    }

    /** Appends the part [start] until [end] of [text], with the annotations over it. */
    public fun append(text: AnnotatedString, start: Int, end: Int) {
      append(text.subSequence(start, end))
    }

    public fun addStyle(style: SpanStyle, start: Int, end: Int) {
      done(Annotated.Span(style, start, end))
    }

    public fun addStyle(style: ParagraphStyle, start: Int, end: Int) {
      done(Annotated.Paragraph(style, start, end))
    }

    public fun addStringAnnotation(tag: String, annotation: String, start: Int, end: Int) {
      done(Annotated.Text(tag, annotation, start, end))
    }

    public fun addLink(url: LinkAnnotation.Url, start: Int, end: Int) {
      done(Annotated.Link(url, start, end))
    }

    public fun addLink(clickable: LinkAnnotation.Clickable, start: Int, end: Int) {
      done(Annotated.Link(clickable, start, end))
    }

    /** Starts [style] at the current end of the text; [pop] ends it. Returns the index [pop] takes. */
    public fun pushStyle(style: SpanStyle): Int = push { s, e -> Annotated.Span(style, s, e) }

    public fun pushStyle(style: ParagraphStyle): Int = push { s, e -> Annotated.Paragraph(style, s, e) }

    public fun pushStringAnnotation(tag: String, annotation: String): Int = push { s, e -> Annotated.Text(tag, annotation, s, e) }

    public fun pushLink(link: LinkAnnotation): Int = push { s, e -> Annotated.Link(link, s, e) }

    private fun push(make: (Int, Int) -> Annotated): Int {
      val entry = Entry(make, text.length, UNSET)
      entries += entry
      open += entry
      return open.size - 1
    }

    /** Ends the last pushed annotation here. */
    public fun pop() {
      check(open.isNotEmpty()) { "Nothing to pop." }
      open.removeAt(open.size - 1).end = text.length
    }

    /** Ends the annotation [index] (the value its push returned) and every one pushed after it. */
    public fun pop(index: Int) {
      check(index < open.size) { "$index should be less than ${open.size}" }
      while (open.size - 1 >= index) pop()
    }

    /** Ends every annotation still open at the end of the text, and builds the string. */
    public fun toAnnotatedString(): AnnotatedString {
      // Compose ends an open annotation at the end of the text without popping the builder: so does this.
      return AnnotatedString(text.toString(), entries.map { it.make(it.start, if (it.end == UNSET) text.length else it.end) })
    }

    private companion object {
      const val UNSET = -1
    }
  }
}

/** The text with [style] over all of it (Compose's `AnnotatedString(text, spanStyle, paragraphStyle)`). */
public fun AnnotatedString(text: String, spanStyle: SpanStyle, paragraphStyle: ParagraphStyle? = null): AnnotatedString =
  buildAnnotatedString {
    append(text)
    addStyle(spanStyle, 0, text.length)
    if (paragraphStyle != null) addStyle(paragraphStyle, 0, text.length)
  }

/** The text with [paragraphStyle] over all of it. */
public fun AnnotatedString(text: String, paragraphStyle: ParagraphStyle): AnnotatedString =
  buildAnnotatedString {
    append(text)
    addStyle(paragraphStyle, 0, text.length)
  }

/** Compose's `buildAnnotatedString`: [builder] runs in the guest against a recording [AnnotatedString.Builder]. */
public inline fun buildAnnotatedString(builder: AnnotatedString.Builder.() -> Unit): AnnotatedString =
  AnnotatedString.Builder().apply(builder).toAnnotatedString()

/** Applies [style] to what [block] appends. */
public inline fun <R : Any> AnnotatedString.Builder.withStyle(style: SpanStyle, block: AnnotatedString.Builder.() -> R): R {
  val index = pushStyle(style)
  return try {
    block(this)
  } finally {
    pop(index)
  }
}

/** Applies [style] to the paragraphs [block] appends. */
public inline fun <R : Any> AnnotatedString.Builder.withStyle(style: ParagraphStyle, block: AnnotatedString.Builder.() -> R): R {
  val index = pushStyle(style)
  return try {
    block(this)
  } finally {
    pop(index)
  }
}

/** Attaches a string annotation to what [block] appends. */
public inline fun <R : Any> AnnotatedString.Builder.withAnnotation(tag: String, annotation: String, block: AnnotatedString.Builder.() -> R): R {
  val index = pushStringAnnotation(tag, annotation)
  return try {
    block(this)
  } finally {
    pop(index)
  }
}

/** Makes what [block] appends a link ([LinkAnnotation.Url] or [LinkAnnotation.Clickable]). */
public inline fun <R : Any> AnnotatedString.Builder.withLink(link: LinkAnnotation, block: AnnotatedString.Builder.() -> R): R {
  val index = pushLink(link)
  return try {
    block(this)
  } finally {
    pop(index)
  }
}

/**
 * Compose's `LinkAnnotation`: a link over a range of text. [LinkAnnotation.Url] opens [LinkAnnotation.Url.url] (or runs
 * its listener, which then replaces that); [LinkAnnotation.Clickable] runs its listener. The listener stays in the guest:
 * the host's `Text` sends the tapped link's id back (docs/COMPOSE_GENERATOR_DESIGN.md §38).
 */
@Immutable
public sealed class LinkAnnotation {
  public abstract val styles: TextLinkStyles?
  public abstract val linkInteractionListener: LinkInteractionListener?

  public class Url(
    public val url: String,
    override val styles: TextLinkStyles? = null,
    override val linkInteractionListener: LinkInteractionListener? = null,
  ) : LinkAnnotation() {
    override fun equals(other: Any?): Boolean = other is Url && other.url == url && other.styles == styles && other.linkInteractionListener == linkInteractionListener
    override fun hashCode(): Int = 31 * (31 * url.hashCode() + (styles?.hashCode() ?: 0)) + (linkInteractionListener?.hashCode() ?: 0)
    override fun toString(): String = "LinkAnnotation.Url($url)"
  }

  public class Clickable(
    public val tag: String,
    override val styles: TextLinkStyles? = null,
    override val linkInteractionListener: LinkInteractionListener?,
  ) : LinkAnnotation() {
    override fun equals(other: Any?): Boolean = other is Clickable && other.tag == tag && other.styles == styles && other.linkInteractionListener == linkInteractionListener
    override fun hashCode(): Int = 31 * (31 * tag.hashCode() + (styles?.hashCode() ?: 0)) + (linkInteractionListener?.hashCode() ?: 0)
    override fun toString(): String = "LinkAnnotation.Clickable($tag)"
  }
}

/** Compose's `LinkInteractionListener`: what a tap on a link runs, in the guest. */
public fun interface LinkInteractionListener {
  public fun onClick(link: LinkAnnotation)
}
