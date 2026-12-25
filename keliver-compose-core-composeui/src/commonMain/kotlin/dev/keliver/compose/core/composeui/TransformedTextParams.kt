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

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.TransformedTextWire
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * An app's own `VisualTransformation` on the host (docs/COMPOSE_GENERATOR_DESIGN.md §59): the guest ran the author's `filter`, [wire]
 * holds what it gave for the widget's text ([guestText]) and for the texts likely to come next. The field asks for the text it SHOWS, which is
 * ahead of the guest's until the guest has answered a keystroke ([SentTransformation]).
 */
@Composable
internal fun rememberHostVisualTransformation(wire: TransformedTextWire, guestText: String): VisualTransformation {
  val parsed = remember(wire, guestText) { ParsedTransformation.of(wire, guestText) }
  // A span's theme colour follows the theme, so annotated texts are built in the composition.
  val base = parsed.base.toShown()
  val ahead = parsed.ahead.map { it.toAhead() }
  return remember(parsed, base.text, ahead.map { it.shown.text }) { SentTransformation(base, ahead, parsed.visible) }
}

/** [TransformedTextWire], read. What cannot be read is reported (never with the text) and left out; nothing here throws. */
internal class ParsedTransformation private constructor(val base: Result, val ahead: List<Entry>, val visible: List<Visible>) {
  class Result(
    val source: String,
    private val plain: String,
    private val annotated: ParsedAnnotatedString?,
    private val toTransformed: IntArray,
    private val toOriginal: IntArray,
  ) {
    @Composable
    fun toShown(): Shown = Shown(source, annotated?.toCompose() ?: AnnotatedString(plain), toTransformed, toOriginal)
  }

  class Entry(private val result: Result, private val at: Int, private val insert: String, private val holes: IntArray?) {
    @Composable
    fun toAhead(): Ahead = Ahead(result.toShown(), at, insert, holes)
  }

  companion object {
    fun of(wire: TransformedTextWire, guestText: String): ParsedTransformation {
      val root = wire.json as? JsonObject
      val source = (root?.get(TransformedTextWire.SOURCE) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: guestText
      val base = try {
        result(root!!, source)
      } catch (e: Exception) {
        // Whatever the app wanted to show, it may have been a mask: hidden is the harmless form.
        reportMismatchOnce("visual transformation: the result could not be read (${e::class.simpleName}); the characters are drawn hidden")
        val hidden = Result(source, "\u2022".repeat(source.length), null, IntArray(source.length + 1) { it }, IntArray(source.length + 1) { it })
        return ParsedTransformation(hidden, emptyList(), emptyList())
      }
      val visible = (root[TransformedTextWire.VISIBLE] as? JsonArray).orEmpty().take(TransformedTextWire.MOST).mapNotNull(::visible)
      val ahead = (root[TransformedTextWire.AHEAD] as? JsonArray).orEmpty().take(TransformedTextWire.MOST).mapNotNull { json ->
        try {
          entry(json.jsonArray, source)
        } catch (e: Exception) {
          reportMismatchOnce("visual transformation: a result sent ahead could not be read (${e::class.simpleName}); skipped")
          null
        }
      }
      return ParsedTransformation(base, ahead, visible)
    }

    /** Null for one this host cannot read whole: a newer guest may have narrowed it, and then the characters are hidden. */
    private fun visible(json: JsonElement): Visible? {
      val numbers = (json as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: return null } ?: return null
      if (numbers.size != 4 || numbers[3] !in TransformedTextWire.FORMS) return null
      return Visible(kinds = numbers[0], length = numbers[1], drawn = numbers[2], form = numbers[3])
    }

    private fun result(json: JsonObject, source: String): Result {
      val text = json.getValue(TransformedTextWire.TEXT)
      val plain = (if (text is JsonArray) text[0] else text).jsonPrimitive.content
      if (text is JsonArray) text[1].jsonArray // else ParsedAnnotatedString would read it as an empty text, which the offsets do not fit
      return Result(
        source = source,
        plain = plain,
        annotated = if (text is JsonArray) ParsedAnnotatedString.of(AnnotatedStringWire(text), NoLinks) else null,
        toTransformed = TransformedTextWire.offsets(json[TransformedTextWire.TO_TRANSFORMED], last = source.length, max = plain.length),
        toOriginal = TransformedTextWire.offsets(json[TransformedTextWire.TO_ORIGINAL], last = plain.length, max = source.length),
      )
    }

    private fun entry(json: JsonArray, source: String): Entry? {
      val at = json[0].jsonPrimitive.int
      val delete = json[1].jsonPrimitive.int
      require(at >= 0 && delete >= 0 && at <= source.length - delete)
      val insert = json[2].jsonPrimitive.content
      val shown = json[3].jsonObject
      val result = result(shown, source.replaceRange(at, at + delete, insert))
      val length = shown.getValue(TransformedTextWire.TEXT).let { if (it is JsonArray) it[0] else it }.jsonPrimitive.content.length
      val holes = json.getOrNull(4)?.takeIf { it !is JsonNull }?.let { holes(it, length, insert.length) ?: return null }
      return Entry(result, at, insert, holes)
    }

    /** The triples, or null when one has a form this host does not know (a newer guest's). */
    private fun holes(json: JsonElement, length: Int, inserted: Int): IntArray? {
      val flat = json.jsonArray.map { it.jsonPrimitive.int }.toIntArray()
      require(flat.size % 3 == 0)
      for (i in flat.indices step 3) {
        require(flat[i] in 0 until length && flat[i + 1] in 0 until inserted)
        if (flat[i + 2] !in TransformedTextWire.FORMS) return null
      }
      return flat
    }

    /** A link in a text field is text, as in Compose. */
    private val NoLinks = object : State<(Int) -> Unit> {
      override val value: (Int) -> Unit = {}
    }
  }
}

/**
 * The transformation the field runs. For the guest's own text it is the author's result. For another text X (the user is ahead of the guest) it
 * is a result sent ahead for exactly X, or else the last one with the edit carried over ([Shown.carriedTo]). It depends on X and the guest's last
 * message alone, so the same frame is drawn however X came about.
 *
 * **Hidden by default.** A character no result was sent for is drawn as typed only where the guest said that nothing is hidden in a text like
 * X ([visible]). Then the nearest result is the one to start from. Otherwise one sent ahead is not, unless it is a mask of its whole text: one
 * for one digit shows that digit, and the author's filter may hide it in a longer text ("the last four visible").
 */
internal class SentTransformation(
  private val base: Shown,
  private val ahead: List<Ahead>,
  private val visible: List<Visible>,
) : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText = shownFor(text.text).let { TransformedText(it.text, it) }

  fun shownFor(now: String): Shown {
    var nearest = base
    var edit = Edit.between(base.source, now)
    if (edit.size == 0) return base
    val clear = visible.firstOrNull { it.holdsFor(now) }
    for (entry in ahead) {
      val shown = entry.forText(now) ?: continue
      val rest = Edit.between(shown.source, now)
      if (rest.size == 0) return shown
      if (rest.size < edit.size && (clear != null || shown.showsNothing())) {
        nearest = shown
        edit = rest
      }
    }
    return nearest.carriedTo(now, edit, clear)
  }
}

/** What the guest found to be true of every text it knows of [kinds] and up to [length] characters: none is hidden ([TransformedTextWire.VISIBLE]). */
internal class Visible(private val kinds: Int, private val length: Int, private val drawn: Int, private val form: Int) {
  fun holdsFor(text: String): Boolean =
    (length < 0 || text.length <= length) && text.all { kinds and (1 shl TransformedTextWire.kindOf(it)) != 0 }

  /** The characters of [text] from [start] until [end] as they are shown: those from [drawn] on are not (a filter that takes so many). */
  fun draw(text: String, start: Int, end: Int): String = buildString {
    for (i in start until end) if (drawn < 0 || i < drawn) append(TransformedTextWire.drawnIn(text[i], form))
  }
}

/** What turns one text into another: the characters [start] until [end] go, [inserted] ones come. */
internal class Edit private constructor(val start: Int, val end: Int, val inserted: Int) {
  val size: Int get() = end - start + inserted

  companion object {
    fun between(before: String, now: String): Edit {
      val shorter = minOf(before.length, now.length)
      var prefix = 0
      while (prefix < shorter && before[prefix] == now[prefix]) prefix++
      var suffix = 0
      while (suffix < shorter - prefix && before[before.length - 1 - suffix] == now[now.length - 1 - suffix]) suffix++
      return Edit(prefix, before.length - suffix, now.length - suffix - prefix)
    }
  }
}

/** A result sent ahead: for [shown]'s source alone or, with [holes], for any characters of [insert]'s kinds typed at [at]. */
internal class Ahead(val shown: Shown, private val at: Int, private val insert: String, private val holes: IntArray?) {
  /** The result with the characters [now] has at [at], or null when they are of other kinds. */
  fun forText(now: String): Shown? {
    if (holes == null) return shown
    if (at + insert.length > now.length) return null
    for (j in insert.indices) {
      if (TransformedTextWire.kindOf(now[at + j]) != TransformedTextWire.kindOf(insert[j])) return null
    }
    val text = shown.text.text.toCharArray()
    for (i in holes.indices step 3) text[holes[i]] = TransformedTextWire.drawnIn(now[at + holes[i + 1]], holes[i + 2])
    return Shown(
      shown.source.replaceRange(at, at + insert.length, now.substring(at, at + insert.length)),
      AnnotatedString(text.concatToString(), shown.text.spanStyles, shown.text.paragraphStyles),
      shown.toTransformed,
      shown.toOriginal,
    )
  }
}

/**
 * [text] is what is shown for [source]. The offsets are inside the texts and never fall ([TransformedTextWire.offsets]), here and after each step
 * below: Compose measures between two of them.
 */
internal class Shown(
  val source: String,
  val text: AnnotatedString,
  val toTransformed: IntArray,
  val toOriginal: IntArray,
) : OffsetMapping {
  override fun originalToTransformed(offset: Int): Int = toTransformed[offset.coerceIn(0, toTransformed.size - 1)]
  override fun transformedToOriginal(offset: Int): Int = toOriginal[offset.coerceIn(0, toOriginal.size - 1)]

  /**
   * [edit] (which makes [now] of [source]) carried over: deleted characters take what they show with them, inserted ones are drawn as [clear]
   * says and, without it, never as typed. Everything else stays where it is, so a separator can be in the wrong place until the guest's answer.
   */
  fun carriedTo(now: String, edit: Edit, clear: Visible?): Shown {
    val typed = clear?.draw(now, edit.start, edit.start + edit.inserted) ?: maskAt(edit.start).repeat(edit.inserted)
    return without(edit.start, edit.end).with(edit.start, edit.inserted, typed, now)
  }

  /**
   * The mask of a character inserted at [at]: what the character before it (at the start, the first one) is hidden behind. Empty when that
   * one is not hidden, or there is none: nothing says what the author's filter shows for the new one, so it is not drawn until the answer.
   */
  private fun maskAt(at: Int): String {
    if (source.isEmpty()) return ""
    val neighbour = maxOf(at - 1, 0)
    // What is shown for it, with a separator after it.
    val place = text.text.substring(toTransformed[neighbour], toTransformed[neighbour + 1])
    if (source[neighbour].isIn(place)) return ""
    // Half of an emoji is not drawn.
    return place.firstOrNull { !it.isWhitespace() && !it.isSurrogate() }?.toString().orEmpty()
  }

  /** Whether no character of [source] can be read anywhere: a mask of all of it. */
  fun showsNothing(): Boolean = source.isNotEmpty() && source.none { it.isIn(text.text) }

  private fun Char.isIn(shown: String): Boolean = TransformedTextWire.FORMS.any { TransformedTextWire.drawnIn(this, it) in shown }

  private fun without(start: Int, end: Int): Shown {
    if (start == end) return this
    val gone = end - start
    val from = toTransformed[start]
    val to = toTransformed[end]
    val goneShown = to - from
    val moved = { offset: Int -> if (offset <= from) offset else maxOf(offset, to) - goneShown }
    return Shown(
      source.removeRange(start, end),
      text.edited(text.text.removeRange(from, to), moved, moved),
      IntArray(toTransformed.size - gone) { if (it <= start) toTransformed[it] else toTransformed[it + gone] - goneShown },
      // As in `with`: what is left after them and not drawn stays before a caret at the end.
      IntArray(toOriginal.size - goneShown) {
        if (it < from || (it == 0 && text.length > goneShown)) minOf(toOriginal[it], start) else maxOf(toOriginal[it + goneShown], end) - gone
      },
    )
  }

  private fun with(at: Int, count: Int, typed: String, now: String): Shown {
    if (count == 0) return this
    val place = toTransformed[at]
    val shown = typed.length
    // The characters belong to the one before them, and at the start to the one after: so do the spans.
    return Shown(
      now,
      text.edited(
        text.text.substring(0, place) + typed + text.text.substring(place),
        { if (it < place || it == 0) it else it + shown },
        { if (it < place || it == 0) it else it + shown },
      ),
      IntArray(toTransformed.size + count) {
        when {
          it <= at -> toTransformed[it]
          it < at + count -> place + minOf(it - at, shown)
          else -> toTransformed[it - count] + shown
        }
      },
      // Where they are drawn, or would be, is after them: a caret put there (the end of the text) must not come before what is not drawn yet.
      IntArray(toOriginal.size + shown) {
        when {
          it < place || (it == 0 && text.isNotEmpty()) -> minOf(toOriginal[it], at)
          it < place + shown -> at + it - place
          else -> maxOf(toOriginal[it - shown], at) + count
        }
      },
    )
  }
}

/** This text's styles over [text], each range moved; one that is left empty is dropped. (String annotations and links draw nothing in a text field.) */
private fun AnnotatedString.edited(text: String, start: (Int) -> Int, end: (Int) -> Int): AnnotatedString {
  if (spanStyles.isEmpty() && paragraphStyles.isEmpty()) return AnnotatedString(text)
  fun <T> List<AnnotatedString.Range<T>>.moved() = mapNotNull { range ->
    val from = start(range.start)
    val to = end(range.end)
    if (from < to) AnnotatedString.Range(range.item, from, to, range.tag) else null
  }
  // Compose checks paragraphs in the order of their starts, the outer one first. Two starts can become one here: sorted before, they keep that order.
  return AnnotatedString(text, spanStyles.moved(), paragraphStyles.sortedBy { it.start }.moved())
}
