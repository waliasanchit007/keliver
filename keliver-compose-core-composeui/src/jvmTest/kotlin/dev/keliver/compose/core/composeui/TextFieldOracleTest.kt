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

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * U76 (design §45.2): a session of edits, Sends and changes by the app, run twice: with an app that answers at once ([InstantRun], Compose on
 * one thread) and with a slow one behind the host's real field code ([DelayedRun]). A failure prints its seed and what was done.
 */
class TextFieldOracleTest {
  private val echo = GuestApp("echo") { _, new -> new }
  private val upper = GuestApp("upper") { _, new -> new.uppercase() }
  private val capitalise = GuestApp("capitalise") { _, new -> new.replaceFirstChar { it.uppercase() } }
  private val digits = GuestApp("digits") { _, new -> new.filter(Char::isDigit) }
  private val max5 = GuestApp("max 5") { _, new -> new.take(5) }
  private val phone = GuestApp("phone") { _, new ->
    val d = new.filter(Char::isDigit).take(10)
    if (d.length > 5) d.take(5) + "-" + d.drop(5) else d
  }
  private val groups = GuestApp("groups") { _, new -> new.filter(Char::isDigit).chunked(4).joinToString(" ") }
  private val refuses = GuestApp("refuses") { old, new -> if (new.all(Char::isDigit)) new else old }
  private val rules = listOf(upper, capitalise, digits, max5, phone, groups, refuses)

  private fun FieldRun.type(s: String) = s.forEach { act(Act.Type(it.toString())) }

  private fun FieldRun.check(text: String, vararg messages: String, about: String = "") {
    assertEquals(text, shown.text, about)
    assertEquals(text, guest, "the app's value, $about")
    assertEquals(messages.toList(), this.messages, about)
  }

  private fun both(app: GuestApp, late: Boolean = false, body: DelayedRun.(about: String) -> Unit) {
    for (values in listOf(false, true)) DelayedRun(app, values, late).body("$app values=$values late=$late")
  }

  // The review's cases.

  @Test fun aTapIntoTheWordBeforeTheClearArrivesIsNoCrash() = both(echo) {
    type("hello")
    drain()
    act(Act.Send(keyboard = true))
    act(Act.Left)
    act(Act.Left)
    act(Act.Region)
    act(Act.Left)
    drain()
    check("", "hello", about = it)
  }

  @Test fun aFormatterAndSendDoNotBringTheTextBack() {
    for (keyboard in listOf(true, false)) {
      for (turns in 0..5) {
        both(capitalise) {
          type("hello")
          repeat(turns) { turn() }
          act(Act.Send(keyboard))
          drain()
          check("", "Hello", about = "$it after $turns turns")
        }
        both(capitalise) {
          type("hello")
          repeat(turns) { turn() }
          act(Act.Send(keyboard))
          type("you")
          drain()
          check("You", "Hello", about = "$it after $turns turns")
        }
        both(digits) {
          type("12a3")
          repeat(turns) { turn() }
          act(Act.Send(keyboard))
          type("4")
          drain()
          check("4", "123", about = "$it after $turns turns")
        }
      }
    }
  }

  @Test fun aChipThenSendThenTypingLeavesOnlyTheTyping() = both(echo) {
    act(Act.Set("Yes"))
    drain()
    act(Act.Send(keyboard = false))
    type("o")
    drain()
    check("o", "Yes", about = it)
  }

  @Test fun anAdoptedTextIsTheBaseOfTheNextChange() {
    both(upper) {
      type("ab")
      drain()
      act(Act.Send(keyboard = true))
      type("c")
      drain()
      check("C", "AB", about = it)
    }
    both(max5) {
      type("abcdefg")
      drain()
      act(Act.Send(keyboard = true))
      type("xy")
      drain()
      check("xy", "abcde", about = it)
    }
  }

  @Test fun aStateThatLandsAFrameLateKeepsTheFirstLetter() = both(echo, late = true) {
    type("ab")
    drain()
    check("ab", about = it)
    type("c")
    turn()
    type("d")
    drain()
    check("abcd", about = it)
  }

  @Test fun theFirstMessageSentAndTypedOnBeforeTheAppDrewAnything() {
    for (values in listOf(false, true)) {
      with(DelayedRun(echo, values)) {
        type("hi")
        act(Act.Send(keyboard = true))
        type("you")
        repeat(2) { guestStep(draw = false) }
        drain()
        check("you", "hi", about = "values=$values")
      }
    }
  }

  @Test fun theWholeTextReplacedByALetterItBeganWith() = both(echo) {
    type("hello")
    act(Act.Send(keyboard = false))
    act(Act.SelectAll)
    type("h")
    drain()
    check("h", "hello", about = it)
  }

  // Random sessions. The seed is all that is needed to run one again.

  private val seeds = (0 until 5_000) + listOf(3_517_502)

  private val pieces = listOf("a", "b", "l", "o", "1", "2", "a", "\u0928", "\u092E", "\u304B", "\uD83D\uDE00", "lo", "wide world")
  private val composing = listOf("\u0928", "\u0928\u092E", "\u0928\u092E\u0938\u094D", "k", "\u304B", "\u304Bn", "\u304B\u306A", "\uD83D\uDE00")

  private fun sweep(kind: String, body: (seed: Int, r: Random, log: MutableList<String>) -> Unit) {
    val failed = mutableListOf<Pair<Int, String>>()
    for (seed in seeds) {
      val log = mutableListOf<String>()
      try {
        body(seed, Random(seed), log)
      } catch (e: Throwable) {
        failed += log.size to "seed $seed: ${e::class.simpleName} ${e.message}\n    $log"
      }
    }
    println("U76 oracle, $kind: ${seeds.size} sessions, ${failed.size} failed")
    // The shortest sessions say most.
    if (failed.isNotEmpty()) {
      fail("$kind: ${failed.size} of ${seeds.size} sessions failed\n" + failed.sortedBy { it.first }.take(6).joinToString("\n") { it.second })
    }
  }

  /** Sessions of every length, short ones too: they are the ones to read when one fails. */
  private fun steps(seed: Int) = 8 + seed % 73

  /** Lets the slow side run for a while. */
  private fun DelayedRun.wait(r: Random, log: MutableList<String>) {
    val n = r.nextInt(3)
    when (r.nextInt(3)) {
      0 -> guestStep(draw = n > 0)
      1 -> hostStep(coalesce = n)
      else -> frame().also { log += "|" }
    }
  }

  private fun chat(seed: Int, r: Random, log: MutableList<String>, late: Boolean, sets: Boolean) {
    val values = seed % 2 == 0
    val instant = InstantRun(echo, values)
    val slow = DelayedRun(echo, values, late, log, lag = 1 + seed / 2 % 6)
    // From the app's own change until everything has settled: a second one then is the stated limit (f), and a move or a deletion made
    // on what only the slow screen still shows is another intent than on the instant one.
    var own = false
    var set = false
    var front = false
    log += "values=$values"
    repeat(steps(seed)) {
      if (own && slow.idle) {
        own = false
        set = false
      }
      if (!own) front = false
      if (r.nextInt(5) < 3) return@repeat slow.wait(r, log)
      val composed = slow.shown.composition != null
      val acts: List<Act> = when (r.nextInt(12)) {
        0, 1, 2, 3 -> listOf(Act.Type(pieces.random(r)))
        4 -> if (set || (own && composed)) emptyList() else listOf(Act.Compose(composing.random(r)))
        // Right after a chip a late app's answer to an event with the same text says nothing (a stated limit), and a region would take letters
        // that only the slow screen still shows.
        5 -> if (set) emptyList() else listOf(if (!front && r.nextBoolean()) Act.Region else Act.Compose(null))
        6 -> if (set) emptyList() else listOf(Act.Backspace)
        7 -> if (front) emptyList() else listOf(if (own) Act.End else Act.Left)
        8 -> if (set) emptyList() else listOf(Act.Home)
        9 -> if (set) emptyList() else listOf(Act.SelectAll)
        else -> when {
          own -> emptyList()
          sets && r.nextBoolean() -> listOf(Act.Compose(null), Act.End, Act.Set(listOf("Yes", "No thanks", "\uD83C\uDF89").random(r)))
          // A button before a late app drew anything typed: its clear looks like that of an app that draws at once (a stated limit).
          else -> listOf(Act.Compose(null), Act.Send(keyboard = !slow.drew || (late && !slow.known) || r.nextBoolean()))
        }
      }
      for (a in acts) {
        // The same letter typed over itself, selected: a field reports no change of text, so nobody can tell it from a tap.
        val typed = if (own && (a is Act.Type || a is Act.Compose)) edited(slow.shown, a) else null
        if (typed != null && !slow.shown.selection.collapsed && typed.text == slow.shown.text) continue
        // A composition the app's change ended in one of the runs only: the keyboard starts anew there.
        if (a is Act.Compose && a.text != null && (slow.shown.composition == null) != (instant.shown.composition == null)) continue
        // The person sees another text selected, or an empty field, on the slow screen: what they do next is another intent.
        val edit = a is Act.Type || a is Act.Compose || a == Act.Backspace
        if (edit && slow.shown.selection.collapsed != instant.shown.selection.collapsed && instant.shown.text.isNotEmpty()) continue
        if (edit && !slow.shown.selection.collapsed && instant.shown.text !in slow.shown.text) continue
        // A late app's first answer can empty the field for a frame, and the caret with it.
        if (late && edit && (slow.shown.selection.end == slow.shown.text.length) != (instant.shown.selection.end == instant.shown.text.length)) continue
        if (a == Act.Backspace && slow.shown.text.isEmpty() && instant.shown.text.isNotEmpty()) continue
        if (a == Act.Home || (a is Act.Send && slow.shown.selection.min < slow.shown.text.length)) front = true
        // A chip that sets the text of an event in flight again draws as that event's echo (a stated limit).
        if (a is Act.Set && (a.text == slow.seen || a.text == slow.guest || slow.inFlight(a.text))) continue
        if (a is Act.Set) set = true
        if (a is Act.Set || a is Act.Send) own = true
        log += "$a"
        instant.act(a)
        slow.act(a)
      }
    }
    slow.drain()
    assertEquals(instant.shown.text, slow.shown.text, "shown")
    assertEquals(instant.shown.text, slow.guest, "the app's value")
    assertEquals(instant.messages, slow.messages, "sent")
  }

  @Test fun aChatEndsAsTheInstantOne() = sweep("chat") { seed, r, log -> chat(seed, r, log, late = false, sets = false) }

  @Test fun aChatWithALateStateEndsAsTheInstantOne() = sweep("chat, late state") { seed, r, log -> chat(seed, r, log, late = true, sets = false) }

  @Test fun chipsAndAnswersEndAsTheInstantOnes() = sweep("sets") { seed, r, log -> chat(seed, r, log, late = false, sets = true) }

  @Test fun chipsAndAnswersWithALateStateEndAsTheInstantOnes() = sweep("sets, late state") { seed, r, log -> chat(seed, r, log, late = true, sets = true) }

  /** An app with a rule, typed into at the end, with a Send now and then: as the instant one. */
  @Test fun aRuleTypedIntoFastEndsAsTheInstantOne() = sweep("rules, typing and Send") { seed, r, log ->
    val stateless = rules - refuses
    val app = stateless[seed / 2 % stateless.size]
    val values = seed % 2 == 0
    val instant = InstantRun(app, values)
    val slow = DelayedRun(app, values, log = log)
    log += "$app values=$values"
    var own = false
    repeat(steps(seed)) {
      if (own && slow.idle) own = false
      if (r.nextInt(5) < 3) return@repeat slow.wait(r, log)
      val send = !own && r.nextInt(8) == 0
      if (send) own = true
      val a = if (send) Act.Send(keyboard = !slow.drew || r.nextBoolean()) else Act.Type(listOf("1", "2", "3", "x", "l", "l").random(r))
      log += "$a"
      instant.act(a)
      slow.act(a)
    }
    slow.drain()
    assertEquals(instant.shown.text, slow.shown.text, "shown")
    assertEquals(instant.shown.text, slow.guest, "the app's value")
    assertEquals(instant.messages, slow.messages, "sent")
  }

  /** An app with a rule, edited anywhere: no throw, both sides equal, the rule holds, a message is sent once. */
  @Test fun aRuleEditedAnywhereEndsEqualAndHolds() = sweep("rules, edits anywhere") { seed, r, log ->
    val app = rules[seed / 4 % rules.size]
    val late = seed / 2 % 2 == 0
    val slow = DelayedRun(app, values = seed % 2 == 0, late = late, log = log)
    log += "$app values=${slow.values} late=$late"
    var sends = 0
    repeat(steps(seed)) {
      if (r.nextBoolean()) return@repeat slow.wait(r, log)
      val a = when (r.nextInt(12)) {
        0, 1, 2, 3 -> Act.Type(pieces.random(r))
        4 -> Act.Compose(composing.random(r))
        5 -> if (r.nextBoolean()) Act.Region else Act.Compose(null)
        6 -> Act.Backspace
        7 -> Act.Left
        8 -> Act.Home
        9 -> Act.SelectAll
        10 -> Act.Set("12")
        else -> Act.Send(keyboard = r.nextBoolean()).also { sends++ }
      }
      log += "$a"
      slow.act(a)
    }
    slow.drain()
    assertEquals(slow.guest, slow.shown.text, "both sides")
    assertEquals(app.rule(slow.guest, slow.guest), slow.guest, "the app's rule")
    assertEquals(sends, slow.messages.size, "sent once each")
  }
}
