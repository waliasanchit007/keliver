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
package dev.keliver.portal.ingest

import dev.keliver.portal.ingest.ComposeFixtures.raws
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-29d: the forms MS4-31's slice 2 still reported: a grid's `GridCells` and `item`/`items` content, pager and sheet state
 * factories, `KeyboardOptions(..)`, and the overload picks of `IconButton`, `AsyncImage` and `padding()`.
 */
class RemainingReadsIngestTest {
  private fun header(vararg imports: String) = (
    listOf("package app.screens", "", "import androidx.compose.runtime.Composable") + imports.toList()
    ).joinToString("\n")

  private fun ingest(source: String): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return rec
  }

  @Test fun probe() {
    val src = header(
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.foundation.layout.padding",
      "import dev.keliver.compose.foundation.lazy.grid.GridCells",
      "import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid",
      "import dev.keliver.compose.foundation.lazy.grid.LazyHorizontalGrid",
      "import dev.keliver.compose.foundation.lazy.grid.items",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.ui.Modifier",
      "import dev.keliver.compose.ui.unit.dp",
    ) + """

    @Composable
    fun S(b: SBindings) {
      Column(Modifier.padding()) {
        LazyVerticalGrid(columns = GridCells.Fixed(2)) {
          item { Text("Header") }
          items(b.messages) { m -> Text(m.title) }
        }
        LazyHorizontalGrid(rows = GridCells.Adaptive(96.dp)) {
          item { Text("x") }
        }
      }
    }

    interface SBindings {
      val messages: List<Message>
    }

    data class Message(val title: String)
    """.trimIndent().let { "\n$it\n" }
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    println("PROBE reasons=" + rec.rawReasons)
    ingest(src)
  }
}
