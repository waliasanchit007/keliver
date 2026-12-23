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

/** One changed span: `[start, end)` of the base text replaced by [inserted]. Empty when nothing changed. */
private class Change(val start: Int, val end: Int, val inserted: String) {
  val delta: Int get() = inserted.length - (end - start)
}

/**
 * The one span in which [new] differs from [base]. With a [caret] in [new], the change is taken to end at the caret when the
 * text after the caret is [base]'s end (so a letter typed into a run of the same letter is placed where it was typed);
 * otherwise the change is found from the front. A surrogate pair is never split.
 */
private fun change(base: String, new: String, caret: Int = -1): Change {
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
  return Change(prefix, base.length - suffix, new.substring(prefix, new.length - suffix))
}

/**
 * The guest's change to [base] (a formatter's separator, a rejected character, a clear on send) and the user's change to [base]
 * (what was typed since) applied together, or null when they overlap and the user's text stays. They overlap when they change
 * the same characters, when one inserts inside what the other removes, and when the guest REPLACES text (an uppercase, a
 * rewrite) right beside what the user changed (the user's text is then not a change of its own). Two insertions at one place
 * put the guest's first: it formats what was there before the user's typing.
 *
 * The caret is where the user's was, in the user's own text; the composing region is kept only if it lies in the user's span.
 */
internal fun mergeTextChanges(base: String, guest: String, user: TextFieldValue): TextFieldValue? {
  val g = change(base, guest)
  val caret = if (user.selection.collapsed) user.selection.end else -1
  val u = change(base, user.text, caret)
  val userChanged = u.start != u.end || u.inserted.isNotEmpty()
  if (userChanged) {
    if (g.start < u.end && u.start < g.end) return null
    if (g.end > g.start && g.inserted.isNotEmpty() && (u.start == g.end || u.end == g.start)) return null
  }
  val guestFirst = g.end <= u.start
  val text = StringBuilder(base.length + g.delta + u.delta)
  val (first, second) = if (guestFirst) g to u else u to g
  text.append(base, 0, first.start).append(first.inserted)
    .append(base, first.end, second.start).append(second.inserted)
    .append(base, second.end, base.length)

  // A position in the user's text, in the merged one.
  val map: (Int) -> Int = if (guestFirst) {
    { o ->
      if (o >= g.end) {
        o + g.delta
      } else if (o > g.start) {
        g.start + g.inserted.length
      } else {
        o
      }
    }
  } else {
    val start = g.start + u.delta
    val end = g.end + u.delta
    { o ->
      if (o <= start) {
        o
      } else if (o >= end) {
        o + g.delta
      } else {
        start + g.inserted.length
      }
    }
  }
  val composition = user.composition?.takeIf { it.min >= u.start && it.max <= u.start + u.inserted.length }
  return TextFieldValue(
    text.toString(),
    TextRange(map(user.selection.start).coerceIn(0, text.length), map(user.selection.end).coerceIn(0, text.length)),
    composition?.let { TextRange(map(it.start), map(it.end)) },
  )
}
