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
   * The form grammar (design §45): each text form a string property carries (animation specs, per-frame forms, styles, the
   * reveal's answers and ack), by name, with the version the code writes. Read from the forms' own `@form` lines.
   * Not written while no form is named.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val forms: Map<String, FormEntry> = emptyMap(),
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
  /**
   * The default of each of those a record can leave out (DefaultsLock.kt): the replay uses the host's own for it, so another one is
   * another value from the same record, and [checkValuesAppendOnly] refuses it. Recorded without raising the level; null in a lock
   * written before.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val defaults: Map<String, String>? = null,
  /** Those of [defaults] that were changed on purpose after they were recorded (the config's `changedDefaults`), with the reason. */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val changedDefaults: Map<String, ChangedDefault>? = null,
) {
  /** This entry, whose [key] is the lock's, with the defaults [now], joined with those of [old] (the entry it was). */
  internal fun recording(key: String, old: ValuesEntry?, now: Map<String, String>, record: DefaultsRecord): ValuesEntry {
    val merged = record.merge(key, old?.defaults, now)
    return copy(defaults = merged, changedDefaults = record.changes(key, old?.defaults, old?.changedDefaults, merged))
  }
}

/**
 * Builds the new lock from what the generator emitted. It is NOT seeded from the old lock: a key the
 * generator did not emit is absent from the result, so [checkValuesAppendOnly] reports it as removed
 * (review of #339, M1: a builder that started from the old entries could only add, and the check could
 * never fail). An emitted key takes the old entry's tag and level, and a parameter that no longer
 * travels is dropped from its wire, which the check reports too.
 */
class ValuesLockBuilder internal constructor(private val old: ValuesLock, private val record: DefaultsRecord) {
  constructor(old: ValuesLock) : this(old, DefaultsRecord(emptyMap()))

  private val producers = mutableMapOf<String, ValuesEntry>()
  private var nextTag = old.nextTag
  private var appended = false
  private val newLevel = old.level + 1

  /** U67's half for call records: a parameter an existing producer starts to send, and that has no Compose default (see [lateRequiredFields]). */
  val problems = mutableListOf<String>()

  /**
   * The entry for [key] travelling [wire] parameters, with the [defaults] of those that have one: the existing one (a newly
   * travelling parameter appended at the new level), or a new one.
   */
  fun producer(key: String, wire: List<String>, required: Set<String> = emptySet(), defaults: Map<String, String> = emptyMap()): ValuesEntry {
    val existing = old.producers[key]
    val entry = if (existing == null) {
      appended = true
      ValuesEntry(nextTag++, newLevel, wire.associateWith { newLevel })
    } else {
      lateRequiredFields("producer", key, existing, wire, required)?.let { problems += it }
      if (wire.any { it !in existing.wire }) appended = true
      existing.copy(wire = wire.associateWith { existing.wire[it] ?: newLevel })
    }.recording(key, existing, defaults, record)
    producers[key] = entry
    return entry
  }

  /**
   * Keeps [key]'s old entry (a hidden overload whose replay goes through its successor, whose [defaults] fill in what an old record
   * left out); null when the lock has no such key. A default the successor gives to what the old overload required is not its: every
   * record of the old overload carries that argument.
   */
  fun keep(key: String, defaults: Map<String, String> = emptyMap()): ValuesEntry? = old.producers[key]?.let { existing ->
    val leftOut = defaults.filterKeys { it in (existing.defaults?.keys ?: existing.wire.keys) }
    existing.recording(key, existing, leftOut, record).also { producers[key] = it }
  }

  fun build(): ValuesLock = ValuesLock(
    level = if (appended) newLevel else old.level,
    nextTag = nextTag,
    producers = producers.toSortedMap(),
  )
}

/**
 * KNOWN_BUGS U67 for the values lock: a parameter [existing] did not send and [wire] now does is one an older call record
 * omits; the host's replay then has to take Compose's default, so a parameter without one ([required]) would break the
 * replay of the older record. Null when every such parameter has a default.
 */
fun lateRequiredFields(what: String, key: String, existing: ValuesEntry, wire: List<String>, required: Set<String>): String? {
  val late = wire.filter { it !in existing.wire && it in required }
  if (late.isEmpty()) return null
  return "$what $key: new wire field ${late.joinToString()} of an existing entry has no Compose default, so an older call record (which never sends it) cannot be replayed; give it a default or keep it off the wire (a new overload is a new key)"
}

/** Appends only: every old key keeps its tag and its parameters' levels. */
fun checkValuesAppendOnly(old: ValuesLock, new: ValuesLock): List<String> = buildList {
  for ((key, entry) in old.producers) {
    val now = new.producers[key]
    when {
      now == null -> add("producer $key was removed (retire it with a reserved tag instead)")
      now.tag != entry.tag -> add("producer $key changed its tag")
      now.since != entry.since -> add("producer $key changed its level")
      entry.wire.any { (p, level) -> now.wire[p] != level } -> add("producer $key stopped sending a parameter, or changed when it started")
      else -> addAll(defaultProblems("producer $key", entry.defaults, now.defaults, now.changedDefaults) { it in entry.wire })
    }
  }
  for ((key, entry) in old.scopes) {
    val now = new.scopes[key]
    when {
      now == null -> add("scope member $key was removed (retire it with a reserved tag instead)")
      now.tag != entry.tag -> add("scope member $key changed its tag")
      now.since != entry.since -> add("scope member $key changed its level")
      entry.wire.any { (p, level) -> now.wire[p] != level } -> add("scope member $key stopped sending a parameter, or changed when it started")
      else -> addAll(defaultProblems("scope member $key", entry.defaults, now.defaults, now.changedDefaults) { it in entry.wire })
    }
  }
  addAll(checkFormsAppendOnly(old, new))
  if (new.nextTag < old.nextTag) add("the next-tag counter went backwards")
  if (new.level < old.level) add("the level went backwards")
}
