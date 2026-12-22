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
)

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
fun withForms(old: ValuesLock, built: ValuesLock, found: Map<String, FoundForm>): ValuesLock {
  val changed = found.any { (name, f) -> old.forms[name]?.version != f.version }
  val level = if (changed && built.level == old.level) old.level + 1 else built.level
  val forms = found.mapValues { (name, f) ->
    val was = old.forms[name]
    when {
      was == null -> FormEntry(f.version, level, mapOf(f.version.toString() to level), f.source)
      was.version == f.version -> was.copy(source = f.source)
      else -> was.copy(version = f.version, versions = was.versions + (f.version.toString() to level), source = f.source)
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
