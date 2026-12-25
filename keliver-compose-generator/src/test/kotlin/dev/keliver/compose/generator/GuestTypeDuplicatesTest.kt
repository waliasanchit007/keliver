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

/**
 * Design §45.5: one guest class per Compose type. The guest declares a Compose type in `dev.keliver.compose.…` (a hand-written class, a
 * generated `*Defaults` value, an error stub) and, for the call records of keliver-compose-calls, again in `dev.keliver.calls.compose.…`.
 * A screen written with Compose's imports meets the first; a signature that takes the second does not accept it.
 *
 * This reads every guest module's sources, keys each top-level declaration by its Compose name (the package without `dev.keliver.` or
 * `dev.keliver.calls.`) and FAILS on a Compose type declared as a class in two places that is not in `guest-type-duplicates.txt`, the
 * checked-in list of today's duplicates with the family each is in (`stub`: the other class is an ERROR stub; a module name: a real class
 * there). A new duplicate is a deliberate line in that file and a row in the table of §45.5, not an accident; a line whose type stopped
 * being a duplicate must leave the file too.
 *
 * A call-record type that a guest names with a typealias (`widgetAliases` of values.json: `LiveRegionMode`, `TextObfuscationMode`, …) is
 * ONE class: the alias is the way a screen reaches it, and the stub that stood beside it is gone.
 */
class GuestTypeDuplicatesTest {
  private val repo = File("..").canonicalFile

  /** One declaration of a Compose type: where it is written and what kind it is. */
  private data class Decl(val module: String, val pkg: String, val kind: String, val stub: Boolean) {
    val isCallRecord: Boolean get() = pkg.startsWith("dev.keliver.calls.")
  }

  private val declaration = Regex(
    """^((?:@[\w.]+(?:\([^)]*\))?\s+)*)(?:(?:public|internal|data|sealed|enum|value|annotation|abstract|open|expect|actual|fun)\s+)*(class|interface|object|typealias)\s+(\w+)""",
    RegexOption.MULTILINE,
  )
  private val packageLine = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)

  /** The guest modules: `keliver-compose-*` that hold guest sources (not schema, widget, modifiers, host or protocol code), and keliver-nav. */
  private fun guestModules(): List<File> {
    val notGuest = listOf("-schema", "-widget", "-modifiers", "-composeui", "-protocol-", "-size-", "-annotations", "-generator", "-google-samples", "-gateb-", "-root-")
    return repo.listFiles { f -> f.isDirectory && (f.name == "keliver-nav" || (f.name.startsWith("keliver-compose-") && notGuest.none { it in f.name })) }
      .orEmpty().sortedBy { it.name }
  }

  /** Compose name (`compose.ui.text.AnnotatedString`) to the declarations in the guest modules' main sources (generated and hand-written). */
  private fun scan(): Map<String, List<Decl>> {
    val out = mutableMapOf<String, MutableList<Decl>>()
    for (module in guestModules()) {
      val root = File(module, "src/commonMain/kotlin")
      if (!root.exists()) continue
      for (f in root.walk().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }) {
        val text = f.readText()
        val pkg = packageLine.find(text)?.groupValues?.get(1) ?: continue
        val compose = when {
          pkg == "dev.keliver.calls.compose" || pkg.startsWith("dev.keliver.calls.compose.") -> pkg.removePrefix("dev.keliver.calls.")
          pkg == "dev.keliver.compose" || pkg.startsWith("dev.keliver.compose.") -> pkg.removePrefix("dev.keliver.")
          else -> continue
        }
        for (m in declaration.findAll(text)) {
          out.getOrPut("$compose.${m.groupValues[3]}") { mutableListOf() } += Decl(
            module = module.name.removePrefix("keliver-compose-").removePrefix("keliver-"),
            pkg = pkg,
            kind = m.groupValues[2],
            stub = "KeliverErrorStub" in m.groupValues[1] || "DeprecationLevel.ERROR" in m.groupValues[1],
          )
        }
      }
    }
    return out
  }

  /**
   * The Compose types the guest declares as a class (or interface, or object) in two places, to the family of the OTHER place: `stub`
   * (an ERROR stub), or the module that holds the real class. A call record and a typealias of it, or a hand-written class and the
   * generator's adoption of it, are one class and not listed.
   */
  private fun duplicates(): Map<String, String> {
    val result = sortedMapOf<String, String>()
    for ((key, decls) in scan()) {
      val classes = decls.filter { it.kind != "typealias" }
      val records = classes.filter { it.isCallRecord }
      val guest = classes.filter { !it.isCallRecord }
      // Two classes: one call record and one class (real or stub) of the guest's own package, or two modules writing one name.
      val pairs = (records.isNotEmpty() && guest.isNotEmpty()) || guest.map { it.module }.distinct().size > 1 || records.map { it.module }.distinct().size > 1
      if (!pairs) continue
      val other = guest.firstOrNull() ?: records.first()
      result[key] = if (other.stub) "stub" else other.module
    }
    return result
  }

  private fun allowed(): Map<String, String> = File("guest-type-duplicates.txt").readLines()
    .filter { it.isNotBlank() && !it.startsWith("#") }
    .associate { line -> line.trim().split(Regex("\\s+")).let { it[0] to it[1] } }

  @Test fun everyDuplicateOfAComposeTypeIsNamedInTheCheckedInList() {
    val found = duplicates()
    File("build").mkdirs()
    File("build/guest-type-duplicates.txt").writeText(found.entries.joinToString("\n", postfix = "\n") { "${it.key} ${it.value}" })
    val allowed = allowed()
    assertEquals(
      emptyMap(),
      found.filterKeys { it !in allowed },
      "a Compose type with two guest classes that design §45.5 does not name: a screen written with Compose's imports meets one of them. " +
        "Make it ONE class (a typealias of the call record through values.json's widgetAliases, or the hand-written class adopted by the generator, " +
        "as TextFieldValue and AnnotatedString are), or add it to keliver-compose-generator/guest-type-duplicates.txt (build/guest-type-duplicates.txt " +
        "has the new list) and to the table of §45.5 with what it costs.",
    )
    assertEquals(
      emptyMap(),
      allowed.filterKeys { it !in found },
      "these are no longer duplicates: remove them from guest-type-duplicates.txt and from the table of §45.5",
    )
    assertEquals(emptyMap(), allowed.filter { (k, v) -> found.getValue(k) != v }, "the family of these changed (stub, or the module of the real class): update the list and the table")
  }

  private val functionDecl = Regex(
    """^((?:@[\w.]+(?:\((?:[^)"]|"[^"]*")*\))?\s+)*)(?:(?:public|internal|inline|infix|operator|suspend|tailrec|expect|actual)\s+)*fun\s+(?:<[^>]*>\s*)?(?:([\w.<>?, *]+?)\.)?(\w+)\s*\(""",
    RegexOption.MULTILINE,
  )

  /**
   * Top-level and extension functions (`drawText`, `inset`) a screen reaches by import: Compose name (`compose.ui.text.drawText`) to
   * the guest packages that declare a function of that name. Overloads collapse to one name.
   */
  private fun functions(): Map<String, Set<String>> {
    val out = mutableMapOf<String, MutableSet<String>>()
    for (module in guestModules()) {
      val root = File(module, "src/commonMain/kotlin")
      if (!root.exists()) continue
      for (f in root.walk().filter { it.isFile && it.extension == "kt" }) {
        val text = f.readText()
        val pkg = packageLine.find(text)?.groupValues?.get(1) ?: continue
        val isCalls = pkg == "dev.keliver.calls.compose" || pkg.startsWith("dev.keliver.calls.compose.")
        val isGuest = pkg == "dev.keliver.compose" || pkg.startsWith("dev.keliver.compose.")
        if (!isCalls && !isGuest) continue
        val compose = pkg.removePrefix("dev.keliver.").removePrefix("calls.")
        for (m in functionDecl.findAll(text)) {
          // A member of a class has leading indentation, so `^fun` is top-level only. An ERROR stub of the guest package is no function a screen can call.
          val stub = "KeliverErrorStub" in m.groupValues[1] || "DeprecationLevel.ERROR" in m.groupValues[1]
          out.getOrPut("$compose.${m.groupValues[3]}") { mutableSetOf() } += if (isCalls) {
            "calls"
          } else if (stub) {
            "stub"
          } else {
            "guest"
          }
        }
      }
    }
    return out
  }

  /** Functions a screen with Compose's imports does not find: declared in `dev.keliver.calls.compose.…` only. */
  private fun callsOnlyFunctions(): List<String> = functions()
    // A capitalised name is a constructor-like factory: the type sweep above covers it.
    .filter { (k, v) -> "guest" !in v && "calls" in v && k.substringAfterLast('.').first().isLowerCase() }
    .keys.sorted()

  @Test fun theFunctionsOnlyTheCallsPackageHasAreTheCheckedInList() {
    val found = callsOnlyFunctions()
    File("build").mkdirs()
    File("build/guest-function-gaps.txt").writeText(found.joinToString("\n", postfix = "\n"))
    val allowed = File("guest-function-gaps.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trim() }
    assertEquals(
      emptyList(),
      found.filter { it !in allowed },
      "a top-level or extension function declared only in dev.keliver.calls.compose.…: a screen with Compose's imports does not find it " +
        "(design §45.5, U77). Write it in dev.keliver.compose.… too, or add it to keliver-compose-generator/guest-function-gaps.txt " +
        "(build/guest-function-gaps.txt has the new list).",
    )
    assertEquals(emptyList(), allowed.filter { it !in found }, "these now resolve from Compose's package (or are gone): remove them from guest-function-gaps.txt")
  }

  @Test fun theFamiliesAreTheOnesTheTableNames() {
    val families = allowed().values.toSet()
    assertEquals(setOf("core-compose", "material3-overlays-compose", "stub", "values"), families, "a new family needs a row in the table of §45.5")
    assertTrue(allowed().size > 100)
  }

  @Test fun theTypesOfTheOneClassPassAreNotDuplicates() {
    // AnnotatedString and TextRange and TextFieldValue: one hand-written class (the generator adopts it); the aliased call records and the
    // semantics and graphics-layer types are the call record behind a typealias, the stub gone.
    val found = duplicates()
    for (one in listOf(
      "compose.ui.text.AnnotatedString", "compose.ui.text.TextRange", "compose.ui.text.input.TextFieldValue",
      "compose.ui.semantics.LiveRegionMode", "compose.ui.semantics.CollectionInfo", "compose.ui.semantics.CollectionItemInfo",
      "compose.ui.semantics.ProgressBarRangeInfo", "compose.ui.semantics.InputTextSuggestionState", "compose.ui.autofill.ContentType",
      "compose.ui.graphics.TransformOrigin", "compose.ui.graphics.CompositingStrategy", "compose.ui.graphics.LayerOutsets",
      "compose.foundation.text.KeyboardOptions", "compose.ui.text.input.ImeAction",
    )) {
      assertTrue(one !in found, "$one is one class and must not be listed as a duplicate")
    }
  }
}
