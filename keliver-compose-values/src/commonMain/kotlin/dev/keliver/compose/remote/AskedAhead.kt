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
package dev.keliver.compose.remote

import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * A state's `(E) -> Boolean` argument (`confirmValueChange`), whose answer the host needs in the middle of a gesture and cannot wait
 * for (design §58). [entries] are few, so the guest asks [question] about each AHEAD and sends the answers with the state's
 * arguments ([toWire]); they are asked again whenever a state that [question] read changes.
 *
 * [question] may write Compose state too (`if (dirty) { askFirst = true; false } else true`): asked ahead, its writes are thrown away;
 * when the host then uses the answer it says so ([onAsked]), and [question] runs again, for its writes.
 */
@KeliverGeneratedApi
public class AskedAhead<E : Enum<E>>(private val entries: List<E>, private val question: () -> (E) -> Boolean) {
  /**
   * The entries whose question wrote state: the host tells the guest when it uses their answer. An entry stays: writing `true` over
   * `true` is no write, and nothing runs [toWire] again when the state is `false` once more, as a write is not a read.
   */
  private val writes = HashSet<E>()

  private class Answer(val question: Any, val allowed: Boolean, val read: Map<State<*>, Any?>)

  private val answers = HashMap<E, Answer>()

  /** `{"no":["Hidden"],"tell":["Hidden"]}`, or null when every entry is allowed and none writes. Observes what the question reads. */
  public fun toWire(): JsonObject? {
    val latest = question()
    val no = entries.filter { !allows(latest, it) }
    val tell = entries.filter { it in writes }
    if (no.isEmpty() && tell.isEmpty()) return null
    return JsonObject(listOf(NO to no, TELL to tell).filter { it.second.isNotEmpty() }.associate { (k, v) -> k to names(v) })
  }

  /** The host used its answer for the entry named [value]: the writes of the question happen now. */
  public fun onAsked(value: JsonElement) {
    val name = (value as? JsonPrimitive)?.contentOrNull
    val entry = entries.firstOrNull { it.name == name && it in writes } ?: return
    question()(entry)
  }

  private fun allows(latest: (E) -> Boolean, entry: E): Boolean {
    // The common question only reads: a read-only snapshot shows that it does, and wakes nobody.
    val readOnly = Snapshot.takeSnapshot()
    try {
      val allowed = readOnly.enter { latest(entry) }
      answers -= entry
      return allowed
    } catch (e: IllegalStateException) {
      if (READ_ONLY !in e.message.orEmpty()) throw e
    } finally {
      readOnly.dispose()
    }
    // A write in the snapshot below wakes the scopes that read what it wrote, this one too if the question reads it. The same
    // question with the same values has the same answer: it is not run again, so that ends.
    answers[entry]?.takeIf { a -> a.question === latest && a.read.all { (state, was) -> state.value == was } }?.let { return it.allowed }
    val read = HashSet<Any>()
    val dropped = Snapshot.takeMutableSnapshot(readObserver = { read += it })
    try {
      val allowed = dropped.enter { latest(entry) }
      writes += entry
      // A list or a map has no one value to compare: a question that reads one is always run.
      if (read.all { it is State<*> }) {
        answers[entry] = Answer(latest, allowed, Snapshot.withoutReadObservation { read.associate { (it as State<*>) to it.value } })
      } else {
        answers -= entry
      }
      return allowed
    } finally {
      dropped.dispose()
    }
  }

  private fun names(values: List<E>) = JsonArray(values.map { JsonPrimitive(it.name) })

  public companion object {
    /** The entries the host refuses. */
    public const val NO: String = "no"

    /** The entries whose use the host reports, in [field]. */
    public const val TELL: String = "tell"

    /**
     * The [RemoteReport.fields] key of an entry the host has just used the answer of; the value is the entry's name. Below zero, where
     * no member of a state is (tags start at 1), and one key per entry: a report that replaces an undelivered one keeps its other keys.
     */
    public fun field(entry: Enum<*>): Int = -1 - entry.ordinal

    /** In the message Compose throws for a write in a read-only snapshot (`AskedAheadTest` pins it). */
    private const val READ_ONLY = "read-only snapshot"
  }
}
