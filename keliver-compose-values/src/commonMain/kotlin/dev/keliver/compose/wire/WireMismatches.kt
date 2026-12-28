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
package dev.keliver.compose.wire

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A name INSIDE a value that this side does not know (a newer guest's `GridCells` kind, a brush kind, an inset name): no lock level
 * can see it, so a value decoder that meets one gives a harmless value, never throws (a released host cannot be patched), and says so
 * here, once per message. A host points [sink] at its own mismatch channel.
 */
@KeliverGeneratedApi
public object WireMismatches {
  /** Receives each distinct message once. The default prints it. */
  public var sink: (String) -> Unit = { println("keliver-compose: $it") }
  private val said = SaidOnce()

  /** [message] can reach the log of a release app: no value a screen or a user gave, and a name through [wireName]. */
  public fun report(message: String): Unit = said.tell(message, sink) { message }

  /** Reports the first [message] of [about], whatever the later ones say. */
  internal fun reportOnce(about: Any, message: () -> String): Unit = said.tell(about, sink, message)

  /** For tests: forget what was reported. */
  public fun reset(): Unit = said.clear()
}

/**
 * What a report channel has said, so that each thing is said once. It keeps [MOST] of them, since a guest can send any number of
 * names: the next one is answered with a line that says so, and nothing more is told. On a host the channels pass their reports on to
 * one, so there [MOST] counts them all together. Any thread may use it: values are decoded on another one than they are drawn on.
 */
@KeliverGeneratedApi
@OptIn(ExperimentalAtomicApi::class)
public class SaidOnce {
  /** Never changed in place; [Full] is in it once the line about the rest was told. */
  private val said = AtomicReference(emptySet<Any>())

  /** What was told so far. */
  public val about: Set<Any> get() = said.load() - Full

  /** Gives [message] to [sink], unless [about] was told before. The [sink] is called after [about] is kept, under no lock. */
  public fun tell(about: Any, sink: (String) -> Unit, message: () -> String) {
    while (true) {
      val before = said.load()
      if (about in before || before.size > MOST) return
      val isFull = before.size == MOST
      if (!said.compareAndSet(before, before + (if (isFull) Full else about))) continue
      sink(if (isFull) "more than $MOST different reports; the others are not told" else message())
      return
    }
  }

  public fun clear() {
    said.store(emptySet())
  }

  private object Full

  public companion object {
    public const val MOST: Int = 256
  }
}

/**
 * [text], which the wire gives where a name belongs (an icon's, a key, a kind), as a report may show it: itself when it is written as
 * a name in code is, else `(not a name)`. What stands there may be anything, and a report can reach the log of a release app.
 *
 * A name in code is at most 64 ASCII letters, digits (at most four), `_`, `.` and `-`, and begins with a letter, `_` or `?`. So any
 * single word passes, whatever it means, and a name with a space or a slash in it does not, though it may be a right one.
 */
@KeliverGeneratedApi
public fun wireName(text: String): String {
  val isName = text.length in 1..64 &&
    (text[0].isAsciiLetter() || text[0] == '_' || text[0] == '?') &&
    text.drop(1).all { it.isAsciiLetter() || it in '0'..'9' || it == '_' || it == '.' || it == '-' } &&
    text.count { it in '0'..'9' } <= 4
  return if (isName) text else "(not a name)"
}

/** [code], a number the wire gives where a constant's belongs, as a report may show it: itself up to three digits, else `?`. */
@KeliverGeneratedApi
public fun wireCode(code: Int?): String = if (code != null && code in -999..999) "$code" else "?"

private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

/** [unknownForm] for a [what] with a [name] the wire gave. */
@OptIn(KeliverGeneratedApi::class)
internal fun <T> unknownForm(what: String, name: String, instead: T): T = unknownForm("$what '${wireName(name)}'", instead)

/** Reports [what] (a form this side does not know) and gives [instead]. */
@OptIn(KeliverGeneratedApi::class)
internal fun <T> unknownForm(what: String, instead: T): T {
  WireMismatches.report("$what is not known to this host (a newer guest's); a default is used instead")
  return instead
}
