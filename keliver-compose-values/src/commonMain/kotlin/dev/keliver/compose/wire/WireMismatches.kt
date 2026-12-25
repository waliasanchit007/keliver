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

/**
 * A name INSIDE a value that this side does not know (a newer guest's `GridCells` kind, a brush kind, an inset name): no lock level
 * can see it, so a value decoder that meets one gives a harmless value, never throws (a released host cannot be patched), and says so
 * here, once per message. A host points [sink] at its own mismatch channel.
 */
@KeliverGeneratedApi
public object WireMismatches {
  /** Receives each distinct message once. The default prints it. */
  public var sink: (String) -> Unit = { println("keliver-compose: $it") }
  private val seen = mutableSetOf<Any>()

  public fun report(message: String) {
    if (seen.add(message)) sink(message)
  }

  /** Reports the first [message] of [about], whatever the later ones say. */
  internal fun reportOnce(about: Any, message: () -> String) {
    if (seen.add(about)) sink(message())
  }

  /** For tests: forget what was reported. */
  public fun reset(): Unit = seen.clear()
}

/** Reports [what] (a form this side does not know) and gives [instead]. */
@OptIn(KeliverGeneratedApi::class)
internal fun <T> unknownForm(what: String, instead: T): T {
  WireMismatches.report("$what is not known to this host (a newer guest's); a default is used instead")
  return instead
}
