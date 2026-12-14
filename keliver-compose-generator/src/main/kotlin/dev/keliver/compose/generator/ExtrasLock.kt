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

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.Serializable
import org.w3c.dom.Element

/**
 * MS4-23 (design §33.2): the lock of core's hand-written extras (tags from 500 in core's schema), whose level is the
 * `extras` key of a bundle's `keliver.compose`. Core's run keeps it ([updateExtrasLock]) from the schema's
 * `keliver-api.xml`, which Redwood's API check holds equal to `Extras.kt`: nobody edits it by hand.
 *
 * [widgets] and [modifiers] are keyed by tag. A new extra, or a new member of one, moves [level] by one and records the
 * new level as its `since`; a removed extra or member, or a changed member type, is refused (it changes the wire bundles
 * carry). Append-only before and after the freeze; a pre-freeze reset deletes the lock (a fresh one is level 1).
 */
@Serializable
data class ExtrasLock(
  val group: String = GROUP,
  val key: String = ComposeApiEmit.EXTRAS_KEY,
  val level: Int,
  val widgets: Map<String, ExtraEntry> = emptyMap(),
  val modifiers: Map<String, ExtraEntry> = emptyMap(),
) {
  companion object {
    const val GROUP = "core-extras"

    /** The first tag of an extra in a group's schema (§14); the generated tags are below it. */
    const val FIRST_TAG = 500
  }
}

/**
 * One extra: its schema class's simple [name], the level it was added at, and its members. A widget's members are keyed
 * `property:<tag>`, `event:<tag>` and `children:<tag>` (the wire names them by tag); a modifier's `property:<name>` (its
 * JSON names them by name).
 */
@Serializable
data class ExtraEntry(val name: String, val since: Int, val members: Map<String, ExtraMember>)

/** A member's source [name], its [type] as `keliver-api.xml` gives it (an event's `(params)`, with `?` when nullable; none for children), and its level. */
@Serializable
data class ExtraMember(val name: String, val type: String, val since: Int)

/** An extra as the schema's API file declares it, before levels. */
class ApiExtra(val name: String, val members: Map<String, Pair<String, String>>)

/** The extras (tag [ExtrasLock.FIRST_TAG] and above) of a schema API file, widgets and modifiers by tag. */
class ApiExtras(val widgets: Map<Int, ApiExtra>, val modifiers: Map<Int, ApiExtra>)

/** Reads the extras of a Redwood schema API file (`keliver-api.xml`). */
fun readApiExtras(apiXml: File): ApiExtras {
  val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(apiXml)
  fun children(e: Element): List<Element> =
    (0 until e.childNodes.length).map { e.childNodes.item(it) }.filterIsInstance<Element>()
  val widgets = sortedMapOf<Int, ApiExtra>()
  val modifiers = sortedMapOf<Int, ApiExtra>()
  for (e in children(doc.documentElement)) {
    val tag = e.getAttribute("tag").toIntOrNull() ?: continue
    if (tag < ExtrasLock.FIRST_TAG) continue
    val name = e.getAttribute("type").substringAfterLast('.')
    when (e.tagName) {
      "widget" -> widgets[tag] = ApiExtra(
        name,
        children(e).associate { m ->
          val type = when (m.tagName) {
            "property" -> m.getAttribute("type")
            "event" -> "(${m.getAttribute("params")})" + if (m.getAttribute("nullable") == "true") "?" else ""
            "children" -> ""
            else -> error("$apiXml: widget $tag has an unknown member <${m.tagName}>")
          }
          "${m.tagName}:${m.getAttribute("tag")}" to (m.getAttribute("name") to type)
        },
      )
      "modifier" -> modifiers[tag] = ApiExtra(
        name,
        children(e).associate { m ->
          require(m.tagName == "property") { "$apiXml: modifier $tag has an unknown member <${m.tagName}>" }
          "property:${m.getAttribute("name")}" to (m.getAttribute("name") to m.getAttribute("type"))
        },
      )
    }
  }
  return ApiExtras(widgets, modifiers)
}

/** Members in a stable order: properties, events, children; by tag (a widget's) or name (a modifier's). */
private val memberOrder = compareBy<String>(
  { listOf("property", "event", "children").indexOf(it.substringBefore(':')) },
  { it.substringAfter(':').toIntOrNull() ?: Int.MAX_VALUE },
  { it.substringAfter(':') },
)

/**
 * The extras lock after [api] (the schema's extras now), from [old] (null: no lock yet, so a fresh one at level 1), and
 * the problems: [names] (`core.json`'s `extras` and `extraModifiers`, without the `Extra` prefix) must name exactly the
 * API file's extras, and the change must be an append ([checkExtrasAppendOnly]).
 */
fun updateExtrasLock(old: ExtrasLock?, api: ApiExtras, widgetNames: List<String>, modifierNames: List<String>): Pair<ExtrasLock, List<String>> {
  val problems = mutableListOf<String>()
  fun names(kind: String, configKey: String, listed: List<String>, found: Map<Int, ApiExtra>) {
    val want = listed.map { "Extra$it" }.toSet()
    val have = found.values.map { it.name }.toSet()
    for (n in (want - have).sorted()) {
      problems += "core.json's $configKey lists ${n.removePrefix("Extra")}, but keliver-api.xml has no $kind $n with a tag of " +
        "${ExtrasLock.FIRST_TAG} or more: run :keliver-compose-core-schema:redwoodApiGenerate first, then generate again"
    }
    for (n in (have - want).sorted()) {
      problems += "keliver-api.xml has the extra $kind $n, which core.json's $configKey does not list"
    }
  }
  names("widget", "extras", widgetNames, api.widgets)
  names("modifier", "extraModifiers", modifierNames, api.modifiers)

  val base = old?.level ?: 0
  var grew = false
  fun entries(oldEntries: Map<String, ExtraEntry>, found: Map<Int, ApiExtra>): Map<String, ExtraEntry> =
    found.entries.associate { (tag, extra) ->
      val before = oldEntries["$tag"]
      if (before == null) grew = true
      val members = extra.members.keys.sortedWith(memberOrder).associateWith { k ->
        val (name, type) = extra.members.getValue(k)
        val was = before?.members?.get(k)
        if (was == null && before != null) grew = true
        ExtraMember(name, type, was?.since ?: -1)
      }
      "$tag" to ExtraEntry(extra.name, before?.since ?: -1, members)
    }
  val widgets = entries(old?.widgets.orEmpty(), api.widgets)
  val modifiers = entries(old?.modifiers.orEmpty(), api.modifiers)
  val level = when {
    old == null -> 1
    grew -> base + 1
    else -> base
  }
  fun stamp(m: Map<String, ExtraEntry>) = m.mapValues { (_, e) ->
    e.copy(
      since = if (e.since < 0) level else e.since,
      members = e.members.mapValues { (_, mem) -> if (mem.since < 0) mem.copy(since = level) else mem },
    )
  }
  val new = ExtrasLock(level = level, widgets = stamp(widgets), modifiers = stamp(modifiers))
  if (old != null) problems += checkExtrasAppendOnly(old, new)
  return new to problems
}

/**
 * Why [new] is not [old] with appends (empty when it is): a removed extra or member, a changed member type or `since`,
 * a changed extra `since`, or a lower level. A rename (same tag, or a widget member's same tag) is allowed: the wire
 * names them by tag, except a modifier's members, whose rename is a removal.
 */
fun checkExtrasAppendOnly(old: ExtrasLock, new: ExtrasLock): List<String> = buildList {
  if (new.level < old.level) add("the extras lock's level went from ${old.level} to ${new.level}")
  fun compare(kind: String, before: Map<String, ExtraEntry>, after: Map<String, ExtraEntry>) {
    for ((tag, e) in before) {
      val now = after[tag]
      if (now == null) {
        add("extra $kind $tag (${e.name}) was removed (an extra's tag stays for ever: add a new one instead)")
        continue
      }
      if (now.since != e.since) add("extra $kind $tag (${e.name}) changed its since from ${e.since} to ${now.since}")
      for ((k, m) in e.members) {
        val mNow = now.members[k]
        when {
          mNow == null -> add("extra $kind $tag (${e.name}) lost its member $k (${m.name}): add a new member instead")
          mNow.type != m.type -> add("extra $kind $tag (${e.name}) changed member $k (${m.name}) from ${m.type} to ${mNow.type}: add a new member instead")
          mNow.since != m.since -> add("extra $kind $tag (${e.name}) member $k changed its since from ${m.since} to ${mNow.since}")
        }
      }
    }
  }
  compare("widget", old.widgets, new.widgets)
  compare("modifier", old.modifiers, new.modifiers)
}
