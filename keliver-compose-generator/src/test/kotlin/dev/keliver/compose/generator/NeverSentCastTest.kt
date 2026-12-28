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
 * it was sent; its setter takes the wire type, so its cast holds. Read from the checked-in generated files of every host group.
 */
class NeverSentCastTest {
  private val renderers = listOf(
    "../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt",
    "../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/GeneratedWindow.kt",
    "../keliver-compose-material3-overlays-composeui/src/commonMain/kotlin/dev/keliver/compose/material3overlays/composeui/Generated.kt",
    "../keliver-compose-material3-pickers-composeui/src/commonMain/kotlin/dev/keliver/compose/material3pickers/composeui/Generated.kt",
    "../keliver-compose-coil-composeui/src/commonMain/kotlin/dev/keliver/compose/coil/composeui/Generated.kt",
    "../keliver-compose-icons-core-composeui/src/commonMain/kotlin/dev/keliver/compose/icons/core/composeui/Generated.kt",
    "../app-components-fixture/composeui/src/commonMain/kotlin/example/app/schema/composeui/Generated.kt",
  )

  @Test fun noRendererCastsAFieldThatWasNeverSentToATypeThatIsNotNullable() {
    var casts = 0
    val unsafe = mutableListOf<String>()
    for (path in renderers) {
      val file = File(path)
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
