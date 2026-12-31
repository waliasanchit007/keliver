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

/** One frame at 60 Hz, in nanoseconds. The tests count their own frames: nothing here reads a clock. */
internal const val FRAME = 16_666_667L

/** Every frame comes at once, one after the other: for a test that is not about waiting. */
internal fun framesAtOnce(): FrameScheduler {
  var now = 0L
  return FrameScheduler { block ->
    now += FRAME
    block(now)
  }
}

/** What a person (or the app itself, [Set]) does. The edits are made on what the field shows at that moment. */
internal sealed interface Act {
  /** Typed or pasted at the caret, over the selection. */
  data class Type(val text: String) : Act

  /** An input method's composing text, replacing the region it has (or put at the caret); null commits. */
  data class Compose(val text: String?) : Act

  /** An input method takes up to three characters before the caret as its composing region (a tap into a word). */
  data object Region : Act
  data object Backspace : Act
  data object Left : Act
  data object Home : Act
  data object End : Act
  data object SelectAll : Act

  /** The keyboard's Send (the field flushes first), or another button (nothing tells the field). */
  data class Send(val keyboard: Boolean) : Act

  /** The app sets the text: a quick-reply chip, or an answer that arrives. */
  data class Set(val text: String) : Act

  /** A key of the keyboard after which the app clears nothing: Next, which goes to another field, and Done, which in other apps may. */
  data object Next : Act
  data object Done : Act

  /** An event of one of the field's modifiers: its size, the focus. */
  data object Field : Act

  /** The field is scrolled out of a lazy list, or back into it: the app's side of it stays. */
  data object Leave : Act
  data object Return : Act
}

/** The app: [rule] is its `onValueChange` (the value it has, the new one, the one it keeps). Send records the value and clears it. */
internal class GuestApp(val name: String, val rule: (old: String, new: String) -> String) {
  override fun toString() = name
}

/** A field with a person at it and an app behind it. */
internal interface FieldRun {
  val shown: TextFieldValue
  val guest: String
  val messages: List<String>
  fun act(a: Act)
}

/** The edit an [Act] makes on [v], or null for one that is not the field's. */
internal fun edited(v: TextFieldValue, a: Act): TextFieldValue? {
  val s = v.selection
  fun replace(from: Int, to: Int, by: String, comp: TextRange? = null) =
    TextFieldValue(v.text.replaceRange(from, to, by), TextRange(from + by.length), comp)
  return when (a) {
    is Act.Type -> replace(s.min, s.max, a.text)
    is Act.Compose -> {
      val c = v.composition
      when {
        a.text == null -> v.copy(composition = null)
        c != null -> replace(c.min, c.max, a.text, TextRange(c.min, c.min + a.text.length))
        else -> replace(s.min, s.max, a.text, TextRange(s.min, s.min + a.text.length))
      }
    }
    Act.Region -> {
      val from = v.text.before(v.text.before(v.text.before(s.max)))
      TextFieldValue(v.text, TextRange(s.max), if (from < s.max) TextRange(from, s.max) else null)
    }
    Act.Backspace -> when {
      !s.collapsed -> replace(s.min, s.max, "")
      s.end == 0 -> v
      else -> replace(v.text.before(s.end), s.end, "")
    }
    Act.Left -> TextFieldValue(v.text, TextRange(if (s.collapsed) v.text.before(s.end) else s.min))
    Act.Home -> TextFieldValue(v.text, TextRange(0))
    Act.End -> TextFieldValue(v.text, TextRange(v.text.length))
    Act.SelectAll -> TextFieldValue(v.text, TextRange(0, v.text.length))
    is Act.Send, is Act.Set, Act.Next, Act.Done, Act.Field, Act.Leave, Act.Return -> null
  }
}

/** All of [other]'s characters are here, in their order. */
internal fun String.holds(other: String): Boolean {
  var i = 0
  for (c in this) if (i < other.length && other[i] == c) i++
  return i == other.length
}

private fun String.before(i: Int): Int = when {
  i >= 2 && this[i - 1].isLowSurrogate() && this[i - 2].isHighSurrogate() -> i - 2
  else -> (i - 1).coerceAtLeast(0)
}

/**
 * The oracle: Compose on one thread. Each edit is made on the app's own text, and answered before the next. With [values] the app holds a
 * `TextFieldValue` and puts the caret at the end of a text of its own; else the field does what Compose's `String` one does with a text it is
 * given: `copy(text = …)` of its own value ([TextFieldBaselineTest] runs the same acts in a real `BasicTextField`).
 */
internal class InstantRun(private val app: GuestApp, private val values: Boolean) : FieldRun {
  override var shown = TextFieldValue("")
    private set
  override var guest = ""
    private set
  override val messages = mutableListOf<String>()

  /**
   * The app's text is longer than the user's, whose caret was at the end: Compose's `String` field keeps the offset, so it is now before the
   * end (`123456|` becomes `12345-|6`). A Keliver field keeps the caret at the end there, on purpose, so no caret of this run says anything about it.
   */
  var offTheEnd = false
    private set

  /** As [act], by a person who goes on at the end where Compose took the caret off it: they tap there first. */
  fun person(a: Act) {
    if (offTheEnd) act(Act.End)
    act(a)
  }

  override fun act(a: Act) {
    val new = edited(shown, a)
    if (new != null) {
      offTheEnd = false
      // A `TextFieldValue` handler hears of a caret move too.
      val changed = if (values) new != shown else new.text != shown.text
      shown = new
      if (changed) guest = app.rule(guest, new.text)
    } else {
      when (a) {
        is Act.Set -> guest = a.text
        is Act.Send -> {
          messages += guest
          guest = ""
        }
        // A field that loses the focus gives up its selection, and tells the app.
        Act.Return -> shown = if (values) shown.copy(selection = TextRange(shown.selection.max)) else TextFieldValue(guest)
        else -> Unit
      }
    }
    if (guest != shown.text) {
      val atEnd = shown.selection.collapsed && shown.selection.end == shown.text.length
      shown = if (values) TextFieldValue(guest, TextRange(guest.length)) else shown.copy(text = guest)
      offTheEnd = (atEnd || offTheEnd) && shown.selection.end != guest.length
    }
  }
}

/** What a late app draws at one of its frames, of the texts its state has had. */
internal enum class Drawn {
  /** What it has now. */
  Now,

  /** What it had when it drew last: the change since then lands a frame later. */
  Before,

  /** What it drew last, again: nothing has been collected since, and what it had in between is never drawn (a `StateFlow` keeps the newest only). */
  Same,
}

/**
 * The host's real field code ([ReconciledText]) with a guest as slow as the test likes: events and frames are queues, stepped by the test,
 * and the frame clock is manual. Nothing reads a clock.
 *
 * With [late] the guest draws, after an event, the value it had when it drew last, and the new one a frame later (a `StateFlow`
 * collected a frame late). A frame that shows the app's own change (a clear, a set) is never coalesced away: a host that never sees one
 * cannot know of it (the limit in design §45.2, [ReconciledMergeTest.aClearNeverDrawnBringsTheSentTextBack]).
 */
internal class DelayedRun(
  private val app: GuestApp,
  val values: Boolean,
  val late: Boolean = false,
  /** What crosses: `^n text` is an event, `vn text` a frame the host read, `=text` what the field then drew. */
  private val log: MutableList<String> = mutableListOf(),
  /** How many of the host's frames a late state takes at most to be drawn: a busy guest draws less often than its host. */
  private val lag: Int = 1,
  /** What a [late] app draws, asked at each of its draws: one that is only sometimes late says [Drawn.Now] at the others. */
  private val draws: () -> Drawn = { Drawn.Before },
) : FieldRun {
  private var waited = 0

  /** The app's own change that it has not drawn yet: that one it draws. */
  private var ownState: TextFieldValue? = null

  /** The field is off the screen. */
  var away = false
    private set

  private class Frame(val value: TextFieldValue, val answered: Int, val own: Boolean)
  private class Ime(val value: TextFieldValue)

  private val uplink = ArrayDeque<Any>()
  private val downlink = ArrayDeque<Frame>()
  private val frames = ArrayDeque<(Long) -> Unit>()
  private var now = 0L
  private var state = TextFieldValue("")
  private var drawn = TextFieldValue("")

  /** The state as of the last draw: what a late guest draws next. */
  private var landed = TextFieldValue("")
  private var answered = 0
  private var ownUndrawn = false
  private var last = Frame(state, 0, false)

  /** How many events the field sent. */
  var sent = 0
    private set
  private val texts = mutableListOf<String>()

  /** [text] is that of an event the host has not seen a later answer than. */
  fun inFlight(text: String) = text in texts.drop((last.answered - 1).coerceAtLeast(0))
  private var emptyAt = 0
  override val messages = mutableListOf<String>()
  override val guest get() = state.text

  private fun field(v: TextFieldValue, answered: Int) =
    if (values) ReconciledText(v, answered) { frames += it } else ReconciledText(v.text, answered) { frames += it }

  private var host = field(state, 0)

  /** What the field drew last, with what was typed into it since: a keyboard edits this, whatever has arrived or been decided since. */
  override var shown = TextFieldValue("")
    private set

  /** Something was read, typed or decided since the field was last drawn. */
  private var stale = false

  private fun compose() {
    if (away) return
    val before = shown
    shown = if (values) {
      host.currentValue(last.value, last.answered) { put(it) }
    } else {
      host.current(last.value.text, last.answered) { put(TextFieldValue(it, TextRange(it.length))) }
    }
    stale = false
    if (shown.text != before.text) log += "='${shown.text}'"
    if (late && ((before.text.holds(state.text) && !shown.text.holds(state.text)) || shown.text.length > before.text.length)) flashed = true
  }

  /** An answer of a late app took characters off the screen that the app still has, or put them back: no caret can come back with them. */
  var flashed = false

  init {
    compose()
  }

  private fun put(v: TextFieldValue) {
    sent++
    typed = typed || v.text != seen
    texts += v.text
    log += "^$sent '${v.text}'"
    if (v.text.isEmpty()) emptyAt = sent
    uplink += Ime(v)
  }

  override fun act(a: Act) {
    val new = edited(shown, a)
    if (a == Act.Leave) {
      // The composition's end: what is held is sent, and no frame calls back.
      host.flushHeld(action = false)
      frames.clear()
      away = true
      stale = false
    } else if (a == Act.Return) {
      away = false
      typed = false
      known = false
      host = field(last.value, last.answered)
      compose()
    } else if (new == null) {
      if ((a is Act.Send && a.keyboard) || a == Act.Next || a == Act.Done || a == Act.Field) host.flushHeld(action = a is Act.Send || a == Act.Done)
      uplink += a
    } else if (new != shown) {
      host.onValueChange(new)
      shown = new
      stale = true
    }
  }

  val guestBusy get() = uplink.isNotEmpty()

  /** The guest handles one event and draws, unless [draw] is false (it had more to do). */
  fun guestStep(draw: Boolean = true) {
    when (val e = uplink.removeFirstOrNull()) {
      null -> if (drawn == state) return
      is Ime -> {
        answered++
        val new = app.rule(state.text, e.value.text)
        state = if (new == e.value.text) e.value else TextFieldValue(new, TextRange(new.length))
      }
      is Act.Set -> own(e.text)
      is Act.Send -> {
        messages += state.text
        own("")
      }
    }
    if (draw || late || ownUndrawn || uplink.isEmpty()) draw()
  }

  /** The guest handles everything queued in one go and then draws once: what it changed in between is never seen (a stalled app). */
  fun guestStall() {
    while (uplink.isNotEmpty()) {
      ownUndrawn = false
      guestStep(draw = false)
      if (uplink.isNotEmpty() && downlink.isNotEmpty()) downlink.removeLast()
    }
  }

  /**
   * The same stalled guest with the runtime of design §57.1 (`EventQueue` in keliver-treehouse-guest): it handles everything queued, but
   * a keystroke that follows a change of the app's own waits until that change is drawn.
   */
  fun guestStallHolding() {
    while (uplink.isNotEmpty()) {
      if (ownUndrawn && uplink.first() is Ime) draw()
      guestStep(draw = false)
    }
  }

  private fun own(text: String) {
    ownUndrawn = true
    state = TextFieldValue(text, TextRange(text.length))
    if (late) ownState = state
  }

  // [land]: whatever was still on its way has been collected.
  private fun draw(land: Boolean = false) {
    waited = 0
    val what = when {
      !late || land -> Drawn.Now
      // Drawn now, or it never is.
      ownState != null && ownState !== state -> Drawn.Before
      else -> draws()
    }
    drawn = when (what) {
      Drawn.Now -> state
      Drawn.Before -> landed
      Drawn.Same -> drawn
    }
    landed = state
    if (drawn === ownState) ownState = null
    downlink += Frame(drawn, answered, ownUndrawn)
    ownUndrawn = false
  }

  /** What the host last saw the app draw. */
  val seen: String get() = last.value.text

  /** The host has seen the app draw some of the text now in the field (a message, since the field was last empty). */
  val drew: Boolean get() = seen.isNotEmpty() && last.answered > emptyAt

  private var typed = false

  /** The field has seen the app draw something the user typed, since it came (back) on the screen: before that nobody can tell whether it draws late. */
  var known = false
    private set

  /** The host reads one frame, or several at once; the field draws it with the host's next [frame]. */
  fun hostStep(coalesce: Int = 0) {
    if (downlink.isEmpty()) return
    // The guest draws at most once for each of the host's frames: what was read before has been drawn.
    if (stale) compose()
    var skip = coalesce
    while (skip-- > 0 && downlink.size > 1 && !late && !downlink.first().own) downlink.removeFirst()
    last = downlink.removeFirst()
    stale = !away
    if (typed && last.value.text.isNotEmpty() && last.value.text == texts.getOrNull(last.answered - 1)) known = true
    log += "v${last.answered} '${last.value.text}'"
  }

  /**
   * The host's next frame: the field is drawn, and then the frame's callbacks run (a coroutine resumed by the frame clock runs after the
   * recomposition), so what they decide is not on the screen before the next one. What a late guest had not drawn yet lands within [lag] frames.
   */
  fun frame() {
    if (late && last.answered > 0 && downlink.isEmpty() && drawn != state && ++waited >= lag) draw(land = true)
    if (late && last.answered > 0) hostStep()
    now += FRAME
    if (away) return
    val asked = frames.toList()
    frames.clear()
    compose()
    asked.forEach { it(now) }
    stale = asked.isNotEmpty() && host.unsettled
  }

  /** Nothing is under way. (A frame may still be asked for only to forget: rule 10.) */
  val idle get() = uplink.isEmpty() && downlink.isEmpty() && drawn == state && !stale && (away || !host.unsettled)

  /** One event handled, drawn, seen, and a host frame. */
  fun turn() {
    guestStep()
    hostStep()
    frame()
  }

  fun drain() {
    var n = 0
    while (!idle) {
      turn()
      check(n++ < 5_000) { "does not settle: '${shown.text}' and '$guest'" }
    }
  }
}
