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
package dev.keliver.compose.generator

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * The shared `values` lock (docs/MS4_PLAN.md MS4-42, section 2.2): one append-only lock for every
 * value a guest builds and the host rebuilds by replaying the call that made it. Every widget group
 * depends on it, and it is "the one serial point every group appends to": appends are small and
 * mechanical, and parallel appends resolve by merging `origin/main` and regenerating (never by
 * hand-merging this file).
 *
 * Keyed by the Compose declaration ([ProducerKey]), so a value's tag does not depend on which group
 * first used it. A key never changes its tag, a parameter never changes when it started to travel.
 */
@Serializable
data class ValuesLock(
  val level: Int = 0,
  val nextTag: Int = 1,
  /** Producers (constructors, factories, constants) and receiver members, by [ProducerKey]. */
  val producers: Map<String, ValuesEntry> = emptyMap(),
  /**
   * MS4-22 (G3): the members of the recorded scopes (`DrawScope.drawRect(…)`, `DrawTransform.rotate(…)`,
   * `GraphicsLayerScope.scaleX=`), by `<scope>#<member>` key. A recorded command crosses as
   * `{"c":<tag>,…}`. The tags come from the same counter as the producers' (one number space, one
   * serial point), and the same append-only rule holds: a command keeps its tag and its parameters'
   * levels. Not written while no scope is configured.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val scopes: Map<String, ValuesEntry> = emptyMap(),
  /**
   * Producers that left the call records on purpose, each with its tag reserved, so no later key
   * takes it (MS4-13: `Rect`'s producers, once the guest's `Rect` became Compose's own type with a
   * hand codec). An entry here is never dropped, and [checkValuesAppendOnly] accepts a producer
   * that moved here with its tag unchanged; nothing else may leave [producers].
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val retired: Map<String, RetiredEntry> = emptyMap(),
)

/** A [ValuesLock.retired] producer: its old [tag] and level ([since]), the level it was retired at, and why. */
@Serializable
data class RetiredEntry(
  val tag: Int,
  val since: Int,
  val retiredAt: Int,
  val reason: String,
)

@Serializable
data class ValuesEntry(
  /** The tag a call record carries on the wire (`{"call":<tag>,…}`). */
  val tag: Int,
  /** The level at which this entry was appended. */
  val since: Int,
  /**
   * The parameters that travel, each with the level it started travelling at (a parameter whose
   * type gained a mirror later is appended here at the new level, as in a widget's wire).
   */
  val wire: Map<String, Int> = emptyMap(),
)

/**
 * Builds the new lock from what the generator emitted. It is NOT seeded from the old lock: a key the
 * generator did not emit is absent from the result, so [checkValuesAppendOnly] reports it as removed
 * (review of #339, M1: a builder that started from the old entries could only add, and the check could
 * never fail). An emitted key takes the old entry's tag and level, and a parameter that no longer
 * travels is dropped from its wire, which the check reports too.
 */
class ValuesLockBuilder(private val old: ValuesLock) {
  private val producers = mutableMapOf<String, ValuesEntry>()
  private var nextTag = old.nextTag
  private var appended = false
  private val newLevel = old.level + 1

  /** The entry for [key] travelling [wire] parameters: the existing one (a newly travelling parameter appended at the new level), or a new one. */
  fun producer(key: String, wire: List<String>): ValuesEntry {
    val existing = old.producers[key]
    val entry = if (existing == null) {
      appended = true
      ValuesEntry(nextTag++, newLevel, wire.associateWith { newLevel })
    } else {
      if (wire.any { it !in existing.wire }) appended = true
      existing.copy(wire = wire.associateWith { existing.wire[it] ?: newLevel })
    }
    producers[key] = entry
    return entry
  }

  /** Keeps [key]'s old entry unchanged (a hidden overload whose replay goes through its successor); null when the lock has no such key. */
  fun keep(key: String): ValuesEntry? = old.producers[key]?.also { producers[key] = it }

  private val retired = old.retired.toMutableMap()

  /**
   * Moves [key] (a producer of the old lock the generator no longer emits) to the retired entries,
   * its tag reserved, for [reason]. Retiring is a change, so it starts a new level. False when the
   * old lock has no such producer.
   */
  fun retire(key: String, reason: String): Boolean {
    val entry = old.producers[key] ?: return false
    retired[key] = RetiredEntry(entry.tag, entry.since, newLevel, reason)
    appended = true
    return true
  }

  fun build(): ValuesLock = ValuesLock(
    level = if (appended) newLevel else old.level,
    nextTag = nextTag,
    producers = producers.toSortedMap(),
    retired = retired.toSortedMap(),
  )
}

/** Appends only: every old key keeps its tag and its parameters' levels, or is retired with its tag kept. */
fun checkValuesAppendOnly(old: ValuesLock, new: ValuesLock): List<String> = buildList {
  for ((key, entry) in old.producers) {
    val now = new.producers[key]
    val retired = new.retired[key]
    when {
      now == null && retired != null && old.retired[key] == null ->
        if (retired.tag != entry.tag || retired.since != entry.since) add("producer $key was retired with a different tag or level")
      now == null -> add("producer $key was removed (retire it with a reserved tag instead)")
      now.tag != entry.tag -> add("producer $key changed its tag")
      now.since != entry.since -> add("producer $key changed its level")
      entry.wire.any { (p, level) -> now.wire[p] != level } -> add("producer $key stopped sending a parameter, or changed when it started")
    }
  }
  for ((key, entry) in old.scopes) {
    val now = new.scopes[key]
    when {
      now == null -> add("scope member $key was removed (retire it with a reserved tag instead)")
      now.tag != entry.tag -> add("scope member $key changed its tag")
      now.since != entry.since -> add("scope member $key changed its level")
      entry.wire.any { (p, level) -> now.wire[p] != level } -> add("scope member $key stopped sending a parameter, or changed when it started")
    }
  }
  for ((key, entry) in old.retired) {
    if (new.retired[key] != entry) add("retired producer $key was dropped or changed (its tag stays reserved)")
  }
  val reserved = new.retired.values.map { it.tag }.toSet()
  for ((key, entry) in new.producers) {
    if (entry.tag in reserved) add("producer $key took the reserved tag ${entry.tag} of a retired producer")
  }
  if (new.nextTag < old.nextTag) add("the next-tag counter went backwards")
  if (new.level < old.level) add("the level went backwards")
}
