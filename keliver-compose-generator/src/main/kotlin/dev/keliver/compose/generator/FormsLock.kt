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
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * The form grammar's entry in `values.lock.json` (design §45). A *form* is a text grammar that travels inside a string
 * property (an animation spec, a per-frame form, a style, the reveal's answers and ack). The lock gates a bundle by
 * names (`values@N`), not by what a string holds, so a changed grammar was invisible to it. Each form now has a name
 * and a [version]; a change of a form's grammar is a new version, which is a new level of the lock (visible in review,
 * and refused below the freeze's own rules: a lower version, or a removed form, fails the generator).
 *
 * The source of truth is the code: the form's KDoc carries a line `@form <name> v<version>` (as U68's `@jsonShape`), and
 * the generator reads those lines. **No byte on the wire changes** by naming a form: a form is written at the version
 * its code writes today (goldens: the encoder tests of each form).
 */
@Serializable
data class FormEntry(
  /** The version the code writes now. */
  val version: Int,
  /** The level at which the form was first named. */
  val since: Int,
  /** Every version this form has had, with the level it started at (`{"1": 4, "2": 9}`). */
  val versions: Map<String, Int>,
  /** The file whose KDoc carries the `@form` line (repository-relative; informational: a move is not a change). */
  val source: String,
  /**
   * The SHA-256 of the golden string of each version, from `forms.goldens.json` (`{"2": "<hex>"}`). A golden is one checked-in
   * encoder output for a fixed sample; the generator writes it as a constant into the modules' tests, so a change of grammar
   * that keeps its version fails the encoder's test, and a change of the golden of a recorded version is refused here.
   */
  val goldens: Map<String, String> = emptyMap(),
)

/** `forms.goldens.json`: form name → version → the golden string. */
fun readFormGoldens(file: File): Map<String, Map<String, String>> =
  lockJson.decodeFromString(MapSerializer(String.serializer(), MapSerializer(String.serializer(), String.serializer())), file.readText())

fun sha256Hex(text: String): String =
  java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** A `@form` line found in the sources. */
data class FoundForm(val version: Int, val source: String)

private val FORM_LINE = Regex("""^\s*\*\s*@form\s+([a-z][a-z0-9-]*)\s+v(\d+)\s*$""")

/** The `@form` lines under [roots] (repository-relative paths against [repo]), and the problems with them (a name twice at different versions). */
fun readForms(roots: List<File>, repo: File): Pair<Map<String, FoundForm>, List<String>> {
  val found = sortedMapOf<String, FoundForm>()
  val problems = mutableListOf<String>()
  for (root in roots) {
    for (file in root.walkTopDown().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }) {
      for (line in file.readLines()) {
        val m = FORM_LINE.matchEntire(line) ?: continue
        val name = m.groupValues[1]
        val form = FoundForm(m.groupValues[2].toInt(), file.relativeTo(repo).path)
        val earlier = found[name]
        if (earlier != null && earlier.version != form.version) {
          problems += "form $name is declared at version ${earlier.version} (${earlier.source}) and ${form.version} (${form.source})"
        } else if (earlier == null) {
          found[name] = form
        }
      }
    }
  }
  return found to problems
}

/**
 * [built] (the run's lock, from the generated declarations) with the `forms` the sources declare. Naming a form, or a
 * version above the one the lock has, raises the level (the lock changed; a bundle may now name it).
 */
fun withForms(old: ValuesLock, built: ValuesLock, found: Map<String, FoundForm>, goldens: Map<String, Map<String, String>> = emptyMap()): ValuesLock {
  // Naming a form changes no byte on the wire, so it raises no level (as the lock's `animated` flag does): a host built
  // before the naming still loads the bundle. A RAISED version is a new grammar: that is a new level.
  val raised = found.any { (name, f) -> old.forms[name]?.let { f.version > it.version } == true }
  val level = if (raised && built.level == old.level) old.level + 1 else built.level
  fun hash(name: String, version: Int): Map<String, String> =
    goldens[name]?.get(version.toString())?.let { mapOf(version.toString() to sha256Hex(it)) }.orEmpty()
  val forms = found.mapValues { (name, f) ->
    val was = old.forms[name]
    when {
      was == null -> FormEntry(f.version, level, mapOf(f.version.toString() to level), f.source, hash(name, f.version))
      was.version == f.version -> was.copy(source = f.source, goldens = hash(name, f.version) + was.goldens)
      else -> was.copy(version = f.version, versions = was.versions + (f.version.toString() to level), source = f.source, goldens = hash(name, f.version) + was.goldens)
    }
  }
  return built.copy(level = level, forms = forms.toSortedMap())
}

/** Why [new]'s forms are not [old]'s with appends: a removed form, a lowered version, a version raised without a level, a changed history. */
fun checkFormsAppendOnly(old: ValuesLock, new: ValuesLock): List<String> = buildList {
  for ((name, was) in old.forms) {
    val now = new.forms[name]
    when {
      now == null -> add("form $name was removed or lost its `@form` line (a form is never dropped: its bundles are on devices)")
      now.version < was.version -> add("form $name went from version ${was.version} to ${now.version}: a version never goes down")
      now.since != was.since -> add("form $name changed its level")
      was.versions.any { (v, level) -> now.versions[v] != level } -> add("form $name changed a recorded version's level")
      now.version > was.version && new.level <= old.level -> add("form $name is now version ${now.version} (was ${was.version}), which is a new level of the values lock: regenerate")
    }
  }
}

/**
 * Why [goldens] (`forms.goldens.json`) and [lock]'s forms disagree: a form with no golden at its current version, a golden
 * whose hash is not the one the lock recorded for that version (a recorded version keeps its golden: a changed grammar is a
 * NEW version), or the golden of a recorded version removed.
 */
fun formGoldenProblems(lock: ValuesLock, goldens: Map<String, Map<String, String>>): List<String> = buildList {
  for ((name, entry) in lock.forms) {
    val current = entry.version.toString()
    if (goldens[name]?.get(current) == null) add("form $name v$current has no golden in forms.goldens.json (one encoder output for a fixed sample)")
    for ((version, recorded) in entry.goldens) {
      val text = goldens[name]?.get(version)
      when {
        text == null -> if (version != current) add("the golden of form $name v$version was removed from forms.goldens.json")
        sha256Hex(text) != recorded -> add("the golden of form $name v$version changed: a recorded version keeps its golden, so a changed grammar is a new version (`@form $name v${entry.version + 1}`) with its own golden")
      }
    }
  }
  for (name in goldens.keys - lock.forms.keys) add("forms.goldens.json has a golden for $name, which no `@form` line names")
}

/** The generated constants of the goldens at each form's current version: `FormGoldens.PER_FRAME` and `FormGoldens.PER_FRAME_VERSION`. */
fun formGoldensKotlin(lock: ValuesLock, goldens: Map<String, Map<String, String>>): String = buildString {
  append("// Code generated by keliver-compose-generator (design §45.3, forms.goldens.json). DO NOT EDIT.\n")
  append("package dev.keliver.compose.formgoldens\n\n")
  append("/** The golden string of each form at the version `values.lock.json` records; a test compares an encoder's output to it. */\n")
  append("internal object FormGoldens {\n")
  for ((name, entry) in lock.forms.toSortedMap()) {
    val const = name.uppercase().replace('-', '_')
    val text = goldens[name]?.get(entry.version.toString()) ?: continue
    val literal = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("\n", "\\n")
    append("  const val ${const}_VERSION: Int = ${entry.version}\n")
    append("  const val $const: String = \"$literal\"\n")
  }
  append("}\n")
}
