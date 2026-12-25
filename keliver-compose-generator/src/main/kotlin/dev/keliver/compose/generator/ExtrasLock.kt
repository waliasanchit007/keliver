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
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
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
  /**
   * U68: the JSON shape of each member whose string carries JSON, as the schema source's `@jsonShape` line says it, keyed
   * `<widget|modifier>:<tag>:<member key>`. The member's type (a string) cannot show a change of the shape, so the shape is
   * locked as text: a change is refused (the wire a bundle carries changed): add a new member instead.
   */
  val jsonShapes: Map<String, String> = emptyMap(),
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

/**
 * A member's source [name], its [type] as `keliver-api.xml` gives it (an event's `(params)`, with `?` when nullable; none for children),
 * its level, and whether its constructor parameter has a [default] in the schema SOURCE (U67: `keliver-api.xml` carries no defaults).
 * A new property of an existing extra must have one: a bundle built before it omits the field, and a newer host fails decoding it.
 *
 * [value] is the default's text (DefaultsLock.kt), of a modifier's member: its serializer leaves out a value that equals the
 * default, so another one is another meaning of the same bundle. A widget sends every property whatever its default is.
 */
@Serializable
data class ExtraMember(
  val name: String,
  val type: String,
  val since: Int,
  val default: Boolean = false,
  @OptIn(ExperimentalSerializationApi::class)
  @EncodeDefault(EncodeDefault.Mode.NEVER)
  val value: String? = null,
)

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

/**
 * U67: the default of each constructor parameter of the extras in schema source text (null: none), by class simple name then parameter
 * name. Reads `@Widget(tag)` / `@Modifier(tag)` data classes with a tag of [ExtrasLock.FIRST_TAG] or more: comments and string literals
 * are skipped, and a parameter has a default when an `=` follows its type at the top level of the parameter.
 */
fun parseExtraDefaults(source: String): Map<String, Map<String, String?>> {
  val text = stripComments(source)
  val result = linkedMapOf<String, Map<String, String?>>()
  val header = Regex("""@(?:Widget|Modifier)\((\d+)\)\s*(?:public\s+)?data\s+class\s+(\w+)\s*\(""")
  for (m in header.findAll(text)) {
    if (m.groupValues[1].toInt() < ExtrasLock.FIRST_TAG) continue
    val params = mutableMapOf<String, String?>()
    for (r in splitTopLevel(text, m.range.last + 1)) {
      val p = text.substring(r)
      val name = Regex("""\bval\s+(\w+)\s*:""").find(p)?.groupValues?.get(1) ?: continue
      params[name] = afterTopLevelEquals(p.substring(p.indexOf(':', p.indexOf("val $name")) + 1))
    }
    result[m.groupValues[2]] = params
  }
  return result
}

/**
 * U68: the JSON shape a member of an extra declares, by class simple name then parameter name. A member whose string carries JSON
 * (511's `actions`, 505's `transition`) says its shape in a comment above its parameter: `@jsonShape <one line>`. The lock records
 * it, so a change of the line, which is a change of the wire the string carries, is refused unless it comes with a new member.
 */
fun parseExtraShapes(source: String): Map<String, Map<String, String>> {
  val text = stripComments(source)
  val result = linkedMapOf<String, Map<String, String>>()
  val header = Regex("""@(?:Widget|Modifier)\((\d+)\)\s*(?:public\s+)?data\s+class\s+(\w+)\s*\(""")
  for (m in header.findAll(text)) {
    if (m.groupValues[1].toInt() < ExtrasLock.FIRST_TAG) continue
    val shapes = mutableMapOf<String, String>()
    for (r in splitTopLevel(text, m.range.last + 1)) {
      val name = Regex("""\bval\s+(\w+)\s*:""").find(text.substring(r))?.groupValues?.get(1) ?: continue
      // The comments are blanked in `text`, so the marker is read from the same range of the original.
      val marker = Regex("""@jsonShape[ \t]+([^\n]*?)[ \t]*(?:\*/)?[ \t]*(?:\n|$)""").find(source.substring(r))?.groupValues?.get(1)
      if (marker != null) shapes[name] = marker
    }
    if (shapes.isNotEmpty()) result[m.groupValues[2]] = shapes
  }
  return result
}

/** The extras' JSON shapes from every `*.kt` file under [dir]. */
fun readExtraShapes(dir: File): Map<String, Map<String, String>> {
  val all = linkedMapOf<String, Map<String, String>>()
  for (f in dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }) all += parseExtraShapes(f.readText())
  return all
}

/** The extras' defaults from every `*.kt` file under [dir] (core's schema sources). */
fun readExtraDefaults(dir: File): Map<String, Map<String, String?>> {
  val all = linkedMapOf<String, Map<String, String?>>()
  for (f in dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }) all += parseExtraDefaults(f.readText())
  return all
}

/** [source] with comments blanked (same length), leaving string literals alone. */
private fun stripComments(source: String): String {
  val out = StringBuilder(source)
  var i = 0
  while (i < source.length) {
    val c = source[i]
    when {
      source.startsWith("\"\"\"", i) -> {
        val end = source.indexOf("\"\"\"", i + 3).let { if (it < 0) source.length else it + 3 }
        i = end
      }
      c == '"' -> {
        i++
        while (i < source.length && source[i] != '"') i += if (source[i] == '\\') 2 else 1
        i++
      }
      c == '\'' -> {
        i++
        while (i < source.length && source[i] != '\'') i += if (source[i] == '\\') 2 else 1
        i++
      }
      source.startsWith("//", i) -> {
        while (i < source.length && source[i] != '\n') out[i++] = ' '
      }
      source.startsWith("/*", i) -> {
        val end = source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }
        while (i < end) {
          if (source[i] != '\n') out[i] = ' '
          i++
        }
      }
      else -> i++
    }
  }
  return out.toString()
}

/** The comma-separated parts of the parenthesised list that starts at [start] (just after its `(`), up to its `)`. */
private fun splitTopLevel(text: String, start: Int): List<IntRange> {
  val parts = mutableListOf<IntRange>()
  var depth = 0
  var from = start
  var i = start
  while (i < text.length) {
    val c = text[i]
    when {
      c == '"' -> {
        i++
        while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
      }
      c == '-' && text.getOrNull(i + 1) == '>' -> i++
      c == '(' || c == '[' || c == '{' || c == '<' -> depth++
      c == ')' && depth == 0 -> {
        parts += from until i
        return parts
      }
      c == ')' || c == ']' || c == '}' || c == '>' -> depth--
      c == ',' && depth == 0 -> {
        parts += from until i
        from = i + 1
      }
    }
    i++
  }
  error("an unterminated constructor parameter list")
}

/** What follows the first `=` of [typeAndDefault] (what follows a parameter's `:`) outside any bracket, string or `->`; null for none. */
private fun afterTopLevelEquals(typeAndDefault: String): String? {
  var depth = 0
  var i = 0
  while (i < typeAndDefault.length) {
    val c = typeAndDefault[i]
    when {
      c == '-' && typeAndDefault.getOrNull(i + 1) == '>' -> i++
      c == '(' || c == '[' || c == '{' || c == '<' -> depth++
      c == ')' || c == ']' || c == '}' || c == '>' -> depth--
      c == '=' && depth == 0 -> return typeAndDefault.substring(i + 1).trim()
    }
    i++
  }
  return null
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
fun updateExtrasLock(
  old: ExtrasLock?,
  api: ApiExtras,
  widgetNames: List<String>,
  modifierNames: List<String>,
  defaults: Map<String, Map<String, String?>>,
  shapes: Map<String, Map<String, String>> = emptyMap(),
): Pair<ExtrasLock, List<String>> {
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
  fun entries(kind: String, oldEntries: Map<String, ExtraEntry>, found: Map<Int, ApiExtra>): Map<String, ExtraEntry> =
    found.entries.associate { (tag, extra) ->
      val before = oldEntries["$tag"]
      if (before == null) grew = true
      val sourceDefaults = defaults[extra.name]
      if (sourceDefaults == null) problems += "extra $kind $tag (${extra.name}) was not found in core's schema sources (the extras lock reads defaults from them, not from keliver-api.xml)"
      val members = extra.members.keys.sortedWith(memberOrder).associateWith { k ->
        val (name, type) = extra.members.getValue(k)
        val was = before?.members?.get(k)
        if (was == null && before != null) grew = true
        val default = sourceDefaults?.get(name)
        val hasDefault = default != null
        if (sourceDefaults != null && name !in sourceDefaults && !k.startsWith("children:")) {
          problems += "extra $kind $tag (${extra.name}) member $k ($name) was not found in the class's constructor in core's schema sources"
        }
        // U67: a new property of an EXISTING extra needs a default (a new extra, and events and children, do not).
        if (was == null && before != null && k.startsWith("property:") && !hasDefault) {
          problems += "extra $kind $tag (${extra.name}) gained the member $k ($name) without a default: a bundle built before it omits the " +
            "field and a newer host fails to decode it (U67): give `$name` a default value, or add a new extra instead"
        }
        // The same rule from the lock alone, not from what this run adds: a member the lock says came AFTER its extra
        // (a later `since`) needs a default whatever branch added it, so a lock this branch already wrote cannot hide it (#497).
        if (was != null && before != null && was.since > before.since && k.startsWith("property:") && !hasDefault) {
          problems += "extra $kind $tag (${extra.name}) member $k ($name), added at level ${was.since} to an extra of level ${before.since}, " +
            "has no default: a bundle built before it omits the field and a newer host fails to decode it (U67)"
        }
        // The lock keeps its text where the source only writes the same default differently.
        val value = default?.takeIf { kind == "modifier" }?.let { now -> was?.value?.takeIf { sameDefault(it, now) } ?: now }
        ExtraMember(name, type, was?.since ?: -1, hasDefault, value)
      }
      "$tag" to ExtraEntry(extra.name, before?.since ?: -1, members)
    }
  val widgets = entries("widget", old?.widgets.orEmpty(), api.widgets)
  val modifiers = entries("modifier", old?.modifiers.orEmpty(), api.modifiers)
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
  // U68: the declared JSON shapes, by extra kind, tag and member key (a shape on a name the API file lacks is a mistake).
  val jsonShapes = sortedMapOf<String, String>()
  fun shapesOf(kind: String, found: Map<Int, ApiExtra>) {
    for ((tag, extra) in found) {
      val declared = shapes[extra.name].orEmpty()
      for ((k, v) in extra.members) if (v.first in declared) jsonShapes["$kind:$tag:$k"] = declared.getValue(v.first)
      for (name in declared.keys) {
        if (extra.members.values.none { it.first == name }) problems += "extra $kind $tag (${extra.name}) declares a @jsonShape on $name, which keliver-api.xml does not have as a member"
      }
    }
  }
  shapesOf("widget", api.widgets)
  shapesOf("modifier", api.modifiers)
  val new = ExtrasLock(level = level, widgets = stamp(widgets), modifiers = stamp(modifiers), jsonShapes = jsonShapes)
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
          // Losing a default makes a newer host fail on a bundle that omits the field (U67).
          m.default && !mNow.default -> add("extra $kind $tag (${e.name}) member $k (${m.name}) lost its default: add a new member instead")
          // A modifier's member that gains one is left out by newer bundles, and a released host fails on them.
          kind == "modifier" && !m.default && mNow.default ->
            add("extra $kind $tag (${e.name}) member $k (${m.name}) gained a default: newer bundles leave it out, and released hosts have none for it: add a new member instead")
          // DefaultsLock.kt: a bundle that leaves the member out means the default it was built with.
          m.value != null && mNow.value != null && !sameDefault(m.value, mNow.value) ->
            add("extra $kind $tag (${e.name}) changed the default of member $k (${m.name}) from `${m.value}` to `${mNow.value}`: a bundle that leaves it out now means another value on a host of the other version: add a new member instead")
        }
      }
    }
  }
  compare("widget", old.widgets, new.widgets)
  compare("modifier", old.modifiers, new.modifiers)
  // U68: a member's JSON shape is part of the wire its string carries; a changed or removed line is a changed wire.
  for ((key, was) in old.jsonShapes) {
    val now = new.jsonShapes[key]
    when {
      now == null -> add("extra $key lost its @jsonShape ($was): the shape is part of the wire: add a new member instead")
      now != was -> add("extra $key changed its JSON shape from $was to $now: add a new member (a new extras level) instead of changing what an older bundle or host reads")
    }
  }
}
