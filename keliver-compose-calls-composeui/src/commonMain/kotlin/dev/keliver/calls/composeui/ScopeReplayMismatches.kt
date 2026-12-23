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
package dev.keliver.calls.composeui

import kotlinx.serialization.json.JsonElement

/**
 * Where a replay reports a command it does not know (MS4-22, M1): a guest built against a newer `values`
 * lock can send a scope command an older host has no tag for. The replay runs in the draw or layer phase
 * on every frame, so it must never throw for that: the command is skipped, as an unknown modifier is, and
 * the mismatch is reported once per scope and tag to the host's schema-mismatch channel (MS4-04; the
 * composeui host assigns [sink]).
 */
public object ScopeReplayMismatches {
  /** Receives each distinct mismatch's message once. The default prints it. */
  public var sink: (String) -> Unit = { println("keliver-compose: $it") }
  private val seen = mutableSetOf<String>()

  /** The commands skipped so far, as `Scope:tag`, for a test. */
  public val skipped: Set<String> get() = seen.toSet()

  public fun reset(): Unit = seen.clear()

  /**
   * Replays one recorded command with [step], never throwing in the host's draw pass: a command this host cannot decode (bytes a newer or
   * a faulty guest wrote, a value of a wrong shape, a theme reference the draw phase cannot resolve) is left out, reported once per
   * scope, tag and kind of error, and the rest of the block is drawn. Nested blocks replay through the same loops, so a failure inside one
   * leaves out that command only. Only `Exception`s are caught (a cancellation or an out-of-memory is not this host's to swallow).
   */
  public inline fun guarded(scope: String, command: JsonElement, step: (JsonElement) -> Unit) {
    try {
      step(command)
    } catch (e: Exception) {
      undecodable(scope, command, e)
    }
  }

  /** Reports a command [guarded] left out; public only because [guarded] is inline. */
  public fun undecodable(scope: String, command: JsonElement, e: Exception) {
    val tag = (command as? kotlinx.serialization.json.JsonObject)?.get("c")?.toString() ?: "?"
    if (seen.add("$scope:$tag:${e::class.simpleName}")) {
      sink("a recorded $scope command $tag could not be decoded (${e::class.simpleName}: ${e.message?.take(120)}); left out, the rest is drawn")
    }
  }

  /** A command [tag] of [scope] that this host does not know: skipped, and reported once. */
  public fun unknownCommand(scope: String, tag: Int) {
    if (seen.add("$scope:$tag")) sink("unknown $scope command $tag in a recorded drawing; skipped (the guest is newer than this host)")
  }
}
