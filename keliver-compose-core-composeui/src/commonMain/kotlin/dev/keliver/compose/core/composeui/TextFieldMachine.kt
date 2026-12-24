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
 * 4. The base of an answer is what the guest itself last had: its last drawn text ([guest], an adopted one included), and for an answer to a new
 *    event that event's text too.
 * 5. Text both had and the guest dropped (a clear on Send) leaves the field at once, and stays away although events sent before bring it back
 *    to the guest.
 * 6. A guest's text that may be its rule (a formatter, a filter, a cap) changes nothing until rule 3; if the guest then echoes a later event as it
 *    was, it was no rule but a text set once (a chip), and it is put into the field.
 * 7. A field changed by 5 or 6 is [merged]: it is sent only when the last event is answered, or right before another event of the field.
 * 8. A guest that shows an earlier text may be late (its state lands a frame after the event), not refusing: such an answer to the last event
 *    is adopted only [LATE_FRAMES] frames later ([PROMPT_FRAMES] once it drew an event's own characters at once), and a late guest takes away
 *    only what it had drawn.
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
  private class Doc(val text: String, val ids: IntArray) {
    val set: Set<Int> by lazy(LazyThreadSafetyMode.NONE) { ids.toHashSet() }
  }

  /**
   * A guest's text that is either its rule or was set once ([doc]): the event's characters it lacks ([removed]), those of them it had [drawn], and the
   * characters that are its [own]; [strange] if it shares none with the event.
   */
  private class Doubt(val removed: Set<Int>, val drawn: Set<Int>, val doc: Doc, val strange: Boolean, val own: Set<Int>)

  /** An answer to the last event that may be late: adopted when [frames] have passed and nothing newer came. */
  private class Suspect(val value: TextFieldValue, val doc: Doc, val event: Doc, var frames: Int)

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

  /** The number of the last event that carried a merge, or -1. */
  private var mergedAt = -1

  /** A selection move not yet sent. */
  var selectionHeld: Boolean = false
    private set

  private var doubt: Doubt? = null
  private var suspect: Suspect? = null

  /** The user's characters a guest left out while its own text did not move: refused, or not yet drawn. */
  private val refused = HashSet<Int>()

  /** Characters the guest had not drawn, taken out by adopting its text: a late guest can still bring them. */
  private val adoptedAway = HashSet<Int>()

  /** The guest has drawn the text of the event it last answered as it was. */
  private var echoed = true

  /** The guest's last text was an earlier one than its count says. */
  private var lagging = false

  /** The guest's last text shares nothing with the event it answered. */
  private var wasSet = false

  /** The guest then drew the text it had lagged behind: it draws its state a frame late. */
  private var late = false

  /** The guest drew an event's own characters with its answer to it. */
  private var prompt = false

  /** The number of the last event sent before the field's own other event (a keyboard action), or -1. */
  private var actionAt = -1

  /** Whether [flush] has something to do on the next frame. */
  val waiting: Boolean get() = suspect != null || ((merged || selectionHeld) && answered >= sent)

  /** The user's edit. Returns the value to send now, or null. */
  fun edit(new: TextFieldValue): TextFieldValue? {
    val old = shown
    if (new == old) return null
    if (new.text != old.text) {
      val c = userChange(old, new)
      shownIds = shownIds.copyOfRange(0, c.start) + fresh(c.inserted.length) + shownIds.copyOfRange(c.end, shownIds.size)
      suspect?.let { s -> s.event.ids.filterTo(refused) { it !in s.doc.set } }
    }
    shown = new
    if (new.text != old.text || (values && new.composition != old.composition)) return send()
    if (values) selectionHeld = true
    return null
  }

  /** The next frame, or with [now] right before another event of the field, or before it leaves. Returns the value to send, or null. */
  fun flush(now: Boolean): TextFieldValue? {
    if (now) {
      val out = if (merged || (selectionHeld && shown != agreed)) send() else null
      selectionHeld = false
      actionAt = sent
      return out
    }
    val s = suspect
    if (s != null && --s.frames <= 0) {
      suspect = null
      if (!retry(s.doc, s.event)) adopt(s.value, s.doc, s.event, emptySet())
    }
    if (answered < sent) return null
    if (merged || (selectionHeld && shown != agreed)) return send()
    selectionHeld = false
    return null
  }

  private fun send(): TextFieldValue {
    selectionHeld = false
    if (merged) {
      // What was refused, or set, was in another text.
      refused.clear()
      doubt = null
      mergedAt = sent + 1
    }
    merged = false
    suspect = null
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
    val g = label(value.text, event, moved, count)
    val echo = g.text == event.text
    // An earlier text than the count says: refused, or late.
    val older = moved && events.any { it.key in answered until count && it.value.text == g.text }
    val behind = moved && !echo && (g.text == guest.text || (older && (late || g.text.isNotEmpty())))
    // The text of an event after another one for the same event: what it drew before was its state before the event.
    val overtaken = !moved && echo && !echoed && (late || g.text.isNotEmpty())
    // An earlier text of the user's, by its characters ([label]), with some that the event does not have: no rule makes that.
    val foreign = older && !echo && g.text != guest.text && events.values.any { it === g } && g.ids.any { it !in event.set }
    // The very text it had not drawn when it answered that event: no rule makes that either.
    val caughtUp = older && g.text != guest.text && (lagging || (wasSet && !echo)) && events[answered]?.text == g.text
    // Cleared by a keyboard action sent before this event: a guest that draws at once shows the event's text, or drew the clear without it.
    val clearedLate = moved && g.text.isEmpty() && guest.text.isNotEmpty() && event.text.isNotEmpty() && actionAt in answered until count
    if (overtaken || foreign || caughtUp || clearedLate) late = true
    if (moved && echo && !older) late = false
    // It drew characters that only this event brought: it draws its state with the answer.
    if (late) {
      prompt = false
    } else if (moved && g.ids.any { it in event.set && it !in guest.set && events.none { e -> e.key in answered until count && it in e.value.set } }) {
      prompt = true
    }
    if (moved && (g.text != guest.text || mergedAt in answered + 1..count)) refused.clear()
    wasSet = moved && !behind && g.text.isNotEmpty() && strange(g, event)
    val action = if (moved && actionAt in answered..count) events[actionAt] else null
    val sentAway = action != null && !late && actionAt > answered && (g.text == guest.text || g.text.isEmpty())
    lagging = behind && !sentAway
    echoed = echo || (echoed && !moved)
    suspect = null

    val settled = count >= sent && !merged
    val brought = late && behind && g.ids.any { it in adoptedAway && it !in shownIds }
    val judged = !settled || overtaken || brought || sentAway || (echo && doubt != null) ||
      (late && moved && !echo && dropped(g, event).isNotEmpty())
    if (judged) judge(count, g, event, moved, echo, overtaken, behind, action, sentAway)
    if (settled && overtaken) {
      last = event
      merged = true
    }
    if (merged && shownIds.contentEquals(last.ids)) merged = false
    if (count >= sent && (!merged || (!late && shown.text == g.text))) {
      val oldText = g.text != shown.text && (behind || (late && moved && !echo))
      val oldSelection = values && moved && echo && value != agreed && (late || older)
      if (oldText || oldSelection) {
        suspect = Suspect(value, g, event, if (prompt) PROMPT_FRAMES else LATE_FRAMES)
        if (oldText && !behind) doubt = doubt(g, event)
      } else {
        adopt(value, g, event, guest.set + (events[answered]?.takeIf { moved }?.set ?: emptySet()))
      }
    }
    // The guest changed the text of the event since: that is what it has now, for the answers to come.
    if (!moved && !echo && !lagging) events[count] = g
    if (!moved && !echo && actionAt <= count) actionAt = -1
    guestValue = value
    guest = g
    answered = count
    val done = events.keys.filter { it < count }
    done.forEach { events.remove(it) }
  }

  // Rules 4, 5, 6 and 8, while something is unanswered or a merge waits.
  private fun judge(
    count: Int,
    g: Doc,
    event: Doc,
    moved: Boolean,
    echo: Boolean,
    overtaken: Boolean,
    behind: Boolean,
    action: Doc?,
    sentAway: Boolean,
  ) {
    val inShown = shownIds.toHashSet()
    val brought: (Int) -> Boolean = { it in adoptedAway && it !in inShown }
    val earlier = doubt
    doubt = null
    // Set before the event that this late text answers: the event wrote over it in the guest.
    val setBefore = earlier != null && (earlier.strange || earlier.drawn.isNotEmpty() || (late && earlier.own.isNotEmpty()))
    if (!moved) {
      if (overtaken && setBefore) {
        apply(earlier!!.drawn, earlier.doc) { it in earlier.own && it !in inShown }
      } else if (overtaken) {
        apply(emptySet(), g, brought, afterGuest = true)
      } else {
        // No event between: the guest's own doing.
        val had = guest.set
        apply(guest.set + event.set - g.set, g) { it !in had && it !in inShown }
      }
      return
    }
    when {
      echo -> {
        // An event sent after a merge says nothing of what the guest did to a text before it.
        if (earlier != null && mergedAt !in answered + 1..count && event.set.containsAll(earlier.removed)) {
          // The event before has the same text (a caret, a composing region): a late guest's may be that one's.
          val taken = if (late && events[answered]?.text == event.text) emptySet() else earlier.removed
          taken.filterTo(adoptedAway) { it in inShown }
          apply(taken, earlier.doc) { it in earlier.own && it !in inShown }
        }
      }
      sentAway -> apply(action!!.set - g.set, g) { false }
      behind && g.text == guest.text -> refused += event.set - g.set
      behind -> {
        if (setBefore) {
          apply(if (late) earlier!!.drawn else emptySet(), earlier!!.doc) { it in earlier.own && it !in inShown }
        } else if (late) {
          apply(emptySet(), g, brought, afterGuest = true)
        }
      }
      else -> {
        val dropped = dropped(g, event)
        val strange = strange(g, event)
        val all = event.set - g.set
        // What the guest had not drawn goes too, but a guest that turns out to be late can still bring it.
        if (!late && action == null && (dropped.isNotEmpty() || g.text.isEmpty())) (all - dropped).filterTo(adoptedAway) { it in inShown }
        when {
          g.text.isEmpty() && action != null -> apply(action.set + dropped, g) { false }
          dropped.isNotEmpty() -> apply(if (late) dropped else all, g) { true }
          g.text.isEmpty() && !late -> apply(all, g) { false }
          else -> doubt = doubt(g, event)
        }
      }
    }
  }

  private fun doubt(g: Doc, event: Doc): Doubt {
    val removed = event.set - g.set
    return Doubt(removed, removed.filterTo(HashSet()) { it in guest.set }, g, event.ids.none { it in g.set }, g.set - event.set)
  }

  private fun strange(g: Doc, event: Doc) = event.ids.none { it in g.set } && guest.ids.none { it in g.set }

  /** The guest threw its text away (a clear, a chip): the characters it had drawn that the user still had in [event]. Empty if it kept any. */
  private fun dropped(g: Doc, event: Doc): Set<Int> =
    if (strange(g, event)) guest.ids.filterTo(HashSet()) { it in event.set } else emptySet()

  // A guest that refuses a whole value for one bad character also refused the good ones typed after it: they are offered again without it.
  private fun retry(g: Doc, event: Doc): Boolean {
    val bad = refused.toHashSet()
    refused.clear()
    val tried = event.ids.filter { it !in g.set }
    if (tried.none { it in bad } || tried.none { it !in bad }) return false
    apply(bad, g) { false }
    adoptedAway += bad
    return merged
  }

  // Rule 3. A caret at the end of a String field stays at the end; a value field takes the guest's selection, but a newer move over the same
  // text stays. [drawn]: characters the guest had before this answer.
  private fun adopt(value: TextFieldValue, g: Doc, event: Doc, drawn: Set<Int>) {
    merged = false
    doubt = null
    refused.clear()
    adoptedAway.clear()
    if (g.text != shown.text) event.ids.filterTo(adoptedAway) { it !in g.set && it !in drawn }
    shownIds = g.ids
    last = g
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

  /**
   * Takes [gone] out of the field, and puts in the characters of [from] that [wanted] names, beside their neighbours there (rule 9); without
   * one, where the first of [gone] was, or at the front ([afterGuest]: after the guest's text, for what the user typed onto that).
   */
  private fun apply(gone: Set<Int>, from: Doc, wanted: (Int) -> Boolean) = apply(gone, from, wanted, afterGuest = false)

  private fun apply(gone: Set<Int>, from: Doc, wanted: (Int) -> Boolean, afterGuest: Boolean) {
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
      val place = before?.plus(1) ?: after ?: if (afterGuest) oldIds.indexOfLast { it in guest.set } + 1 else oldIds.indexOfFirst { it in gone }.coerceAtLeast(0)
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
    // What is left of the composing region, unless the guest's text went into it.
    val left = old.composition?.let { c -> (c.min until c.max).filter { oldIds[it] !in gone } }.orEmpty()
    val region = left.takeIf { it.isNotEmpty() && (left.first() + 1..left.last()).none { i -> i in put } }
    shownIds = ids.toIntArray()
    adoptedAway.removeAll(shownIds.toHashSet())
    shown = TextFieldValue(
      text.toString(),
      TextRange(to[old.selection.start], to[old.selection.end]),
      region?.let { TextRange(to[it.first()], to[it.first()] + it.size) },
    )
    merged = true
  }

  /** The guest's [text] with the identities it shares with the event it answers and with what it drew before. */
  private fun label(text: String, event: Doc, moved: Boolean, count: Int): Doc {
    if (text == event.text) return event
    if (text == guest.text && !moved) return guest
    val ids = IntArray(text.length) { NONE }
    val used = HashSet<Int>()
    if (moved) {
      // The text of the event it answered last, which it had not drawn then: that text, late. (After a clear it is new: a rule's.)
      if (text != guest.text && guest.text.isNotEmpty()) events[answered]?.takeIf { it.text == text }?.let { return it }
      align(event.text, text) { base, i -> if (used.add(event.ids[base])) ids[i] = event.ids[base] }
      // The same letters as before: the same characters, unless the event has newer ones ("3" sent and cleared, "x3" typed, a filter).
      if (text == guest.text && guest.ids.count { it in event.set } >= used.size) return guest
      // An earlier text, unless it is made of the event's own characters.
      if (used.size < text.length && !text.equals(event.text, ignoreCase = true)) {
        events.entries.firstOrNull { it.key in answered until count && it.value.text == text }?.let { return it.value }
      }
    }
    align(guest.text, text) { base, i ->
      val id = guest.ids[base]
      if (ids[i] == NONE && (!moved || id !in event.set) && used.add(id)) ids[i] = id
    }
    for (i in ids.indices) if (ids[i] == NONE) ids[i] = nextId++
    return Doc(text, ids)
  }

  private fun fresh(count: Int) = IntArray(count) { nextId++ }

  private companion object {
    const val NONE = -1

    /** How long an answer that may be late waits (rule 8): a busy guest can take several host frames to draw what landed. */
    const val LATE_FRAMES = 8

    /** The same, for a guest that has drawn an event's own characters with its answer: a refused character stays this much longer. */
    const val PROMPT_FRAMES = 2
  }
}

/** Longer changed parts than this (the product of both lengths) are not aligned inside. */
private const val ALIGNED = 40_000

/**
 * Pairs the characters [new] kept from [base]: the common ends, and a common subsequence between them (a filter, separators). None when they are
 * less than half of [new]: it is another text then, not an edited one ("Yes" and "No thanks"). An uppercase is an edited one.
 */
private fun align(base: String, new: String, pair: (base: Int, new: Int) -> Unit) {
  val c = change(base, new)
  val rows = c.end - c.start
  val cols = c.inserted.length
  val long = rows.toLong() * cols > ALIGNED
  val best = Array(if (long) 1 else rows + 1) { IntArray(if (long) 1 else cols + 1) }
  if (!long) {
    for (r in rows - 1 downTo 0) {
      for (k in cols - 1 downTo 0) {
        best[r][k] = if (base[c.start + r] == c.inserted[k]) best[r + 1][k + 1] + 1 else maxOf(best[r + 1][k], best[r][k + 1])
      }
    }
  }
  val kept = new.length - cols + best[0][0]
  if (kept * 2 < new.length && !base.equals(new, ignoreCase = true)) return
  for (i in 0 until c.start) pair(i, i)
  for (i in c.end until base.length) pair(i, i + new.length - base.length)
  if (long) return
  var r = 0
  var k = 0
  while (r < rows && k < cols) {
    when {
      base[c.start + r] == c.inserted[k] -> pair(c.start + r++, c.start + k++)
      best[r + 1][k] >= best[r][k + 1] -> r++
      else -> k++
    }
  }
}

/** One changed span: `[start, end)` of the base text replaced by [inserted]. Empty when nothing changed. */
private class TextChange(val start: Int, val end: Int, val inserted: String)

/** The user's change: over a selection it is the whole selection that was replaced, whatever letters the new text shares with it. */
private fun userChange(old: TextFieldValue, new: TextFieldValue): TextChange {
  val s = old.selection
  val caret = new.selection.end
  if (!s.collapsed && new.selection.collapsed && caret == new.text.length - (old.text.length - s.max) && caret >= s.min &&
    new.text.startsWith(old.text.substring(0, s.min)) && new.text.endsWith(old.text.substring(s.max))
  ) {
    return TextChange(s.min, s.max, new.text.substring(s.min, caret))
  }
  return change(old.text, new.text, if (new.selection.collapsed) caret else -1)
}

/**
 * The one span in which [new] differs from [base]. With a [caret] in [new], the change is taken to end at the caret when the
 * text after the caret is [base]'s end (so a letter typed into a run of the same letter is placed where it was typed);
 * otherwise the change is found from the front. A surrogate pair is never split.
 */
private fun change(base: String, new: String, caret: Int = -1): TextChange {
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
