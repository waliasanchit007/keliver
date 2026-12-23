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
 * Design §45.5: one guest class per Compose type. The guest declares a Compose type in `dev.keliver.compose.…` (a hand-written
 * mirror, a generated `*Defaults` value, an error stub) and, for the call records of keliver-compose-calls, again in
 * `dev.keliver.calls.compose.…`. A screen written with Compose's imports meets the first; a signature that takes the second does not
 * accept it. This test reads every guest module's sources, keys each top-level class by its Compose name and FAILS on a Compose
 * type that is declared in two places and is not in [allowed]: the table of §45.5, which names today's duplicates so that a new
 * one is a deliberate entry, not an accident.
 */
class GuestTypeDuplicatesTest {
  private val repo = File("..").canonicalFile

  /** One declaration of a Compose type: where it is written and what kind it is. */
  private data class Decl(val module: String, val pkg: String, val kind: String, val stub: Boolean)

  private val declaration = Regex(
    """^((?:@[\w.]+(?:\([^)]*\))?\s+)*)(?:(?:public|internal|data|sealed|enum|value|annotation|abstract|open|expect|actual|fun)\s+)*(class|interface|object|typealias)\s+(\w+)""",
    RegexOption.MULTILINE,
  )
  private val packageLine = Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)

  /** Every guest module's sources: keliver-compose-* modules that are not schema, widget, modifiers, composeui or protocol, and keliver-nav. */
  private fun guestModules(): List<File> = repo.listFiles { f ->
    f.isDirectory && (f.name == "keliver-nav" || (f.name.startsWith("keliver-compose-") && f.name.let { n ->
      listOf("-schema", "-widget", "-modifiers", "-composeui", "-protocol-guest", "-protocol-host", "-size-", "-annotations", "-generator", "-google-samples", "-gatea-", "-root-").none { it in n } &&
        n != "keliver-compose-core-modifiers"
    }))
  }.orEmpty().sortedBy { it.name }

  /** Compose name (`compose.ui.text.AnnotatedString`) to the declarations, from the module sources (generated and hand-written). */
  private fun scan(): Map<String, List<Decl>> {
    val out = mutableMapOf<String, MutableList<Decl>>()
    for (module in guestModules()) {
      val root = File(module, "src/commonMain/kotlin")
      if (!root.exists()) continue
      for (f in root.walk().filter { it.isFile && it.extension == "kt" }.sortedBy { it.path }) {
        val text = f.readText()
        val pkg = packageLine.find(text)?.groupValues?.get(1) ?: continue
        val compose = when {
          pkg.startsWith("dev.keliver.calls.compose.") || pkg == "dev.keliver.calls.compose" -> pkg.removePrefix("dev.keliver.calls.")
          pkg.startsWith("dev.keliver.compose.") || pkg == "dev.keliver.compose" -> pkg.removePrefix("dev.keliver.")
          else -> continue
        }
        for (m in declaration.findAll(text)) {
          val name = m.groupValues[3]
          out.getOrPut("$compose.$name") { mutableListOf() } += Decl(
            module = module.name,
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
   * A Compose type the guest declares more than once: a class (or alias) in `dev.keliver.compose` and another in
   * `dev.keliver.calls.compose`, or two modules of one package. Collapsed to its "shape" (`values+calls`) so the table can name families.
   */
  private fun duplicates(): Map<String, String> {
    val result = sortedMapOf<String, String>()
    for ((key, decls) in scan()) {
      val places = decls.map { "${it.module.removePrefix("keliver-compose-").removePrefix("keliver-")}${if (it.stub) "(stub)" else ""}:${it.pkg.startsWith("dev.keliver.calls.").let { c -> if (c) "calls" else "guest" }}:${it.kind}" }
      if (decls.distinctBy { it.pkg to it.module }.size < 2) continue
      // A typealias of the one class (the call-alias route, MS4-17d) is not a second class: it is the way a screen reaches the one.
      val classes = decls.filter { it.kind != "typealias" }
      val aliases = decls.filter { it.kind == "typealias" }
      if (classes.size < 2 && (aliases.isEmpty() || classes.isEmpty() || classes.single().pkg.startsWith("dev.keliver.calls."))) continue
      result[key] = places.sorted().joinToString(" | ")
    }
    return result
  }

  @Test fun everyCrossModuleDuplicateOfAComposeTypeIsNamedInTheTable() {
    val found = duplicates()
    File("build").mkdirs()
    File("build/guest-duplicates.txt").writeText(found.entries.joinToString("\n") { "${it.key} = ${it.value}" })
    val unknown = found.keys - allowed
    assertEquals(
      emptySet(),
      unknown,
      "a Compose type with two guest classes that design §45.5 does not name: a screen written with Compose's imports meets one of them. " +
        "Make it ONE class (a typealias of the call record, or the hand-written class adopted by the generator, as TextFieldValue), " +
        "or add it to `allowed` here and to the table of §45.5 with what it costs.",
    )
    // A name in the table that is no longer a duplicate must leave it: the table is the list of what is left.
    val stale = allowed - found.keys
    assertEquals(emptySet(), stale, "these are no longer duplicates: remove them from `allowed` and from the table of §45.5")
    assertTrue(found.isNotEmpty())
  }

  private val allowed: Set<String> = setOf<String>()
}
