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

import dev.keliver.compose.wire.SaidOnce
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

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
  private val said = SaidOnce()

  /** The commands skipped so far, as `Scope:tag`, for a test. */
  public val skipped: Set<String> get() = said.about.mapTo(mutableSetOf()) { it.toString() }

  public fun reset() {
    said.clear()
    failed.fill(null)
    failedCount = 0
    failedNext = 0
  }

  /** How many failed commands [guarded] remembers by identity. */
  public const val REMEMBERED: Int = 32

  /**
   * Replays one recorded command with [step], never throwing in the host's draw pass: a command this host cannot decode (bytes a newer or
   * a faulty guest wrote, a value of a wrong shape, a theme reference the draw phase cannot resolve) is left out, reported once per
   * scope, tag and kind of error, and the rest of the block is drawn. Nested blocks replay through the same loops, so a failure inside one
   * leaves out that command only. Only `Exception`s are caught: a cancellation is rethrown (`CancellationException` is an
   * `IllegalStateException`, so it would otherwise be caught; a draw pass never suspends, so it does not arise there, but a replay run inside
   * a coroutine must not swallow it), and an out-of-memory is an `Error`, never caught.
   *
   * A command that fails to **decode** ([decoding], which the generated replay puts round every read of the recorded text) is remembered
   * by identity (the last [REMEMBERED] ones): the block's parsed commands are the same objects on every frame, so a drawing that animates
   * does not decode, throw and format a report again for each frame. A block recorded again has new objects, so a changed block is tried
   * afresh. Any other failure can depend on the frame (an inset too large for this size, an exception inside `drawContent()`), so that
   * command is tried again on the next frame; it is still reported once.
   */
  public inline fun guarded(scope: String, command: JsonElement, step: (JsonElement) -> Unit) {
    if (failedBefore(command)) return
    try {
      step(command)
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
      throw e
    } catch (e: Exception) {
      undecodable(scope, command, e)
    }
  }

  private val failed = arrayOfNulls<JsonElement>(REMEMBERED)
  private var failedCount = 0
  private var failedNext = 0

  /** True when [command] (this very object) failed before; public only because [guarded] is inline. */
  public fun failedBefore(command: JsonElement): Boolean {
    if (failedCount == 0) return false
    for (i in 0 until failedCount) if (failed[i] === command) return true
    return false
  }

  /** Reports a command [guarded] left out, and remembers one that failed to decode; public only because [guarded] is inline. */
  public fun undecodable(scope: String, command: JsonElement, e: Exception) {
    if (e is DecodeFailure) {
      failed[failedNext] = command
      failedNext = (failedNext + 1) % REMEMBERED
      if (failedCount < REMEMBERED) failedCount++
    }
    @Suppress("NAME_SHADOWING")
    val e = (e as? DecodeFailure)?.cause ?: e
    val tag = ((command as? JsonObject)?.get("c") as? JsonPrimitive)?.intOrNull ?: "?"
    // Without the error's message, which can quote the recorded text.
    said.tell("$scope:$tag:${e::class.simpleName}", sink) {
      "a recorded $scope command $tag could not be decoded (${e::class.simpleName}); left out, the rest is drawn"
    }
  }

  /** A value that was drawn as something else: [message], once. */
  internal fun report(message: String): Unit = said.tell(message, sink) { message }

  /** A command [tag] of [scope] that this host does not know: skipped, and reported once. */
  public fun unknownCommand(scope: String, tag: Int): Unit = said.tell("$scope:$tag", sink) {
    "unknown $scope command $tag in a recorded drawing; skipped (the guest is newer than this host)"
  }
}

/** A command's recorded text could not be read: the same text fails the same way on every frame. */
internal class DecodeFailure(override val cause: Exception) : Exception(cause.message)

/** Runs [read], a read of recorded text and nothing that draws: what it throws is a [DecodeFailure]. A cancellation is rethrown as it is. */
internal inline fun <T> decoding(read: () -> T): T = try {
  read()
} catch (e: kotlin.coroutines.cancellation.CancellationException) {
  throw e
} catch (e: Exception) {
  throw DecodeFailure(e)
}
