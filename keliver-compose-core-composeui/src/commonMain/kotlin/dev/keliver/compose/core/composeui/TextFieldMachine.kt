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

/**
 * The host's side of a text field whose value the guest owns (MS4-17, U76; design §45.2): what the field shows and what it sends, from the
 * user's edits and the guest's answers, which are late. No Compose, no clock. Every character has an identity, so what the guest
 * did to a text and what the user did to it since are applied together by character, never by position.
 *
 * 1. An edit is made on what is shown, is sent at once, and is numbered; the guest's answer names the last number it handled ([answered]).
 * 2. While an event is unanswered, nothing the user typed leaves the field, except with text the guest itself had and took away.
 * 3. Once all is answered and nothing waits, the field shows the guest's value, whatever it is: the author's rule wins.
 * 4. The base of an answer is what the guest itself last had: its last drawn text ([guest], an adopted one included) for a change without a new
 *    event, that and the event it answers for one with.
 * 5. Text both had and the guest dropped (a clear on Send) leaves the field at once, and stays away although events sent before bring it back
 *    to the guest.
 * 6. A guest's text for an event that only differs by its rule (a formatter, a filter, a cap) changes nothing until rule 3; if the guest then
 *    echoes a later event, it was no rule but a text set once (a chip), and it is put into the field.
 * 7. A field changed by 5 or 6 is `merged`: it is sent only when the last event is answered, or right before another event of the field.
 * 8. A guest that shows an earlier text of the user's is late, not refusing: nothing changes, and it takes away only what it had shown.
 * 9. The caret stays beside the character it was beside; the composing region stays if all of its characters do.
 * 10. Texts are kept only for unanswered events, and the last one answered.
 */
internal class TextFieldMachine(
  initial: TextFieldValue,
  /** The number of the last event the guest has handled. A field made anew over a living guest widget starts at its count. */
  answered: Int,
  /** A `TextFieldValue` field: the guest owns selection and composing region too, and hears of them. */
  private val values: Boolean,
) {
  /** A text and the identity of each of its characters. */
  private class Doc(val text: String, val ids: IntArray)

  /** A guest's text that is either its rule or was set once: [removed] of the user's characters, and the text itself. */
  private class Doubt(val removed: Set<Int>, val doc: Doc)

  private var nextId = 0

  var shown: TextFieldValue = initial
    private set
  private var shownIds = fresh(initial.text.length)

  var answered: Int = answered
    private set
  var sent: Int = answered
    private set

  /** What the guest last drew. */
  private var guestValue = initial
  private var guest = Doc(initial.text, shownIds)

  /** What the guest will hold once it has handled everything sent (its own answer, when that was adopted). */
  private var last = guest

  /** The texts sent, from the one last answered on. */
  private val events = HashMap<Int, Doc>()

  /** A value field: the last value both sides hold. A guest value equal to it is an echo. */
  private var agreed = initial

  /** The field shows a merge the guest does not know. */
  private var merged = false

  /** A selection move not yet sent. */
  var selectionHeld: Boolean = false
    private set

  private var doubt: Doubt? = null

  /** The user's characters a guest left out while its own text did not move: refused, or not yet drawn. */
  private val refused = HashSet<Int>()

  /** Characters adopting the guest's text took out: a late guest can still bring them. */
  private val adoptedAway = HashSet<Int>()

  /** The guest has shown an earlier text of the user's: it draws its state a frame late. */
  private var late = false

  /** The number of the last event sent before the field's own other event (a keyboard action), or -1. */
  private var actionAt = -1

  /** Whether [flush] has something for the next frame. */
  val waiting: Boolean get() = (merged || selectionHeld) && answered >= sent

  /** The user's edit. Returns the value to send now, or null. */
  fun edit(new: TextFieldValue): TextFieldValue? {
    val old = shown
    if (new == old) return null
    if (new.text != old.text) {
      val c = userChange(old, new)
      shownIds = shownIds.copyOfRange(0, c.start) + fresh(c.inserted.length) + shownIds.copyOfRange(c.end, shownIds.size)
    }
    shown = new
    if (new.text != old.text || (values && new.composition != old.composition)) return send()
    if (values) selectionHeld = true
    return null
  }

  /** The next frame, or with [now] right before another event of the field, or before it leaves. Returns the value to send, or null. */
  fun flush(now: Boolean): TextFieldValue? {
    val out = when {
      !now && answered < sent -> null
      merged || (selectionHeld && shown != agreed) -> send()
      else -> null
    }
    if (out == null && (now || answered >= sent)) selectionHeld = false
    if (now) actionAt = sent
    return out
  }

  private fun send(): TextFieldValue {
    selectionHeld = false
    merged = false
    agreed = shown
    last = Doc(shown.text, shownIds)
    events[++sent] = last
    return shown
  }

  /** What the guest drew: its [value], and the [count] of events it has handled. */
  fun answer(count: Int, value: TextFieldValue) {
    if (count == answered && value == guestValue) return
    if (count < answered) return
    if (count > sent) sent = count
    val moved = count > answered
    val event = events[count] ?: guest
    val g = label(value.text, event, moved)
    val settled = count >= sent && !merged
    if (settled && !(moved && late && g.text != event.text && dropped(g, event).isNotEmpty())) {
      if (!retry(g, event, moved)) adopt(value, g, event)
    } else {
      judge(g, event, count, moved)
      if (merged && shownIds.contentEquals(last.ids)) merged = false
      if (count >= sent && (!merged || shown.text == value.text)) adopt(value, g, event)
    }
    guestValue = value
    guest = g
    answered = count
    val done = events.keys.filter { it < count }
    done.forEach { events.remove(it) }
  }

  // Rules 4, 5, 6 and 8, while something is unanswered or a merge waits.
  private fun judge(g: Doc, event: Doc, count: Int, moved: Boolean) {
    val inG = g.ids.toHashSet()
    if (!moved) {
      // No event between: this is the guest's own doing, or the state of the event before, late.
      if (g.text == event.text && g.text != guest.text) late = true
      val gone = (if (g.text == event.text) guest.ids.toHashSet() else (guest.ids + event.ids).toHashSet()) - inG
      val had = guest.ids.toHashSet()
      val inShown = shownIds.toHashSet()
      val inEvent = event.ids.toHashSet()
      apply(gone, g) { it !in had && it !in inShown && (it !in inEvent || it in adoptedAway) }
      return
    }
    val earlier = doubt
    doubt = null
    val lateEcho = g.text != event.text && g.text != guest.text && events.any { it.key in answered until count && it.value.text == g.text }
    if (lateEcho) late = true
    when {
      g.text == event.text -> {
        refused.clear()
        val inEvent = event.ids.toHashSet()
        if (earlier != null && earlier.removed.isNotEmpty() && inEvent.containsAll(earlier.removed)) {
          val inShown = shownIds.toHashSet()
          apply(earlier.removed, earlier.doc) { it !in inEvent && it !in inShown }
        }
      }
      g.text == guest.text -> {
        val action = if (actionAt in answered + 1..count) events[actionAt] else null
        if (action != null) apply(action.ids.toHashSet() - inG, g) { false } else refused += event.ids.toHashSet() - inG
      }
      lateEcho -> refused -= inG
      else -> {
        val dropped = dropped(g, event)
        val strange = event.ids.none { it in inG } && guest.ids.none { it in inG }
        val all = event.ids.toHashSet() - inG
        when {
          dropped.isNotEmpty() && strange -> apply(if (late) dropped else all, g) { true }
          else -> {
            if (dropped.isNotEmpty()) apply(dropped, g) { false }
            doubt = Doubt(all, g)
          }
        }
      }
    }
  }

  /** The characters the user still had in [event] and the guest had drawn before, that [g] does not have. */
  private fun dropped(g: Doc, event: Doc): Set<Int> {
    val known = guest.ids.toHashSet()
    known.retainAll(event.ids.toHashSet())
    known.removeAll(g.ids.toHashSet())
    return known
  }

  // A guest that refuses a whole value for one bad character also refused the good ones typed after it: they are offered again without it.
  private fun retry(g: Doc, event: Doc, moved: Boolean): Boolean {
    if (!moved || refused.isEmpty() || g.text != guest.text) return false
    val inG = g.ids.toHashSet()
    val bad = refused.toHashSet()
    refused.clear()
    if (event.ids.none { it !in inG && it !in bad }) return false
    apply(bad, g) { false }
    adoptedAway += bad
    return merged
  }

  // Rule 3. A caret at the end of a String field stays at the end; a value field takes the guest's selection, but a newer move over the same
  // text stays.
  private fun adopt(value: TextFieldValue, g: Doc, event: Doc) {
    merged = false
    doubt = null
    refused.clear()
    adoptedAway.clear()
    if (g.text != shown.text) {
      adoptedAway += event.ids.toHashSet() - g.ids.toHashSet()
      shownIds = g.ids
    }
    last = Doc(g.text, shownIds)
    if (values) {
      if (value != agreed) {
        agreed = value
        if (value != shown) {
          if (selectionHeld && value.text == shown.text) {
            shown = value.copy(selection = shown.selection, composition = shown.composition)
          } else {
            shown = value
            selectionHeld = false
          }
        }
      } else if (value.text != shown.text) {
        shown = value
      }
    } else if (value.text != shown.text) {
      val old = shown.selection
      val end = value.text.length
      val atEnd = old.collapsed && old.end >= shown.text.length
      shown = TextFieldValue(value.text, if (atEnd) TextRange(end) else TextRange(old.start.coerceAtMost(end), old.end.coerceAtMost(end)))
    }
  }

  /** Takes [gone] out of the field, and puts in the characters of [from] that [wanted] names, beside their neighbours there (rule 9). */
  private fun apply(gone: Set<Int>, from: Doc, wanted: (Int) -> Boolean) {
    val old = shown
    val oldIds = shownIds
    val at = HashMap<Int, Int>()
    oldIds.forEachIndexed { i, id -> at[id] = i }
    // Where each run of new characters goes, as an index in the old text.
    val put = HashMap<Int, MutableList<Int>>()
    var i = 0
    while (i < from.ids.size) {
      if (!wanted(from.ids[i])) {
        i++
        continue
      }
      val start = i
      while (i < from.ids.size && wanted(from.ids[i])) i++
      val before = (start - 1 downTo 0).firstNotNullOfOrNull { at[from.ids[it]] }
      val after = (i until from.ids.size).firstNotNullOfOrNull { at[from.ids[it]] }
      val place = before?.plus(1) ?: after ?: oldIds.indexOfFirst { it in gone }.coerceAtLeast(0)
      put.getOrPut(place) { mutableListOf() } += start until i
    }
    if (put.isEmpty() && oldIds.none { it in gone }) return
    val text = StringBuilder()
    val ids = ArrayList<Int>(oldIds.size)
    val to = IntArray(oldIds.size + 1)
    for (o in 0..oldIds.size) {
      put[o]?.forEach {
        text.append(from.text[it])
        ids += from.ids[it]
      }
      to[o] = ids.size
      if (o < oldIds.size && oldIds[o] !in gone) {
        text.append(old.text[o])
        ids += oldIds[o]
      }
    }
    val region = old.composition?.takeIf { c -> (c.min until c.max).none { oldIds[it] in gone } && (c.min + 1 until c.max).none { it in put } }
    shownIds = ids.toIntArray()
    shown = TextFieldValue(
      text.toString(),
      TextRange(to[old.selection.start], to[old.selection.end]),
      region?.let { TextRange(to[it.min], to[it.min] + it.length) },
    )
    merged = true
  }

  /** The guest's [text] with the identities it shares with the event it answers and with what it drew before. */
  private fun label(text: String, event: Doc, moved: Boolean): Doc {
    val exact = when (text) {
      event.text -> event
      guest.text -> guest
      else -> events.values.firstOrNull { it.text == text }
    }
    if (exact != null) return Doc(text, exact.ids)
    val first = if (moved) event else guest
    val second = if (moved) guest else event
    val ids = IntArray(text.length) { NONE }
    val used = HashSet<Int>()
    for (base in listOf(first, second)) {
      val c = change(base.text, text)
      fun take(i: Int, id: Int) {
        if (ids[i] == NONE && used.add(id)) ids[i] = id
      }
      for (i in 0 until c.start) take(i, base.ids[i])
      val delta = text.length - base.text.length
      for (i in c.end until base.text.length) take(i + delta, base.ids[i])
    }
    for (i in ids.indices) if (ids[i] == NONE) ids[i] = nextId++
    return Doc(text, ids)
  }

  private fun fresh(count: Int) = IntArray(count) { nextId++ }

  private companion object {
    const val NONE = -1
  }
}

/** One changed span: `[start, end)` of the base text replaced by [inserted]. Empty when nothing changed. */
internal class TextChange(val start: Int, val end: Int, val inserted: String)

/** The user's change: over a selection it is the whole selection that was replaced, whatever letters the new text shares with it. */
private fun userChange(old: TextFieldValue, new: TextFieldValue): TextChange {
  val s = old.selection
  val tail = old.text.length - s.max
  if (!s.collapsed && new.selection.collapsed && new.selection.end == new.text.length - tail && new.selection.end >= s.min &&
    new.text.startsWith(old.text.substring(0, s.min)) && new.text.endsWith(old.text.substring(s.max))
  ) {
    return TextChange(s.min, s.max, new.text.substring(s.min, new.selection.end))
  }
  return change(old.text, new.text, if (new.selection.collapsed) new.selection.end else -1)
}

/**
 * The one span in which [new] differs from [base]. With a [caret] in [new], the change is taken to end at the caret when the
 * text after the caret is [base]'s end (so a letter typed into a run of the same letter is placed where it was typed);
 * otherwise the change is found from the front. A surrogate pair is never split.
 */
internal fun change(base: String, new: String, caret: Int = -1): TextChange {
  val shortest = minOf(base.length, new.length)
  var suffix: Int
  var prefix = 0
  if (caret in 0..new.length && base.endsWith(new.substring(caret))) {
    suffix = new.length - caret
    while (prefix < shortest - suffix && base[prefix] == new[prefix]) prefix++
  } else {
    while (prefix < shortest && base[prefix] == new[prefix]) prefix++
    suffix = 0
    while (suffix < shortest - prefix && base[base.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
  }
  if (prefix > 0 && base[prefix - 1].isHighSurrogate()) prefix--
  if (suffix > 0 && base[base.length - suffix].isLowSurrogate()) suffix--
  return TextChange(prefix, base.length - suffix, new.substring(prefix, new.length - suffix))
}
