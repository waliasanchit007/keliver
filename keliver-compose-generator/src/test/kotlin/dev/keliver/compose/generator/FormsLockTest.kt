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

  @Test fun namingAFormRaisesTheLevelOnceAndAnUnchangedFormDoesNot() {
    val old = ValuesLock(level = 3)
    val found = mapOf("spec" to FoundForm(1, "One.kt"))
    val first = withForms(old, old, found)
    assertEquals(4, first.level)
    assertEquals(FormEntry(1, 4, mapOf("1" to 4), "One.kt"), first.forms.getValue("spec"))
    assertEquals(emptyList(), checkValuesAppendOnly(old, first))
    // Regenerating the same sources appends nothing.
    assertEquals(first, withForms(first, first, found))
  }

  @Test fun aRaisedVersionIsANewLevelAndKeepsItsHistory() {
    val v1 = withForms(ValuesLock(level = 3), ValuesLock(level = 3), mapOf("spec" to FoundForm(1, "One.kt")))
    val v2 = withForms(v1, v1, mapOf("spec" to FoundForm(2, "One.kt")))
    assertEquals(5, v2.level)
    assertEquals(FormEntry(2, 4, mapOf("1" to 4, "2" to 5), "One.kt"), v2.forms.getValue("spec"))
    assertEquals(emptyList(), checkValuesAppendOnly(v1, v2))
    // A version raised by hand without a new level is refused.
    val sameLevel = v1.copy(forms = v2.forms)
    assertTrue(checkValuesAppendOnly(v1, sameLevel).any { "new level" in it }, "version without a level")
  }

  @Test fun aRemovedOrLoweredFormIsRefused() {
    val v2 = withForms(ValuesLock(level = 3), ValuesLock(level = 3), mapOf("spec" to FoundForm(2, "One.kt")))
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
        "keyboard-actions", "per-frame", "per-frame-layer", "reveal-ack", "reveal-answers", "semantics-actions", "style-wire",
      ),
      lock.forms.keys,
    )
    // The per-frame form's version is the code's own constant.
    val constant = Regex("""const val VERSION: Int = (\d+)""").find(File(repo, "keliver-compose-values/src/commonMain/kotlin/dev/keliver/compose/wire/PerFrameForm.kt").readText())!!.groupValues[1].toInt()
    assertEquals(constant, lock.forms.getValue("per-frame").version)
  }
}
