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
 * did to a text and what the user did to it since are applied together by character, never by position. A letter the guest puts in
 * capitals is the same character: an uppercase of an event's text is that event's text.
 *
 * 1. An edit is made on what is shown, is sent at once, and is numbered; the guest's answer names the last number it handled ([answered]).
 *    [shown] changes only by an [edit] and where the field reads it for drawing ([answer], [settle]), so it is what the keyboard sees.
 * 2. While an event is unanswered, nothing the user typed leaves the field, except with text the guest itself had and took away.
 * 3. Once all is answered and nothing waits, the field shows the guest's value, whatever it is: the author's rule wins.
 * 4. The base of an answer is what the guest itself last had: its last drawn text ([guest], an adopted one included), and for an answer to a new
 *    event that event's text too.
 * 5. Text both had and the guest dropped (a clear on Send) leaves the field at once, and stays away although events sent before bring it back
 *    to the guest. An empty text after a key of the keyboard that the guest handles and that may empty the field (Send, Done, Go, Search) is a clear
 *    also for a guest that has drawn nothing yet; after nothing else is it one: not after Next, a size or the focus.
 * 6. A guest's text that may be its rule (a formatter, a filter, a cap) changes nothing until rule 3; if the guest then echoes a later event as it
 *    was, it was no rule but a text set once (a chip), and it is put into the field.
 * 7. A field changed by 5 or 6 is [merged]: it is sent only when the last event is answered, or right before another event of the field. After a
 *    key that may empty the field it waits for the clear too, as long as rule 10 remembers the key.
 * 8. A guest that shows an earlier text (or selection) may be late (its state lands a frame after the event), not refusing: such an answer to the
 *    last event is adopted only [LATE_MS] later ([PROMPT_MS] once it drew an event's own characters at once), and a late guest takes away
 *    only what it had drawn. It is late once it draws, for the same event, a text newer than the one it drew first, or one it seemed to have refused.
 * 9. The caret stays beside the character it was beside, also when the guest's text is adopted after the user moved it; what is left of the
 *    composing region stays one. If the user did not move it, a value field takes the guest's selection with its text; a `String` field, whose guest
 *    has none, keeps a caret at the end at the end, and any other at its offset.
 * 10. Texts are kept only for unanswered events, the last one answered, and the ones refused since the guest's text last moved. A text the guest
 *     cleared, and a key of rule 5, are forgotten [REFUSED_MS] after the last answer or key.
 * 11. A guest that refuses a whole value for one character ([refused]) refused the good ones typed after it with it. Only what the first refused
 *     edit did is undone; the edits after it are offered again one by one, as a guest that answers at once would have seen them, unless rule 5 sent
 *     them away. That waits longer than rule 8 says: [LATE_MS] for a guest that draws at once, [REFUSED_MS] for one that never did.
 *
 * What it guesses, because no answer says it: [late], [prompt] and [lagging] (whether the guest draws its state with the answer or some frames
 * after it) and [actions] (whether a key emptied the field).
 */
internal class TextFieldMachine(
  initial: TextFieldValue,
  /** The number of the last event the guest has handled. A field made anew over a living guest widget starts at its count. */
  answered: Int,
  /** A `TextFieldValue` field: the guest owns selection and composing region too, and hears of them. */
  private val values: Boolean,
) {
  /** A text, as the field had it or the guest drew it, and the identity of each of its characters. */
  private class Doc(val value: TextFieldValue, val ids: IntArray) {
    val text: String get() = value.text

    // Not a set of boxed numbers: a long text is looked into at every answer.
    private val sorted by lazy(LazyThreadSafetyMode.NONE) {
      if ((1 until ids.size).all { ids[it - 1] < ids[it] }) ids else ids.copyOf().also { it.sort() }
    }

    operator fun contains(id: Int): Boolean {
      var low = 0
      var high = sorted.size - 1
      while (low <= high) {
        val mid = (low + high) ushr 1
        when {
          sorted[mid] < id -> low = mid + 1
          sorted[mid] > id -> high = mid - 1
          else -> return true
        }
      }
      return false
    }

    /** The characters that [other] does not have. */
    operator fun minus(other: Doc): Set<Int> = if (other === this) emptySet() else ids.filterTo(HashSet()) { it !in other }

    /** The same text, or the same characters in capitals. */
    fun same(other: Doc): Boolean = text == other.text || ids.contentEquals(other.ids)
  }

  /**
   * A guest's text that is either its rule or was set once ([doc]): the event's characters it lacks ([removed]), those of them it had [drawn], and the
   * characters that are its [own]; [strange] if it shares none with the event.
   */
  private class Doubt(val removed: Set<Int>, val drawn: Set<Int>, val doc: Doc, val strange: Boolean, val own: Set<Int>)

  /** An answer to the last event that may be late: adopted when [wait] is over and nothing newer came. */
  private class Suspect(val value: TextFieldValue, val doc: Doc, val event: Doc, val wait: Wait)

  /** A wait of [ms], in the time between the host's frames: as long at 120 Hz as at 60 Hz, and it stands still while the app is paused. */
  private class Wait(ms: Long) {
    private var left = ms * 1_000_000
    private var last: Long? = null
    val over get() = left <= 0

    fun frame(nanos: Long) {
      last?.let { left -= (nanos - it).coerceIn(0, LONGEST_FRAME_MS * 1_000_000) }
      last = nanos
    }
  }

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
  private var guest = Doc(initial, shownIds)

  /** What the guest will hold once it has handled everything sent (its own answer, when that was adopted). */
  private var last = guest

  /** The texts sent, from the one last answered on. */
  private val events = HashMap<Int, Doc>()

  /** A value field: the last value both sides hold. A guest value equal to it is an echo. A `String` field has no use for one. */
  private var agreed = if (values) initial else TextFieldValue("")

  /** The field shows a merge the guest does not know. */
  private var merged = false

  /** The number of the last event that carried a merge, or -1. */
  private var mergedAt = -1

  /** The user moved the caret over a text that the guest may still change; in a value field the move is not yet sent. */
  private var caretMoved = false

  /** A selection move not yet sent. */
  val selectionHeld: Boolean get() = values && caretMoved

  private var doubt: Doubt? = null
  private var suspect: Suspect? = null

  /** The events a guest left out while its own text did not move, in their order: refused, or not yet drawn. */
  private val refused = ArrayList<Doc>()

  /** Rule 11: the texts to offer again, the last of them the field's own. */
  private var replay: List<Doc> = emptyList()

  /** Characters the guest had not drawn, taken out by adopting its text: a late guest can still bring them. */
  private val adoptedAway = HashSet<Int>()

  /** The guest's last text was an earlier one than its count says. */
  private var lagging = false

  /** The guest then drew the text it had lagged behind: it draws its state a frame late. */
  private var late = false

  /** The guest drew an event's own characters with its answer to it. */
  private var prompt = false

  /** The numbers of the last events sent before each key of the keyboard that may have been a Send, until a later event is answered. */
  private val actions = LinkedHashSet<Int>()

  /** Since the last answer or key: rule 10. */
  private var quiet = Wait(REFUSED_MS)

  /** The guest has answered everything, and something is kept that rule 10 forgets. */
  val forgets: Boolean
    get() = answered >= sent && suspect == null &&
      (actions.isNotEmpty() || (guest.text.isEmpty() && !events[answered]?.text.isNullOrEmpty()))

  /** An answer has waited long enough: [settle] adopts it when the field is drawn next. */
  val due: Boolean get() = suspect?.wait?.over == true

  /** Whether [frame] has something to do for the field, now or a few frames later. */
  val waiting: Boolean get() = suspect?.let { !it.wait.over } ?: (answered >= sent && (merged || selectionHeld))

  /** The user's edit. Returns the values to send now. */
  fun edit(new: TextFieldValue): List<TextFieldValue> {
    val old = shown
    if (new == old) return emptyList()
    if (new.text != old.text) {
      val c = userChange(old, new)
      shownIds = shownIds.copyOfRange(0, c.start) + fresh(c.inserted.length) + shownIds.copyOfRange(c.end, shownIds.size)
      caretMoved = false
    }
    shown = new
    if (new.text != old.text || (values && new.composition != old.composition)) return send()
    if (new.selection != old.selection) caretMoved = true
    return emptyList()
  }

  /**
   * Right before another event of the field, or before it leaves. [action]: a key of the keyboard that may empty it (Send, Done, Go, Search); Next
   * or an event of a modifier (a size, the focus) is not one. Returns the values to send.
   */
  fun flush(action: Boolean): List<TextFieldValue> {
    val out = if (merged || (selectionHeld && shown != agreed)) send() else emptyList()
    if (values) caretMoved = false
    if (action) {
      actions += sent
      quiet = Wait(REFUSED_MS)
    }
    return out
  }

  /**
   * The next frame, at [nanos]. Returns the values to send. What is shown does not change here: a key can be pressed before the field is drawn
   * again.
   */
  fun frame(nanos: Long): List<TextFieldValue> {
    suspect?.wait?.frame(nanos)
    if (forgets) {
      quiet.frame(nanos)
      if (quiet.over) {
        actions.clear()
        if (guest.text.isEmpty()) events[answered] = guest
      }
    }
    if (answered < sent) return emptyList()
    // Right after a Send the guest's clear is under way: the merge would bring the sent text back to it.
    if (merged && suspect == null) return if (sent in actions) emptyList() else send()
    // A caret moved over a text that may be refused: it goes with what is adopted.
    if (suspect != null) return emptyList()
    if (selectionHeld && shown != agreed) return send()
    if (values) caretMoved = false
    return emptyList()
  }

  /** Where the field reads its value to draw it, after [answer]: adopts an answer that has waited long enough. */
  fun settle() {
    val s = suspect ?: return
    if (!s.wait.over) return
    suspect = null
    // It kept its text far longer than a late one does: it draws at once, and refuses.
    if (refused.size > 1 && !late) prompt = true
    // Empty after a Send: what it refused before that is sent away with the rest.
    if (!(s.doc.text.isEmpty() && answered in actions) && retry(s.doc)) return
    adopt(s.value, s.doc, s.event) { false }
  }

  private fun send(): List<TextFieldValue> {
    val out = ArrayList<TextFieldValue>(replay.size + 1)
    for (d in replay) {
      if (d === replay.last() && d.text == shown.text) break
      events[++sent] = d
      out += d.value
    }
    replay = emptyList()
    if (merged) {
      // What was refused, or set, was in another text.
      refused.clear()
      doubt = null
      mergedAt = sent + 1
    }
    merged = false
    suspect = null
    if (values) {
      agreed = shown
      caretMoved = false
    }
    last = Doc(shown, shownIds)
    events[++sent] = last
    out += shown
    return out
  }

  /** What the guest drew: its [value], and the [count] of events it has handled. */
  fun answer(count: Int, value: TextFieldValue) {
    if (count == answered && value == guestValue) return
    if (count < answered) return
    if (count > sent) sent = count
    replay = emptyList()
    quiet = Wait(REFUSED_MS)
    val moved = count > answered
    val before = events[answered]
    val event = events[count] ?: guest
    val g = label(value, event, moved, count)
    val echo = g.text == event.text
    // The event's own characters, all of them: the guest had the event when it drew, whatever it did to their case.
    val own = g.same(event)
    // A text it seemed to have refused: it was late.
    val held = !own && g.text != guest.text && refused.any { it.same(g) }
    // An earlier text than the count says: refused, or late.
    val older = held || (moved && events.any { it.key in answered until count && it.value.same(g) })
    // An empty text is a clear, unless the user emptied the field since the last answer: then it is theirs, with what they typed next refused.
    val emptied = g.text.isEmpty() && (answered + 1 until count).any { events[it]?.text == "" }
    val behind = held || (moved && !own && (g.text == guest.text || emptied || (older && (late || g.text.isNotEmpty()))))
    // The text of an event, or what the guest's rule made of it, after another one for the same event: that was its state before the event.
    val overtaken = !moved && !guest.same(event) && if (own) {
      late || g.text.isNotEmpty()
    } else {
      g.ids.any { it in event && it !in guest } && (late || g.ids.all { it in event || it in guest })
    }
    // An earlier text of the user's, by its characters ([label]), with some that the event does not have: no rule makes that.
    val foreign = older && !own && g.text != guest.text && g.ids.any { it !in event }
    // The very text it had not drawn when it answered that event: no rule makes that either. (A set one it had, and the user typed onto it.)
    val caughtUp = older && g.text != guest.text && before?.same(g) == true &&
      (lagging || (!own && guest.text.isNotEmpty() && guest.ids.none { it in before }))
    // Empty for an event sent after a Send: one that draws at once would show what the user typed since. (A merge was sent after the clear.)
    val clearedLate = !prompt && moved && g.text.isEmpty() && guest.text.isNotEmpty() && event.text.isNotEmpty() &&
      count !in actions && actions.any { it in answered until count } && mergedAt !in answered + 1..count
    if (overtaken || held || foreign || caughtUp || clearedLate) late = true
    // An empty text shows nothing: it may be the Send's before the user's deletion.
    if (moved && own && !older && g.text.isNotEmpty()) late = false
    if (late) {
      prompt = false
    } else if (!prompt && moved) {
      // It drew characters that only this event brought, and no earlier one has such letters: it draws its state with the answer.
      val typed = g.text.filterIndexed { i, _ -> g.ids[i] in event }
      prompt = g.ids.any { it in event && it !in guest } && events.none { it.key in answered until count && holds(it.value.text, typed) }
    }
    val settled = count >= sent && !merged
    // The guest's earlier text was adopted for want of a newer one, and the last event's has come after all: that is its value (rule 3).
    val landed = settled && overtaken && doubt == null &&
      (guest.ids.any { it in event } || (lagging && g.ids.all { it in guest || it in adoptedAway }))
    // What a late guest draws is its state before the event: a key pressed right after that has not been handled then.
    val actionAt = if (moved) actions.lastOrNull { it in answered until count || (it == count && !late) } ?: actions.lastOrNull { it == count } else null
    val sentAway = actionAt != null && !late && actionAt > answered && g.text.isEmpty()
    // Nothing was typed since: the empty text is the field's.
    val sentAll = sentAway && settled && actionAt == count
    // What the guest has had: its text, and that of the event it answered last unless it had not drawn it then.
    val had = guest
    val drawn: (Int) -> Boolean = if (moved && !lagging && before != null) ({ it in had || it in before }) else ({ it in had })
    lagging = behind && !sentAway
    suspect = null
    if (lagging) {
      refuse(g, count)
    } else if (moved || g.text != guest.text) {
      refused.clear()
    }

    val brought = late && behind && g.ids.any { it in adoptedAway && it !in shownIds }
    val judged = !settled || (overtaken && !landed) || brought || (sentAway && !sentAll) || (echo && doubt != null) ||
      (late && moved && !echo && dropped(g, event).isNotEmpty())
    if (judged) judge(count, g, event, moved, echo, own, overtaken, behind, actionAt?.let { events[it] }, sentAway)
    // The guest has handled the key: a text of a later event has these characters only because it was typed before the clear was seen.
    for (n in actions) if (moved && n in answered until count) events[n]?.ids?.forEach(adoptedAway::remove)
    if (settled && overtaken && !landed) {
      last = event
      merged = true
    }
    if (merged && shownIds.contentEquals(last.ids)) merged = false
    if (count >= sent && (!merged || (!late && shown.text == g.text))) {
      val oldText = g.text != shown.text && !sentAll && (behind || (late && moved && !own))
      val oldSelection = values && moved && echo && value != agreed && (late || older || value == guestValue)
      if (oldText || oldSelection) {
        val ms = when {
          // Offering the good characters again (rule 11) writes over the state of a guest that is only late: each gets one step more time.
          oldText && refused.size > 1 -> if (prompt) LATE_MS else REFUSED_MS
          prompt -> PROMPT_MS
          else -> LATE_MS
        }
        suspect = Suspect(value, g, event, Wait(ms))
        if (oldText && !behind) doubt = doubt(g, event)
      } else {
        adopt(value, g, event, drawn)
      }
    }
    // The guest changed the text of the event since, or sent it away: that is what it has now, for the answers to come.
    if ((!moved && !own && !held) || (sentAway && prompt && actionAt == count)) {
      events[count] = g
      if (!overtaken) actions -= count
    }
    actions.removeAll { it < count }
    guestValue = value
    guest = g
    answered = count
    val done = events.keys.filter { it < count }
    done.forEach { events.remove(it) }
  }

  // The guest's text [g] is an earlier one: it left out the events after the last one that had this text.
  private fun refuse(g: Doc, count: Int) {
    val from = (count downTo answered).firstOrNull { events[it]?.same(g) == true }
    if (from != null) refused.clear() else refused.subList(0, refused.indexOfLast { it.same(g) } + 1).clear()
    for (n in (from ?: answered) + 1..count) {
      val e = events[n] ?: continue
      if (e.text != refused.lastOrNull()?.text) refused += e
    }
  }

  // Rules 4, 5, 6 and 8, while something is unanswered or a merge waits.
  private fun judge(
    count: Int,
    g: Doc,
    event: Doc,
    moved: Boolean,
    echo: Boolean,
    own: Boolean,
    overtaken: Boolean,
    behind: Boolean,
    action: Doc?,
    sentAway: Boolean,
  ) {
    val now = Doc(shown, shownIds)
    val brought = g.ids.filterTo(HashSet()) { it in adoptedAway && it !in now }
    // Their neighbours are those of the newest text that has them.
    val from = events.keys.filter { it > count }.sortedDescending().firstNotNullOfOrNull { n -> events[n]?.takeIf { e -> brought.all { it in e } } } ?: g
    val earlier = doubt
    doubt = null
    // Set before the event that this late text answers: the event wrote over it in the guest.
    val setBefore = earlier != null && (earlier.strange || earlier.drawn.isNotEmpty() || (late && earlier.own.isNotEmpty()))
    if (!moved) {
      if (own && overtaken && setBefore) {
        apply(earlier!!.drawn, earlier.doc) { it in earlier.own && it !in now }
      } else if (overtaken || behind) {
        apply(emptySet(), from, afterGuest = true) { it in brought }
      } else {
        // No event between: the guest's own doing.
        val had = guest
        apply((guest - g) + (event - g), g) { it !in had && it !in now }
      }
      return
    }
    when {
      echo -> {
        // An event sent after a merge says nothing of what the guest did to a text before it.
        if (earlier != null && mergedAt !in answered + 1..count && earlier.removed.all { it in event }) {
          // The event before has the same text (a caret, a composing region): a late guest's may be that one's.
          val taken = if (late && events[answered]?.text == event.text) emptySet() else earlier.removed
          taken.filterTo(adoptedAway) { it in now }
          apply(taken, earlier.doc) { it in earlier.own && it !in now }
        }
      }
      sentAway -> {
        // A guest that has drawn nothing yet may only be late, and can still bring them.
        if (behind) (action!! - g).filterTo(adoptedAway) { it in now }
        apply(action!! - g, g) { false }
      }
      behind && g.text == guest.text -> Unit
      behind -> {
        if (setBefore) {
          apply(if (late) earlier!!.drawn else emptySet(), earlier!!.doc) { it in earlier.own && it !in now }
        } else if (late) {
          apply(emptySet(), from, afterGuest = true) { it in brought }
        }
      }
      else -> {
        val dropped = dropped(g, event)
        val all = event - g
        val clear = g.text.isEmpty()
        // What the guest had not drawn goes too, but a guest that turns out to be late can still bring it.
        if (!late && (clear || dropped.isNotEmpty())) (all - dropped).filterTo(adoptedAway) { it in now }
        when {
          clear && !late -> apply(all, g) { false }
          clear && action != null -> apply((action - g) + dropped, g) { false }
          dropped.isNotEmpty() -> apply(if (late) dropped else all, g) { true }
          else -> doubt = doubt(g, event)
        }
      }
    }
  }

  private fun doubt(g: Doc, event: Doc): Doubt {
    val removed = event - g
    // One that does not draw at once may show what it made of the event before.
    val own = (g - event).filterTo(HashSet()) { prompt || events[answered]?.contains(it) != true }
    return Doubt(removed, removed.filterTo(HashSet()) { it in guest }, g, event.ids.none { it in g }, own)
  }

  private fun strange(g: Doc, event: Doc) = event.ids.none { it in g } && guest.ids.none { it in g }

  /** The guest threw its text away (a clear, a chip): the characters it had drawn that the user still had in [event]. Empty if it kept any. */
  private fun dropped(g: Doc, event: Doc): Set<Int> =
    if (strange(g, event)) guest.ids.filterTo(HashSet()) { it in event } else emptySet()

  // Rule 11: takes out what the first refused edit did to the guest's text [g]. False if nothing is left to offer.
  private fun retry(g: Doc): Boolean {
    if (refused.size < 2) return false
    val first = refused.first()
    val bad = first - g
    val lost = g - first
    val again = ArrayList<Doc>()
    for (d in refused.subList(1, refused.size - 1)) {
      val offer = splice(d, bad, g) { it in lost && it !in d } ?: d
      if (offer.text != (again.lastOrNull() ?: g).text) again += offer
    }
    val whole = Doc(shown, shownIds)
    val offer = splice(whole, bad, g) { it in lost && it !in whole } ?: whole
    if (again.isEmpty() && offer.text == g.text) return false
    bad.filterTo(adoptedAway) { it in whole }
    adoptedAway.removeAll { it in offer }
    shown = offer.value
    shownIds = offer.ids
    merged = true
    again += offer
    replay = again
    return true
  }

  // Rule 3. A caret at the end of a String field stays at the end; a value field takes the guest's selection, but a newer move stays (rule 9).
  // [drawn]: characters the guest had before this answer.
  private fun adopt(value: TextFieldValue, g: Doc, event: Doc, drawn: (Int) -> Boolean) {
    merged = false
    doubt = null
    refused.clear()
    val sameText = g.text == shown.text
    if (!sameText) {
      adoptedAway.clear()
      event.ids.filterTo(adoptedAway) { it !in g && !drawn(it) }
    }
    val caret = if (!caretMoved) {
      null
    } else if (sameText) {
      shown.selection
    } else {
      beside(shown, shownIds, g)
    }
    shownIds = g.ids
    last = g
    if (values) {
      if (value == agreed && sameText) return
      agreed = value
      if (value == shown) return
      if (caret != null) {
        shown = value.copy(selection = caret, composition = if (sameText) shown.composition else value.composition)
      } else {
        shown = value
        caretMoved = false
      }
    } else if (!sameText) {
      val old = shown.selection
      val end = value.text.length
      val atEnd = old.collapsed && old.end >= shown.text.length
      shown = TextFieldValue(
        value.text,
        caret ?: if (atEnd) TextRange(end) else TextRange(old.start.coerceAtMost(end), old.end.coerceAtMost(end)),
      )
      caretMoved = false
    }
  }

  /**
   * Where the selection of [old] is in the guest's text: at the end, before the character it was before, or after the one it was after. Null if
   * neither is there.
   */
  private fun beside(old: TextFieldValue, oldIds: IntArray, g: Doc): TextRange? {
    fun at(i: Int): Int? = when {
      i == oldIds.size -> g.ids.size
      oldIds[i] in g -> g.ids.indexOf(oldIds[i])
      i > 0 && oldIds[i - 1] in g -> g.ids.indexOf(oldIds[i - 1]) + 1
      else -> null
    }
    return TextRange(at(old.selection.start) ?: return null, at(old.selection.end) ?: return null)
  }

  /** Changes the field as [splice] does; it then shows a merge. */
  private fun apply(gone: Set<Int>, from: Doc, afterGuest: Boolean = false, wanted: (Int) -> Boolean) {
    val s = splice(Doc(shown, shownIds), gone, from, afterGuest, wanted) ?: return
    shown = s.value
    shownIds = s.ids
    adoptedAway.removeAll { it in s }
    merged = true
  }

  /**
   * [doc] without [gone], and with the characters of [from] that [wanted] names, beside their neighbours there (rule 9); without
   * one, where the first of [gone] was, or at the front ([afterGuest]: after the guest's text, for what the user typed onto that). Null if that
   * changes nothing.
   */
  private fun splice(doc: Doc, gone: Set<Int>, from: Doc, afterGuest: Boolean = false, wanted: (Int) -> Boolean): Doc? {
    val old = doc.value
    val oldIds = doc.ids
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
      val place = before?.plus(1) ?: after ?: if (afterGuest) oldIds.indexOfLast { it in guest } + 1 else oldIds.indexOfFirst { it in gone }.coerceAtLeast(0)
      put.getOrPut(place) { mutableListOf() } += start until i
    }
    if (put.isEmpty() && oldIds.none { it in gone }) return null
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
    val value = TextFieldValue(
      text.toString(),
      TextRange(to[old.selection.start], to[old.selection.end]),
      region?.let { TextRange(to[it.first()], to[it.first()] + it.size) },
    )
    return Doc(value, ids.toIntArray())
  }

  /** The guest's text with the identities it shares with the event it answers and with what it drew before. */
  private fun label(value: TextFieldValue, event: Doc, moved: Boolean, count: Int): Doc {
    val text = value.text
    if (text == event.text) return event
    if (text == guest.text && !moved) return guest
    val ids = IntArray(text.length) { NONE }
    var shared = 0
    // The text of the event it answered last, which it had not drawn then: that text, late. (After a clear it is new: a rule's.)
    if (moved && text != guest.text && guest.text.isNotEmpty()) {
      events[answered]?.takeIf { it.text.equals(text, ignoreCase = true) }?.let { return Doc(value, it.ids) }
    }
    align(event.text, text) { base, i ->
      ids[i] = event.ids[base]
      shared++
    }
    // The same letters as before: the same characters, unless the event has newer ones ("3" sent and cleared, "x3" typed, a filter).
    if (text == guest.text && guest.ids.count { it in event } >= shared) return guest
    // An earlier text, unless it is made of the event's own characters.
    if (moved && shared < text.length) {
      events.entries.firstOrNull { it.key in answered until count && it.value.text.equals(text, ignoreCase = true) }?.let { return Doc(value, it.value.ids) }
    }
    align(guest.text, text) { base, i ->
      val id = guest.ids[base]
      if (ids[i] == NONE && (id !in event || (!moved && shared == 0))) ids[i] = id
    }
    // What the rule of a late guest made of the event before.
    if (moved) {
      events[answered]?.let { e ->
        // The identities already given, as a set: a scan of `ids` for each character is quadratic in a long text, on the UI thread.
        val given = HashSet<Int>(ids.size * 2)
        for (id in ids) if (id != NONE) given += id
        align(e.text, text) { base, i ->
          val id = e.ids[base]
          if (ids[i] == NONE && id !in given) {
            ids[i] = id
            given += id
          }
        }
      }
    }
    for (i in ids.indices) if (ids[i] == NONE) ids[i] = nextId++
    return Doc(value, ids)
  }

  private fun fresh(count: Int) = IntArray(count) { nextId++ }

  private companion object {
    const val NONE = -1

    // Between the first frame after the answer and the one that ends the wait: 8, 2 and 30 frames in all at 60 Hz.

    /** How long an answer that may be late waits (rule 8): a busy guest can take several host frames to draw what landed. */
    const val LATE_MS = 115L

    /** The same, for a guest that has drawn an event's own characters with its answer: a refused character stays this much longer. */
    const val PROMPT_MS = 15L

    /** The same, for one that never did and left out several events: half a second. */
    const val REFUSED_MS = 480L

    /** What one frame counts at most: longer, and the app was paused, or its device too busy for the guest to have drawn. */
    const val LONGEST_FRAME_MS = 50L
  }
}

/** All letters of [part] are in [text], in their order. */
private fun holds(text: String, part: String): Boolean {
  var i = 0
  for (c in text) if (i < part.length && part[i].equals(c, ignoreCase = true)) i++
  return i == part.length
}

/** Longer changed parts than this (the product of both lengths) are not aligned inside. */
private const val ALIGNED = 40_000

/**
 * Pairs the characters [new] kept from [base]: the common ends, and a common subsequence between them (a filter, separators). None when they are
 * less than half of [new]: it is another text then, not an edited one ("Yes" and "No thanks"). A letter in capitals is the same character.
 */
private fun align(base: String, new: String, pair: (base: Int, new: Int) -> Unit) {
  val c = change(base, new, ignoreCase = true)
  val rows = c.end - c.start
  val cols = c.inserted.length
  val long = rows.toLong() * cols > ALIGNED
  val best = Array(if (long) 1 else rows + 1) { IntArray(if (long) 1 else cols + 1) }
  if (!long) {
    for (r in rows - 1 downTo 0) {
      for (k in cols - 1 downTo 0) {
        best[r][k] = if (base[c.start + r].equals(c.inserted[k], ignoreCase = true)) best[r + 1][k + 1] + 1 else maxOf(best[r + 1][k], best[r][k + 1])
      }
    }
  }
  val kept = new.length - cols + best[0][0]
  if (kept * 2 < new.length) return
  for (i in 0 until c.start) pair(i, i)
  for (i in c.end until base.length) pair(i, i + new.length - base.length)
  if (long) return
  var r = 0
  var k = 0
  while (r < rows && k < cols) {
    when {
      base[c.start + r].equals(c.inserted[k], ignoreCase = true) -> pair(c.start + r++, c.start + k++)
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
private fun change(base: String, new: String, caret: Int = -1, ignoreCase: Boolean = false): TextChange {
  val shortest = minOf(base.length, new.length)
  var suffix: Int
  var prefix = 0
  if (caret in 0..new.length && base.endsWith(new.substring(caret))) {
    suffix = new.length - caret
    while (prefix < shortest - suffix && base[prefix] == new[prefix]) prefix++
  } else {
    while (prefix < shortest && base[prefix].equals(new[prefix], ignoreCase)) prefix++
    suffix = 0
    while (suffix < shortest - prefix && base[base.length - 1 - suffix].equals(new[new.length - 1 - suffix], ignoreCase)) suffix++
  }
  if (prefix > 0 && base[prefix - 1].isHighSurrogate()) prefix--
  if (suffix > 0 && base[base.length - suffix].isLowSurrogate()) suffix--
  return TextChange(prefix, base.length - suffix, new.substring(prefix, new.length - suffix))
}
