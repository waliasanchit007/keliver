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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * An app's own `VisualTransformation` on the host (docs/COMPOSE_GENERATOR_DESIGN.md §58): the guest ran the author's `filter`, [wire]
 * holds what it gave for the widget's text ([guestText]) and for the texts likely to come next. The field asks for the text it SHOWS, which is
 * ahead of the guest's until the guest has answered a keystroke ([SentTransformation]).
 */
@Composable
internal fun rememberHostVisualTransformation(wire: TransformedTextWire, guestText: String): VisualTransformation {
  val parsed = remember(wire, guestText) { ParsedTransformation.of(wire, guestText) }
  // A span's theme colour follows the theme, so annotated texts are built in the composition.
  val base = parsed.base.toShown()
  val ahead = parsed.ahead.map { it.toAhead() }
  return remember(parsed, base.text, ahead.map { it.shown.text }) { SentTransformation(base, ahead) }
}

/** [TransformedTextWire], read. What cannot be read is reported (never with the text) and left out; nothing here throws. */
internal class ParsedTransformation private constructor(val base: Result, val ahead: List<Entry>) {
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
        Result(source, "\u2022".repeat(source.length), null, IntArray(source.length + 1) { it }, IntArray(source.length + 1) { it })
      }
      val ahead = (root?.get(TransformedTextWire.AHEAD) as? JsonArray).orEmpty().mapNotNull { json ->
        try {
          entry(json.jsonArray, source)
        } catch (e: Exception) {
          reportMismatchOnce("visual transformation: a result sent ahead could not be read (${e::class.simpleName}); skipped")
          null
        }
      }
      return ParsedTransformation(base, ahead)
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
        if (flat[i + 2] !in FORMS) return null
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
 * starts from the result whose original text is nearest to X, the guest's or one it sent ahead, and carries what is left of the edit
 * over ([Shown.carriedTo]). It depends on X and the guest's last message alone, so the same frame is drawn however X came about.
 */
internal class SentTransformation(private val base: Shown, private val ahead: List<Ahead>) : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText = shownFor(text.text).let { TransformedText(it.text, it) }

  fun shownFor(now: String): Shown {
    var nearest = base
    var edit = Edit.between(base.source, now)
    for (entry in ahead) {
      if (edit.size == 0) break
      val shown = entry.forText(now) ?: continue
      val rest = Edit.between(shown.source, now)
      if (rest.size < edit.size) {
        nearest = shown
        edit = rest
      }
    }
    return if (edit.size == 0) nearest else nearest.carriedTo(now, edit, hidesTyped = ahead.any { it.hidesTyped })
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

/** The forms of a hole this host knows. */
private val FORMS = TransformedTextWire.AS_TYPED..TransformedTextWire.LOWER

private fun Char.drawnIn(form: Int): Char = when (form) {
  TransformedTextWire.UPPER -> uppercaseChar()
  TransformedTextWire.LOWER -> lowercaseChar()
  else -> this
}

/** A result sent ahead: for [shown]'s source alone or, with [holes], for any characters of [insert]'s kinds typed at [at]. */
internal class Ahead(val shown: Shown, private val at: Int, private val insert: String, private val holes: IntArray?) {
  /** Characters typed there are not shown: the author's transformation is a mask (or takes no more of them). */
  val hidesTyped: Boolean get() = insert.isNotEmpty() && holes != null && holes.isEmpty()

  /** The result with the characters [now] has at [at], or null when they are of other kinds. */
  fun forText(now: String): Shown? {
    if (holes == null) return shown
    if (at + insert.length > now.length) return null
    for (j in insert.indices) {
      if (TransformedTextWire.kindOf(now[at + j]) != TransformedTextWire.kindOf(insert[j])) return null
    }
    val text = shown.text.text.toCharArray()
    for (i in holes.indices step 3) text[holes[i]] = now[at + holes[i + 1]].drawnIn(holes[i + 2])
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
   * [edit] (which makes [now] of [source]) carried over: deleted characters take what they show with them, inserted ones are drawn as
   * the character before them is. Everything else stays where it is, so a separator can be in the wrong place until the guest's answer.
   */
  fun carriedTo(now: String, edit: Edit, hidesTyped: Boolean): Shown {
    val typed = drawnAfter(edit.start, now.substring(edit.start, edit.start + edit.inserted), hidesTyped)
    return without(edit.start, edit.end).with(edit.start, edit.inserted, typed, now)
  }

  /**
   * What [typed] looks like at [at]: as the character before it does (at the start, the first one): as typed, in its case, or as its mask.
   * Never clear where characters are hidden. A `*` in a text masked with `*` looks as if it were shown: when another character is
   * hidden behind the same one, or typed characters are known not to be shown ([hidesTyped]), nothing is drawn until the answer.
   */
  private fun drawnAfter(at: Int, typed: String, hidesTyped: Boolean): String {
    if (source.isEmpty()) return ""
    val neighbour = maxOf(at - 1, 0)
    val form = formAt(neighbour)
      // Half of an emoji is not drawn.
      ?: return placeAt(neighbour).firstOrNull { !it.isWhitespace() && !it.isSurrogate() }?.toString().orEmpty().repeat(typed.length)
    val shown = source[neighbour].drawnIn(form)
    if (hidesTyped || source.indices.any { formAt(it) == null && shown in placeAt(it) }) return ""
    return CharArray(typed.length) { typed[it].drawnIn(form) }.concatToString()
  }

  /** What is shown for the original character at [offset], with a separator after it. */
  private fun placeAt(offset: Int): CharSequence = text.text.subSequence(toTransformed[offset], toTransformed[offset + 1])

  /** How that character is drawn there: a hole's form, or null when it is hidden. */
  private fun formAt(offset: Int): Int? {
    val place = placeAt(offset)
    return FORMS.firstOrNull { source[offset].drawnIn(it) in place }
  }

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
      IntArray(toOriginal.size - goneShown) { if (it <= from) minOf(toOriginal[it], start) else maxOf(toOriginal[it + goneShown], end) - gone },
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
      IntArray(toOriginal.size + shown) {
        when {
          it <= place -> minOf(toOriginal[it], at)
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
  return AnnotatedString(text, spanStyles.moved(), paragraphStyles.moved())
}
