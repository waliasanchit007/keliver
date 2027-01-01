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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Design §45: the form grammar is named in `values.lock.json` with a version, so that a changed form is a visible lock change. */
class FormsLockTest {
  private val repo = File("..").canonicalFile

  private fun sources(vararg files: Pair<String, String>): File {
    val dir = kotlin.io.path.createTempDirectory("forms").toFile()
    for ((name, text) in files) File(dir, name).apply { parentFile.mkdirs() }.writeText(text)
    return dir
  }

  private fun doc(vararg lines: String) = "/**\n" + lines.joinToString("") { " * $it\n" } + " */\nobject X\n"

  @Test fun theFormLinesAreReadFromTheKDocWithTheirFile() {
    val dir = sources("a/One.kt" to doc("What it is.", "", "@form spec v1"), "b/Two.kt" to doc("@form reveal-ack v3"))
    val (found, problems) = readForms(listOf(dir), dir)
    assertEquals(emptyList(), problems)
    assertEquals(mapOf("reveal-ack" to FoundForm(3, "b/Two.kt"), "spec" to FoundForm(1, "a/One.kt")), found)
  }

  @Test fun aNameDeclaredAtTwoVersionsIsAProblem() {
    val dir = sources("One.kt" to doc("@form spec v1"), "Two.kt" to doc("@form spec v2"))
    val (_, problems) = readForms(listOf(dir), dir)
    assertTrue(problems.single().contains("form spec is declared at version"), problems.toString())
  }

  private val goldens = mapOf("spec" to mapOf("1" to "g1", "2" to "g2"))

  @Test fun namingAFormRaisesNoLevelAndAnUnchangedFormAppendsNothing() {
    val old = ValuesLock(level = 3)
    val found = mapOf("spec" to FoundForm(1, "One.kt"))
    val first = withForms(old, old, found, goldens)
    // Naming a form changes no byte on the wire: a host built from main before this still loads the bundle (as the `animated` flag).
    assertEquals(3, first.level)
    assertEquals(FormEntry(1, mapOf("1" to 3), "One.kt", mapOf("1" to sha256Hex("g1"))), first.forms.getValue("spec"))
    assertEquals(emptyList(), checkValuesAppendOnly(old, first))
    // Regenerating the same sources appends nothing.
    assertEquals(first, withForms(first, first, found, goldens))
  }

  @Test fun aRaisedVersionIsANewLevelAndKeepsItsHistory() {
    val v1 = withForms(ValuesLock(level = 3), ValuesLock(level = 3), mapOf("spec" to FoundForm(1, "One.kt")), goldens)
    val v2 = withForms(v1, v1, mapOf("spec" to FoundForm(2, "One.kt")), goldens)
    assertEquals(4, v2.level)
    assertEquals(FormEntry(2, mapOf("1" to 3, "2" to 4), "One.kt", mapOf("1" to sha256Hex("g1"), "2" to sha256Hex("g2"))), v2.forms.getValue("spec"))
    assertEquals(emptyList(), checkValuesAppendOnly(v1, v2))
    // A version raised by hand without a new level is refused.
    val sameLevel = v1.copy(forms = v2.forms)
    assertTrue(checkValuesAppendOnly(v1, sameLevel).any { "new level" in it }, "version without a level")
  }

  @Test fun aFormNeedsAGoldenAtItsVersionAndARecordedGoldenCannotChange() {
    val lock = withForms(ValuesLock(level = 3), ValuesLock(level = 3), mapOf("spec" to FoundForm(1, "One.kt")), goldens)
    assertEquals(emptyList(), formGoldenProblems(lock, goldens))
    // No golden at the version the code writes.
    assertTrue(formGoldenProblems(lock, emptyMap()).any { "form spec v1 has no golden" in it })
    // Someone changed the grammar, kept `v1`, and edited the golden to match the new encoder: the lock's hash refuses it.
    val edited = mapOf("spec" to mapOf("1" to "g1 changed"))
    assertTrue(formGoldenProblems(lock, edited).any { "golden of form spec v1 changed" in it }, formGoldenProblems(lock, edited).toString())
    // A golden for a form no `@form` line names.
    assertTrue(formGoldenProblems(lock, goldens + ("ghost" to mapOf("1" to "x"))).any { "ghost" in it })
    // The same grammar at v2 takes its own golden, and v1's stays recorded.
    val v2 = withForms(lock, lock, mapOf("spec" to FoundForm(2, "One.kt")), goldens)
    assertEquals(emptyList(), formGoldenProblems(v2, goldens))
    assertTrue(formGoldenProblems(v2, mapOf("spec" to mapOf("2" to "g2"))).any { "v1 was removed" in it })
  }

  @Test fun aRemovedOrLoweredFormIsRefused() {
    val v2 = withForms(ValuesLock(level = 3), ValuesLock(level = 3), mapOf("spec" to FoundForm(2, "One.kt")), goldens)
    val removed = v2.copy(level = 5, forms = emptyMap())
    assertTrue(checkValuesAppendOnly(v2, removed).any { "form spec was removed" in it })
    val lowered = v2.copy(level = 5, forms = mapOf("spec" to v2.forms.getValue("spec").copy(version = 1)))
    assertTrue(checkValuesAppendOnly(v2, lowered).any { "went from version 2 to 1" in it })
  }

  /** The checked-in lock names exactly the forms the sources declare, at the versions the sources say. */
  @Test fun theCheckedInLockNamesTheSourcesForms() {
    val lock = lockJson.decodeFromString(ValuesLock.serializer(), File("values.lock.json").readText())
    val (found, problems) = readForms(
      listOf(
        File(repo, "keliver-compose-values/src/commonMain/kotlin"),
        File(repo, "keliver-nav/src/commonMain/kotlin"),
        File(repo, "keliver-compose-core-compose/src/commonMain/kotlin"),
      ),
      repo,
    )
    assertEquals(emptyList(), problems)
    assertEquals(found.mapValues { it.value.version }, lock.forms.mapValues { it.value.version }, "values.lock.json forms are stale: run :keliver-compose-generator:generateComposeApiValues")
    assertEquals(
      setOf(
        "animated-ref", "animation-spec", "annotated-string", "call-record", "defaults-call", "enter-exit-transition",
        "image-vector", "keyboard-actions", "lazy-runs", "per-frame", "per-frame-layer", "recorded-draw", "reveal-ack", "reveal-answers", "selectable-dates",
        "semantics-actions", "style-wire", "transformed-text", "window-insets",
      ),
      lock.forms.keys,
    )
    // The per-frame form's version is the code's own constant.
    val constant = Regex("""const val VERSION: Int = (\d+)""").find(File(repo, "keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/wire/PerFrameForm.kt").readText())!!.groupValues[1].toInt()
    assertEquals(constant, lock.forms.getValue("per-frame").version)
    // Every form has a golden at its version, and the lock holds that golden's hash (the encoders' tests compare their output to it).
    assertEquals(emptyList(), formGoldenProblems(lock, readFormGoldens(File("forms.goldens.json"))))
    assertTrue(lock.forms.values.all { it.goldens.containsKey(it.version.toString()) }, "a form without a recorded golden")
  }
}
