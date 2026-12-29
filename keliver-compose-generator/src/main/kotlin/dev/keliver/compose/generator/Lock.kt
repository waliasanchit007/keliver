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
import kotlinx.serialization.json.Json

/**
 * The append-only lock (docs/COMPOSE_GENERATOR_DESIGN.md §3). A key (a declaration's canonical
 * signature) never changes its tag or class name, a parameter never changes its tag, and the
 * group's [level] grows by one whenever a generation appends anything.
 */
@Serializable
data class Lock(
  val group: String,
  val level: Int = 0,
  val nextWidgetTag: Int = 1,
  val nextModifierTag: Int = 1,
  val widgets: Map<String, LockEntry> = emptyMap(),
  val modifiers: Map<String, LockEntry> = emptyMap(),
  val nextFactoryTag: Int = 1,
  /** `*Defaults` factories (`ButtonDefaults.buttonColors(…)`): a call record carries the tag. */
  val factories: Map<String, LockEntry> = emptyMap(),
  /** MS4-43 (G2): the next remote-object class tag. Written only once a group has a remote object. */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val nextRemoteTag: Int = 1,
  /**
   * Remote objects (host-owned state classes, MS4-43): the key is the class's name, the entry's tag
   * the class's tag (`RemoteObjectWire.type`), and [LockEntry.params] and [LockEntry.wire] are its
   * members by canonical signature (a field by its name, a command by `name(p:Type,…)`): each
   * member's tag, and the level it started crossing at. A member that cannot cross has no entry.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val remotes: Map<String, LockEntry> = emptyMap(),
  /**
   * SIZE_OPTIONS step 3: entries this lock gave to another group before the freeze. The key is
   * `<kind> <lock key>` (kind `widget`, `modifier`, `factory` or `remote object`), the value the group
   * that now owns the declaration. The entry itself is gone from this lock (its tags stay reserved by the
   * next-tag counters); [checkAppendOnly] accepts that removal only because it is recorded here, only
   * while [frozen] is false, and a record is never dropped or changed. Written only when there is one.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val moved: Map<String, String> = emptyMap(),
  /**
   * The lock is frozen (Q2: set by hand in the release step that tags `v0.5.0`, in every product lock). A
   * frozen lock refuses every removal, move included, and never unfreezes. Written only when true.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val frozen: Boolean = false,
)

@Serializable
data class LockEntry(
  val tag: Int,
  /** The generated schema class (`GenText1`). */
  val name: String,
  /**
   * Parameter name → property or children tag: Compose's parameters by position at first
   * generation, then synthetic ones (`content.before` for a lazy list's window) appended with the
   * next free tag.
   */
  val params: Map<String, Int> = emptyMap(),
  /** The level at which this entry was appended. */
  val since: Int,
  /**
   * The parameters that travel (a dropped parameter has a tag but no wire property), each with the
   * level it started travelling at: a parameter that becomes supported later (its type gained a
   * codec) is appended here at the new level, so a host built before it knows not to expect it.
   * Null in a lock written before Gate B; filled at the entry's own level on the next generation.
   */
  val wire: Map<String, Int>? = null,
  /**
   * Gate B-e: the entry's Float, Dp and Color parameters accept animated references (the config's
   * `animated` list), so its stub may send an `ExtraAnimated` element and its renderer wraps them.
   * Written only when true. Not a wire change (a host that predates it ignores `ExtraAnimated` and
   * renders the target), so it does not raise the level; but once set it may not be dropped.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val animated: Boolean = false,
  /**
   * A remote object's (MS4-43) wire types: each field's type, each command's result type, each setter's
   * value type, and each argument of the host factory (`@init.<name>`), as the generator reads them from
   * Compose. A Compose upgrade that changes one changes the wire, so it fails [checkAppendOnly].
   * Empty (and not written) for widgets, modifiers and factories.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val types: Map<String, String> = emptyMap(),
  /**
   * The default of each property a bundle can leave out (DefaultsLock.kt): the host uses its own for it, so another value, or none,
   * is another meaning of the same bundle, and [checkAppendOnly] refuses it. A remote object's: those of the factory arguments
   * (`@init.<name>`) that joined it later, the only ones a bundle may lack; of a hand-written factory (`handWrittenFactories`: the
   * date pickers' states), which leaves out what is Compose's default, every argument's. Recorded without raising the level; null in a lock
   * written before, and in an app's own components lock (the app owns both sides, and a changed default is an ordinary edit there).
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val defaults: Map<String, String>? = null,
  /** Those of [defaults] that were changed on purpose after they were recorded (the config's `changedDefaults`), with the reason. */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val changedDefaults: Map<String, ChangedDefault>? = null,
  /**
   * An app component's drawing layers (`@KeliverAppComponent(drawingLayers = n)`), which a released host weighs its tree by: a
   * count may go down, never up ([checkAppendOnly]), or a bundle that ran would be refused after an update of the app. Null for
   * Keliver's own groups (their counts are pinned by keliver-compose-core-composeui's `HostLimitsAreNeverLoweredTest`) and in a
   * lock written before; recorded on the next generation without raising the level.
   */
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val drawingLayers: Int? = null,
)

val lockJson = Json {
  prettyPrint = true
  prettyPrintIndent = "  "
  encodeDefaults = true
}

/** The tag reserved on every generated widget for the modifier-event channel (§8). */
const val MODIFIER_EVENT_TAG = 1000

/** The tag reserved on every generated WINDOW for back inside it (U86): an event, sent while a `BackHandler` in its content is enabled. */
const val WINDOW_BACK_TAG = 1001

/** The synthetic property that numbers a model's requests (`model.request`, §50): null, its default, when nobody asked for the states. */
const val REQUEST_SUFFIX = ".request"

/** What an app's own `VisualTransformation` gave (`visualTransformation.result`, §59): null, its default, for Compose's own ones. */
const val RESULT_SUFFIX = ".result"

class LockBuilder(
  private val old: Lock,
  /**
   * The lock of the group that owns `keliver-compose-values` (MS4-01: the product's `core`), when
   * this group does not. The values module's `*Defaults` stubs send that lock's factory tags, so a
   * group generated beside the owner (the prototype) reads its factory tags from there and appends
   * none of its own; its own lock's factories are kept as they are.
   */
  private val factoryOwner: Lock? = null,
  /** The config's `sameDefaults`: `<entry name>#<parameter>` to the text that is the recorded default written differently. */
  sameDefaults: Map<String, String> = emptyMap(),
  /** False for a group whose defaults are not recorded ([LockEntry.defaults]). */
  private val recordsDefaults: Boolean = true,
  /** The config's `changedDefaults`: `<entry name>#<parameter>` to a default that is another value on purpose. */
  changedDefaults: Map<String, ChangedDefault> = emptyMap(),
) {
  private val defaultsRecord = DefaultsRecord(sameDefaults, changedDefaults)

  /** The `sameDefaults` and `changedDefaults` entries this run did not need. */
  val defaultsProblems: List<String> get() = defaultsRecord.problems()

  /** This entry with the defaults [now], joined with those it has. */
  private fun LockEntry.recording(now: Map<String, String>): LockEntry {
    val merged = defaultsRecord.merge(name, defaults, now)
    return copy(defaults = merged, changedDefaults = defaultsRecord.changes(name, defaults, changedDefaults, merged))
  }

  /** Records the [defaults] of the entry at [key], which is in [map]. */
  private fun record(map: MutableMap<String, LockEntry>, key: String, defaults: Map<String, String>): LockEntry {
    val entry = map.getValue(key)
    if (!recordsDefaults) return entry
    return entry.recording(defaults).also { map[key] = it }
  }

  /** Records what a bundle can leave out of the widget or modifier [plan] ([wireDefaults]), whose entry this builder made. */
  fun record(plan: Plan.Generated): LockEntry =
    record(if (plan.decl.kind == DeclKind.WIDGET) widgets else modifiers, plan.decl.key, wireDefaults(plan))

  private val widgets = old.widgets.toMutableMap()
  private val modifiers = old.modifiers.toMutableMap()
  private val factories = old.factories.toMutableMap()
  private var nextWidgetTag = old.nextWidgetTag
  private var nextModifierTag = old.nextModifierTag
  private var nextFactoryTag = old.nextFactoryTag

  /** A `*Defaults` factory overload's entry (tag 0 is the explicit-null marker, so tags start at 1). */
  fun factory(decl: DeclInfo, wire: List<String>, defaults: Map<String, String> = emptyMap()): LockEntry {
    if (factoryOwner != null) {
      val owned = factoryOwner.factories[decl.key]
        ?: error(
          "${decl.key}: not in the ${factoryOwner.group} lock, which owns the factory tags; list the widget in " +
            "its `factoriesOf` and generate group ${factoryOwner.group} first (design §29)",
        )
      require(owned.wire == null || owned.wire.keys == wire.toSet()) {
        "${decl.key}: the ${factoryOwner.group} lock sends ${owned.wire?.keys}, this group would send $wire"
      }
      return owned
    }
    factories[decl.key]?.let { existing ->
      val oldWire = existing.wire ?: wire.associateWith { existing.since }
      val newWire = wire.filter { it !in oldWire }
      if (newWire.isNotEmpty()) appended = true
      factories[decl.key] = existing.copy(wire = oldWire + newWire.associateWith { newLevel })
      return record(factories, decl.key, defaults)
    }
    appended = true
    val base = "${decl.owner}.${decl.name}"
    val name = base + (factories.values.count { it.name.trimEnd { c -> c.isDigit() } == base } + 1)
    val params = decl.params.withIndex().associate { (i, p) -> p.name to i + 1 }
    factories[decl.key] = LockEntry(nextFactoryTag++, name, params, since = newLevel, wire = wire.associateWith { newLevel })
    return record(factories, decl.key, defaults)
  }
  private val remotes = old.remotes.toMutableMap()
  private var nextRemoteTag = old.nextRemoteTag

  /**
   * The entry of remote object [fq] with [members] (canonical signatures) that cross: the existing
   * one with any new member appended at the next free tag, or a new one. [defaults] are those of the factory's arguments, by
   * their key in [types]: every bundle sends every argument it knows, so only one an existing entry gains is recorded. A bundle that
   * [leavesOut] the arguments that are Compose's default (a hand-written factory's) has them all recorded.
   */
  fun remote(
    fq: String,
    members: List<String>,
    types: Map<String, String>,
    defaults: Map<String, String> = emptyMap(),
    leavesOut: Boolean = false,
  ): LockEntry {
    val existing = remotes[fq]
    if (existing == null) {
      appended = true
      val params = members.withIndex().associate { (i, m) -> m to i + 1 }
      return LockEntry(nextRemoteTag++, fq.substringAfterLast('.'), params, since = newLevel, wire = members.associateWith { newLevel }, types = types)
        .let { if (leavesOut) it.recording(defaults) else it }
        .also { remotes[fq] = it }
    }
    val fresh = members.filter { it !in existing.params }
    var next = (existing.params.values.maxOrNull() ?: 0) + 1
    val params = existing.params + fresh.associateWith { next++ }
    val oldWire = existing.wire.orEmpty()
    // The wire is what crosses now, not what ever did: a member that stopped crossing leaves it, and so fails
    // checkAppendOnly (its tag stays reserved in params). Likewise the types: a changed or dropped one fails.
    val wire = members.associateWith { oldWire[it] ?: newLevel }
    val recorded = defaults.filterKeys { leavesOut || it !in existing.types || it in existing.defaults.orEmpty() }
    val updated = existing.copy(params = params, wire = wire, types = types)
      .let { if (recorded.isEmpty()) it.copy(defaults = null) else it.recording(recorded) }
    if (updated == existing) return existing
    if (members.any { it !in oldWire } || types.keys.any { it !in existing.types }) appended = true
    return updated.also { remotes[fq] = it }
  }

  private val moved = old.moved.toMutableMap()

  /**
   * Gives the entry of [kind] `[key]` to group [to] (config `moved`): drops it from this lock and records
   * where it went. Refused when the lock is frozen, and for a target that is this group. A record that
   * is already there is kept as it is, so the move is idempotent.
   */
  fun move(kind: String, key: String, to: String) {
    require(to != old.group) { "$kind $key: cannot move to its own group ${old.group}" }
    val recorded = moved["$kind $key"]
    if (recorded != null) {
      require(recorded == to) { "$kind $key was already moved to $recorded; a record is never changed (not to $to)" }
    } else {
      val present = when (kind) {
        "widget" -> key in widgets
        "modifier" -> key in modifiers
        "factory" -> key in factories
        "remote object" -> key in remotes
        else -> error("unknown kind $kind")
      }
      // A typo would become a permanent record (a record is never dropped): only an entry this lock has can move.
      require(present) { "$kind $key: not in the ${old.group} lock, so there is nothing to move (a typo in `moved`?)" }
      require(!old.frozen) { "$kind $key: the ${old.group} lock is frozen (v0.5.0); a declaration is no longer moved out of a group (a bundle may already carry its tag)" }
      moved["$kind $key"] = to
      appended = true
    }
    when (kind) {
      "widget" -> widgets.remove(key)
      "modifier" -> modifiers.remove(key)
      "factory" -> factories.remove(key)
      "remote object" -> remotes.remove(key)
      else -> error("unknown kind $kind")
    }
  }

  private var appended = false
  private val newLevel = old.level + 1

  /** The synthetic counters existing entries gained in this run (see [entry]); the generator refuses them. */
  val lateSynthetic = mutableListOf<String>()

  /**
   * The entry for [decl] with [wire] travelling parameters and [synthetic] extra tagged ones: the
   * existing entry (appending any synthetic parameter or newly travelling one), or a new one.
   */
  fun widget(
    decl: DeclInfo,
    wire: List<String> = decl.params.map { it.name },
    synthetic: List<String> = emptyList(),
    animated: Boolean = false,
  ): LockEntry = entry(decl, widgets, isWidget = true, wire, synthetic).withAnimated(decl, widgets, animated)

  fun modifier(decl: DeclInfo, wire: List<String> = decl.params.map { it.name }, animated: Boolean = false): LockEntry =
    entry(decl, modifiers, isWidget = false, wire, emptyList()).withAnimated(decl, modifiers, animated)

  /** Records `animated` (never clears it: checkAppendOnly refuses a dropped one). */
  private fun LockEntry.withAnimated(decl: DeclInfo, map: MutableMap<String, LockEntry>, animated: Boolean): LockEntry =
    if (!animated || this.animated) this else copy(animated = true).also { map[decl.key] = it }

  /** The entry a declaration already has, without appending one. */
  fun existing(decl: DeclInfo): LockEntry? = (if (decl.kind == DeclKind.WIDGET) widgets else modifiers)[decl.key]

  private fun entry(decl: DeclInfo, map: MutableMap<String, LockEntry>, isWidget: Boolean, wire: List<String>, synthetic: List<String>): LockEntry {
    map[decl.key]?.let { existing ->
      // A parameter the entry has not seen (never happens for a fixed signature, kept for safety).
      val missing = decl.params.map { it.name }.filter { it !in existing.params }
      if (missing.isNotEmpty()) error("${decl.spec}: the lock entry ${existing.name} lacks $missing; a changed signature is a new key")
      var next = (existing.params.values.maxOrNull() ?: 0) + 1
      val newSynthetic = synthetic.filter { it !in existing.params }
      // A synthetic counter (`content.before`, `value.answered`, a report or event) an existing entry gains later: an older bundle
      // never sends it, and the schema declares it without a default (U67, the synthetic half). Refused here.
      // Allowed: those the schema gives a default, `null` ([REQUEST_SUFFIX], [RESULT_SUFFIX]), and a list's report event (`content.scroll`,
      // §45.9): an event is a nullable lambda the host sets only when the bundle sends it, so an older bundle leaves it null and the
      // host reports nothing.
      // §56: so are a list's sticky items and a grid's spans (texts whose default "" is none) and a grid's line report (an event).
      // MS4-08 (§5.1): so is a three-state slot flag: it is nullable, and null, which is what "never sent" reads as, means the screen
      // left the slot out. Not where the entry's bundles said it with the two-state flag, though: see [changedSlotFlags].
      val refusedSynthetic = newSynthetic.filterNot {
        it.endsWith(REQUEST_SUFFIX) || it.endsWith(RESULT_SUFFIX) || it in LATE_SYNTHETIC || it.endsWith(Classified.PASSED_SUFFIX)
      }
      if (refusedSynthetic.isNotEmpty()) {
        lateSynthetic += "${if (isWidget) "widget" else "modifier"} ${decl.key} (${existing.name}) synthetic ${refusedSynthetic.joinToString()}: a bookkeeping counter an existing entry gains later is one an older bundle never sends; the host's property has no default for it (a new overload is a new key)"
      }
      val changed = changedSlotFlags(decl, existing, synthetic)
      if (changed.isNotEmpty()) {
        lateSynthetic += "widget ${decl.key} (${existing.name}) slot ${changed.joinToString()}: an older bundle says whether it has the slot with the entry's other flag (`.present` or `.passed`), which this host would no longer read: it would draw Compose's default, or nothing, in place of the bundle's own slot. Keep the flag the entry has"
      }
      val params = existing.params + newSynthetic.associateWith { next++ }
      // A lock from before wire tracking: the entry's current wire shape is the one it was created with.
      val oldWire = existing.wire ?: wire.associateWith { existing.since }
      val newWire = (wire + synthetic).filter { it !in oldWire }
      if (newSynthetic.isNotEmpty() || newWire.isNotEmpty()) appended = true
      val updated = existing.copy(params = params, wire = oldWire + newWire.associateWith { newLevel })
      map[decl.key] = updated
      return updated
    }
    appended = true
    val base = (decl.owner ?: decl.objectOwner ?: decl.widgetReceiver?.simpleName ?: "") + decl.name.replaceFirstChar { it.uppercase() }
    val siblings = (widgets.values + modifiers.values).count { it.name.removePrefix("Gen").trimEnd { c -> c.isDigit() } == base }
    val name = "Gen$base${siblings + 1}"
    val params = decl.params.withIndex().associate { (i, p) -> p.name to i + 1 } +
      synthetic.withIndex().associate { (i, s) -> s to decl.params.size + i + 1 }
    val tag = if (isWidget) nextWidgetTag++ else nextModifierTag++
    return LockEntry(tag, name, params, since = newLevel, wire = (wire + synthetic).associateWith { newLevel })
      .also { map[decl.key] = it }
  }

  /** Fills a hidden entry's wire shape (from before wire tracking) without appending. */
  fun keep(decl: DeclInfo, wire: List<String>): LockEntry {
    val map = if (decl.kind == DeclKind.WIDGET) widgets else modifiers
    val existing = map.getValue(decl.key)
    if (existing.wire != null) return existing
    return existing.copy(wire = wire.associateWith { existing.since }).also { map[decl.key] = it }
  }

  fun build(): Lock = Lock(
    group = old.group,
    level = if (appended) newLevel else old.level,
    nextWidgetTag = nextWidgetTag,
    nextModifierTag = nextModifierTag,
    widgets = widgets.toSortedMap(),
    modifiers = modifiers.toSortedMap(),
    nextFactoryTag = nextFactoryTag,
    factories = factories.toSortedMap(),
    nextRemoteTag = nextRemoteTag,
    remotes = remotes.toSortedMap(),
    moved = moved.toSortedMap(),
    frozen = old.frozen,
  )
}

/**
 * MS4-08 (design §5.1): the slots of [existing] that would change the flag that says whether a screen has them: `<slot>.present` (two
 * states) to `<slot>.passed` (three, where only the host knows the slot's default), or back. A bundle built before the change sends the
 * other flag, so the slot of its own would be taken for one it left out. Refused, except where no released stub had the slot
 * ([SLOT_NEVER_SENT]): then no bundle ever sent the old flag as true.
 */
private fun changedSlotFlags(decl: DeclInfo, existing: LockEntry, synthetic: List<String>): List<String> = synthetic.mapNotNull { flag ->
  val slot = flag.substringBeforeLast('.')
  when {
    flag.endsWith(Classified.PASSED_SUFFIX) && flag !in existing.params ->
      slot.takeIf { "$slot.present" in existing.params && "${decl.pkg}.${decl.name}#$slot" !in SLOT_NEVER_SENT }
    flag.endsWith(".present") -> slot.takeIf { slot + Classified.PASSED_SUFFIX in existing.params }
    else -> null
  }
}

/** Slots whose two-state flag is in a lock although no stub had them: they were dropped, "a default only the host knows", until MS4-08. */
private val SLOT_NEVER_SENT: Set<String> = setOf("DatePicker", "DateRangePicker")
  .flatMap { listOf("androidx.compose.material3.$it#title", "androidx.compose.material3.$it#headline") }.toSet()

/** Appends only: every old key keeps its tag, name and parameter tags. */
fun checkAppendOnly(old: Lock, new: Lock): List<String> = buildList {
  val kinds = listOf(
    Triple("widget", old.widgets, new.widgets),
    Triple("modifier", old.modifiers, new.modifiers),
    Triple("factory", old.factories, new.factories),
    Triple("remote object", old.remotes, new.remotes),
  )
  // A move out of the group (SIZE_OPTIONS step 3) is the one removal accepted: recorded in the new lock's `moved`,
  // and only while the old lock is not frozen. A frozen lock accepts no removal and no new record.
  for ((k, to) in old.moved) if (new.moved[k] != to) add("the record that $k moved to $to was dropped or changed")
  if (old.frozen && !new.frozen) add("the lock was unfrozen")
  if (old.frozen) for ((k, to) in new.moved) if (old.moved[k] != to) add("$k cannot move to $to: the lock is frozen")
  // A key recorded as moved never comes back as a new entry (a re-added declaration would get a fresh tag, and two groups would declare it).
  for ((kind, o, n) in kinds) {
    for (key in n.keys) {
      val to = new.moved["$kind $key"]
      if (to != null && key !in o) add("$kind $key is recorded as moved to $to and cannot be added to this lock again")
    }
  }
  for ((kind, o, n) in kinds) {
    for ((key, entry) in o) {
      val now = n[key]
      val movedTo = new.moved["$kind $key"]
      when {
        now == null && movedTo != null && !old.frozen -> Unit
        now != null && movedTo != null -> add("$kind $key is recorded as moved to $movedTo but is still in this lock")
        now == null -> add("$kind $key was removed (retire it with reserved tags instead)")
        now.tag != entry.tag || now.name != entry.name -> add("$kind $key changed its tag or name")
        entry.params.any { (p, t) -> now.params[p] != t } -> add("$kind $key changed a parameter tag")
        entry.wire.orEmpty().any { (p, level) -> now.wire?.get(p) != level } -> add("$kind $key stopped sending a parameter, or changed when it started")
        now.since != entry.since -> add("$kind $key changed its level")
        entry.animated && !now.animated -> add("$kind $key stopped accepting animated references")
        entry.drawingLayers != null && (now.drawingLayers ?: Int.MAX_VALUE) > entry.drawingLayers -> add(
          "$kind $key (${entry.name}) raised its drawing layers from ${entry.drawingLayers} to ${now.drawingLayers}: a released host " +
            "weighs its tree by them, so a bundle that draws now would be refused after the update. Keep the count (or lower it); " +
            "a component that nests more layers is a new component, with a new name. If it was never released, put the lock back as " +
            "it was before it and generate again",
        )
        entry.types.any { (k, t) -> now.types[k] != t } -> add("$kind $key changed the type of a member or of a factory argument, or dropped one (the wire changed: a new key, or the old guests stay on the old shape)")
        // A remote object's defaults are its factory arguments', which its `types` name: one that joins with its default is an append.
        else -> addAll(
          defaultProblems("$kind $key (${entry.name})", entry.defaults, now.defaults, now.changedDefaults) {
            it in if (kind == "remote object") entry.types else entry.wire.orEmpty()
          },
        )
      }
    }
  }
  if (new.nextWidgetTag < old.nextWidgetTag || new.nextModifierTag < old.nextModifierTag || new.nextFactoryTag < old.nextFactoryTag || new.nextRemoteTag < old.nextRemoteTag) {
    add("a next-tag counter went backwards")
  }
  if (new.level < old.level) add("the level went backwards")
}
