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

import java.math.BigDecimal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * Defaults in the locks. A guest leaves out a member that equals its default, and the host then uses the default it was
 * built with. So the default is part of the wire: another VALUE makes a released host do something else with a new bundle
 * (and a new host with an old one), with no tag, type or level that says so. Each lock records the default's text of every
 * member that can be left out, and refuses another one, a dropped one, and one a member gains after it was on the wire.
 *
 * What is recorded is the text the generator writes, not the value: a name whose value Compose changes
 * (`ButtonDefaults.shape`) keeps its text and is not noticed here.
 *
 * An equal value written differently: a difference of layout only is no change ([normalDefault]: spaces, comments, a trailing
 * comma, outer parentheses, `1f` for `1.0F`), and the lock keeps the text it has. Any other text is refused, because the
 * generator cannot tell whether it is equal. The config then says which it is:
 *
 * - `sameDefaults` accepts the new text as the same value; the lock keeps the old text.
 * - `defaultOverrides` keeps the old value.
 * - `changedDefaults` says that the value DOES change, with the reason ([ChangedDefault]): the lock takes the new text and keeps the
 *   reason beside it, so that nobody has to call another value the same one. The same bundle then draws the old value on a released
 *   host and the new one on a new host; the reason says why that is right.
 */

/** A default that was changed on purpose: its new [text] and the [reason]. In the config (`changedDefaults`) and, once taken, in the lock's entry. */
@Serializable
data class ChangedDefault(val text: String, val reason: String)

/** The config's `changedDefaults`: `{"<entry>#<parameter>": {"text": "<the new default>", "reason": "<why>"}}`. */
internal fun changedDefaultsOf(config: JsonObject): Map<String, ChangedDefault> =
  config["changedDefaults"]?.jsonObject?.mapValues { (key, it) ->
    fun part(name: String) = it.jsonObject[name]?.jsonPrimitive?.content?.trim()?.takeIf(String::isNotEmpty) ?: error("changedDefaults: $key has no `$name`")
    ChangedDefault(part("text"), part("reason"))
  }.orEmpty()

/** [guest]'s default as the locks record it, with the host's where that is another expression (`<guest>;host:<host>`, as `defaultOverrides` writes it). */
internal fun defaultRecord(guest: String, host: String?): String =
  if (host == null || normalDefault(guest.replace("dev.keliver.compose.", "androidx.compose.")) == normalDefault(host)) (host ?: guest).trim() else "${guest.trim()};host:${host.trim()}"

internal fun defaultRecord(p: ParamInfo): String? = p.defaultText?.let { defaultRecord(it, if (p.hostOmitsDefault) "omit" else p.hostDefaultText) }

/**
 * The default of each property of [p] a guest can leave out, by property name.
 *
 * A widget's: a default that is an expression (the stub sends null for it, the host fills in its own). One that is a literal is
 * always sent, so a host never needs it, unless the property joined the entry later: older bundles do not have it.
 *
 * A modifier's: what the schema declares as the property's default ([modifierProps]; Redwood's serializer leaves out an equal
 * value), and the expression the host uses where `…IsDefault` is set.
 */
internal fun wireDefaults(p: Plan.Generated): Map<String, String> = buildMap {
  val isWidget = p.decl.kind == DeclKind.WIDGET
  for (c in p.params) {
    if (c.kind != ParamKind.VALUE) continue
    val n = c.param.name
    val late = (p.entry.wire?.get(n) ?: p.entry.since) > p.entry.since
    val leftOut = c.defaultCase == DefaultCase.EXPRESSION ||
      (isWidget && late && c.defaultCase == DefaultCase.LITERAL && isLiteralDefault(c.param.defaultText.orEmpty()))
    if (leftOut) defaultRecord(c.param)?.let { put(n, it) }
  }
  if (!isWidget) for ((name, _, default) in modifierProps(p)) if (default != null) put(name, default)
}

/** Joins the defaults of this run with the lock's, and knows which `sameDefaults` and `changedDefaults` entries were needed. */
internal class DefaultsRecord(private val sameDefaults: Map<String, String>, private val changedDefaults: Map<String, ChangedDefault> = emptyMap()) {
  private val used = mutableSetOf<String>()
  private val usedChanges = mutableSetOf<String>()

  /**
   * [now] for the lock entry [entry] (the name a `sameDefaults` key starts with: `<entry>#<parameter>`), with [old]'s text kept
   * where it is the same default. Null [old]: the entry was written before defaults were recorded, and gets them without a new level.
   */
  fun merge(entry: String, old: Map<String, String>?, now: Map<String, String>): Map<String, String> = now.entries.sortedBy { it.key }.associate { (p, text) ->
    val before = old?.get(p)
    val key = "$entry#$p"
    p to when {
      before == null -> text
      sameDefault(before, text) -> before
      sameDefaults[key]?.let { sameDefault(it, text) } == true -> before.also { used += key }
      else -> text
    }
  }

  /**
   * The deliberate changes the entry [entry] records: those the lock has ([recorded]), and each default of [merged] that is another
   * than [old]'s and that `changedDefaults` names with this text. Null when there is none. A config entry may stay after the lock has it.
   */
  fun changes(entry: String, old: Map<String, String>?, recorded: Map<String, ChangedDefault>?, merged: Map<String, String>): Map<String, ChangedDefault>? =
    merged.mapNotNull { (p, text) ->
      val key = "$entry#$p"
      val before = recorded?.get(p)?.takeIf { sameDefault(it.text, text) }
      val asked = changedDefaults[key]?.takeIf { sameDefault(it.text, text) }
      val isNew = old?.get(p)?.let { !sameDefault(it, text) } == true
      if (asked != null && (before != null || isNew)) {
        usedChanges += key
        p to ChangedDefault(text, asked.reason)
      } else {
        before?.let { p to it }
      }
    }.toMap().takeIf { it.isNotEmpty() }

  /** The entries that accepted nothing: a typo, or a text Compose no longer writes. */
  fun problems(): List<String> = (sameDefaults.keys - used).sorted().map {
    "sameDefaults: $it accepts nothing (no recorded default of that name now reads `${sameDefaults.getValue(it)}`)"
  } + (changedDefaults.keys - usedChanges).sorted().map {
    "changedDefaults: $it changes nothing (no recorded default of that name now becomes `${changedDefaults.getValue(it).text}`)"
  }
}

/**
 * Why [now] is not [old]'s defaults with those of new members. [onWire] says whether the old entry already carried a
 * member: a default it gains is one new bundles rely on and released hosts do not have. Nothing for an entry with no record yet.
 * [changed] is what the new entry says was changed on purpose.
 */
internal fun defaultProblems(
  what: String,
  old: Map<String, String>?,
  now: Map<String, String>?,
  changed: Map<String, ChangedDefault>?,
  onWire: (String) -> Boolean,
): List<String> {
  if (old == null) return emptyList()
  if (now == null) return listOf("$what dropped the record of its defaults")
  return buildList {
    for ((p, text) in old) {
      val new = now[p]
      when {
        new == null -> add("$what dropped the default of $p (`$text`): bundles leave $p out when it has that value. $KEEP_DEFAULT")
        !sameDefault(text, new) && changed?.get(p)?.let { sameDefault(it.text, new) } != true -> add(
          "$what changed the default of $p from `$text` to `$new`: a bundle that leaves $p out now means another value on a host of the other version. " +
            "$KEEP_DEFAULT If the two are the same value, say so in `sameDefaults`; if they are not and the change is meant, say why in `changedDefaults`",
        )
      }
    }
    for ((p, text) in now) {
      if (p !in old && onWire(p)) add("$what gave $p a default (`$text`) after it was on the wire: new bundles leave it out, and released hosts have no default for it. $KEEP_DEFAULT")
    }
  }
}

private const val KEEP_DEFAULT = "Keep the default as it was (`defaultOverrides`), or add a new member."

internal fun sameDefault(a: String, b: String): Boolean = a == b || normalDefault(a) == normalDefault(b)

private val defaultToken = Regex(
  listOf(
    """(?<space>\s+|//[^\n]*|/\*.*?\*/)""",
    "(?<text>\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')",
    """(?<hex>0[xXbB][0-9a-fA-F_]+[uUL]*)""",
    """(?<range>\.\.<?)""",
    """(?<number>(?:\d[\d_]*(?:\.\d[\d_]*)?|\.\d[\d_]*)(?:[eE][+-]?\d+)?[fFLuU]*)""",
    """(?<word>[\p{L}_][\p{L}\p{N}_]*|`[^`]*`)""",
    ".",
  ).joinToString("|"),
  RegexOption.DOT_MATCHES_ALL,
)

/**
 * A default's text without what only its layout says: spaces, line breaks and comments, a trailing comma, parentheses around the
 * whole, and how a number is written. Inside braces a line break may end a statement, so there it counts.
 */
internal fun normalDefault(text: String): String {
  val out = mutableListOf<String>()
  var braces = 0
  for (m in defaultToken.findAll(text)) {
    val t = m.value
    val isSpace = m.groups["space"] != null
    if (isSpace) {
      if (braces > 0 && '\n' in t && out.last() != "{" && out.last() != "\n") out += "\n"
      continue
    }
    if (t == "{") braces++
    if (t == "}") {
      braces--
      if (out.lastOrNull() == "\n") out.removeLast()
    }
    if ((t == ")" || t == "]") && out.lastOrNull() == ",") out.removeLast()
    out += when {
      m.groups["number"] != null -> normalNumber(t)
      m.groups["hex"] != null -> t.replace("_", "").lowercase()
      else -> t
    }
  }
  while (out.size > 2 && out.first() == "(" && closes(out) == out.lastIndex) {
    out.removeAt(0)
    out.removeAt(out.lastIndex)
  }
  fun wordish(s: String) = s.last().isLetterOrDigit() || s.last() == '_' || s.last() == '`'
  fun startsWord(s: String) = s.first().isLetterOrDigit() || s.first() == '_' || s.first() == '`'
  return buildString {
    for ((i, t) in out.withIndex()) {
      if (i > 0 && wordish(out[i - 1]) && startsWord(t)) append(' ')
      append(t)
    }
  }
}

/** The index of the parenthesis that closes the first token of [tokens]. */
private fun closes(tokens: List<String>): Int {
  var depth = 0
  for ((i, t) in tokens.withIndex()) {
    if (t == "(") depth++
    if (t == ")" && --depth == 0) return i
  }
  return -1
}

/** `1f`, `1.0F` and `1_0e-1f` are one value; an `Int`, a `Long`, a `Float` and a `Double` are not. */
private fun normalNumber(t: String): String {
  val digits = t.replace("_", "").trimEnd('f', 'F', 'L', 'u', 'U')
  val isFloat = t.endsWith("f", ignoreCase = true)
  if (!isFloat && digits.none { it in ".eE" }) return t.replace("_", "")
  return BigDecimal(digits).stripTrailingZeros().toPlainString() + if (isFloat) "f" else "d"
}
