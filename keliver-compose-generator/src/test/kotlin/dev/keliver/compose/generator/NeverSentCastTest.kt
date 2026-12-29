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
 * A renderer's field that has a Compose default starts as null: a guest that never sends the parameter leaves it null. A cast
 * of such a field to a type that is not nullable throws in composition and ends the app, so every generated renderer casts
 * those fields with `as?` or to a nullable type. A required field starts as `Unset` and is read only after the renderer checked
 * it was sent; its setter takes the wire type, so its cast holds. Read from the checked-in generated files: every `Generated*.kt`
 * of a `composeui` source tree in the repository that holds a renderer's field, so a new group or app schema is read without being
 * listed.
 */
class NeverSentCastTest {
  private val skipped = setOf("build", ".git", ".gradle", ".kotlin", ".idea", "node_modules")

  private fun renderers(): List<File> {
    val out = mutableListOf<File>()
    val stack = ArrayDeque(listOf(File("..")))
    while (stack.isNotEmpty()) {
      val dir = stack.removeLast()
      for (f in dir.listFiles().orEmpty()) {
        if (f.isDirectory) {
          if (f.name !in skipped) stack += f
        } else if (f.name.startsWith("Generated") && f.name.endsWith(".kt") && "/src/commonMain/" in f.path && "composeui" in f.path &&
          "private var p_" in f.readText()
        ) {
          out += f
        }
      }
    }
    return out.sortedBy { it.path }
  }

  @Test fun noRendererCastsAFieldThatWasNeverSentToATypeThatIsNotNullable() {
    var casts = 0
    val unsafe = mutableListOf<String>()
    val renderers = renderers()
    val names = renderers.map { it.path.removePrefix("../") }
    for (expected in listOf("keliver-compose-core-composeui/", "keliver-compose-material3-overlays-composeui/", "keliver-compose-coil-composeui/")) {
      assertTrue(names.any { it.startsWith(expected) }, "the scan finds the renderers of $expected: $names")
    }
    for (file in renderers) {
      // One class at a time: the same field name starts as null in one renderer and as Unset in another.
      for (klass in file.readText().split(Regex("""\n(?=(?:public |internal |private )?class )"""))) {
        val startsNull = Regex("""private var (p_\w+): Any\? = null""").findAll(klass).map { it.groupValues[1] }.toSet()
        for (m in Regex("""\b(p_\w+) as (?!\?)""").findAll(klass)) {
          if (m.groupValues[1] !in startsNull) continue
          casts++
          val type = typeAt(klass, m.range.last + 1)
          if (!type.endsWith("?")) unsafe += "${file.name}: ${m.value}$type"
        }
      }
    }
    assertTrue(casts > 100, "the scan found the renderers' casts ($casts)")
    assertEquals(emptyList(), unsafe)
  }

  /** The type that starts at [from]: a name with its type arguments, or a parenthesised function type, and a `?` after it. */
  private fun typeAt(text: String, from: Int): String {
    var i = from
    var depth = 0
    while (i < text.length) {
      val c = text[i]
      when {
        c == '(' || c == '<' -> depth++
        (c == ')' || c == '>') && depth > 0 -> depth--
        depth == 0 && !(c.isLetterOrDigit() || c == '_' || c == '.') -> break
        depth > 0 && c == '\n' -> break
      }
      i++
      // `->` inside a function type is not a close.
      if (c == '-' && i < text.length && text[i] == '>') i++
    }
    if (i < text.length && text[i] == '?') i++
    return text.substring(from, i)
  }
}
