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

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-20c (design §36.2), D14: a screen that writes `animateItem(fadeInSpec = null, placementSpec = tween(300))` ingests at 0 RawCode,
 * an edit next to it changes only the edited bytes, and the edit undone gives the original file back byte for byte.
 */
class AnimateItemSpecsIngestTest {
  private val screen = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.animation.core.tween",
      "import dev.keliver.compose.foundation.lazy.LazyColumn",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.ui.Modifier",
    ).joinToString("\n") + "\n" +
      """

      @Composable
      fun S() {
        LazyColumn {
          item { Text("Header", Modifier.animateItem(fadeInSpec = null, placementSpec = tween(300))) }
        }
      }
      """.trimIndent()
    ) + "\n"

  private fun recognize(src: String): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return rec
  }

  @Test fun anAnimateItemWithAnExplicitNullSpecIngestsAtZeroRawCode() {
    val rec = recognize(screen)
    val header = widgets(rec.root).first { it.type.contains(".Text#") }
    assertEquals(1, header.modifiers.keys.count { it.substringAfter(':').startsWith("animateItem#30") && '.' !in it })
  }

  @Test fun anEditBesideItAndItsUndoAreByteExact() {
    val rec = recognize(screen)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val header = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Header" } as DocNode.Widget
    val edited = doc.apply(DocOp.SetProp(header.handle, "text", PropValue.Lit("s", s = "Top"))).doc
    val out = WriteBack.attempt(screen, edited, fileName = "S.kt", base = doc)
    val text = (out as WriteBack.Outcome.Merged).text
    assertEquals(screen.replace("Text(\"Header\"", "Text(\"Top\""), text)
    // Undo: the edited document back to the original text.
    val undone = edited.apply(DocOp.SetProp(header.handle, "text", PropValue.Lit("s", s = "Header"))).doc
    val back = WriteBack.attempt(text, undone, fileName = "S.kt", base = edited)
    assertEquals(screen, (back as WriteBack.Outcome.Merged).text)
  }
}
