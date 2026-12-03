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

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** MS4-29: generated-group reads and surgical write-back against the real same-source corpus. */
class GeneratedCorpusIngestTest {
  private val corpus = File(System.getProperty("dev.keliver.portal.ms429.corpus"))
  private val samples = listOf(
    "SampleCard.kt",
    "SampleOrders.kt",
    "ItemDetail.kt",
    "AnimatedPanel.kt",
    "FoundationPanel.kt",
    "SlotSamples.kt",
  )

  private fun read(name: String): String = File(corpus, name).readText()

  private fun component(name: String, source: String = read(name)): Recognized =
    Recognizer.recognize(name, source, asComponent = true) ?: error("no composable in $name")

  @Test fun theCoreSameSourceCorpusHasNoRawCodeInsideTheD6Subset() {
    val recognized = samples.associateWith { component(it) }
    assertTrue(recognized.values.all { ComposeFixtures.widgets(it.root).any { node -> '#' in node.type } })

    val unsupported = recognized.flatMap { (name, screen) ->
      ComposeFixtures.raws(screen.root).mapIndexed { index, node ->
        Triple(name, node.text.trim(), screen.rawReasons.getOrNull(index))
      }
    }
    val outsideD6 = unsupported.filterNot { (_, text, _) ->
      text.startsWith("for (") ||
        text.startsWith("for(") ||
        text.startsWith("val ") ||
        text.startsWith("var ") ||
        text.startsWith("LazyColumn(") ||
        text.startsWith("items(") ||
        text.startsWith("itemsIndexed(") ||
        text.startsWith("item(") ||
        text.startsWith("LaunchedEffect(") ||
        text.startsWith("TopAppBar(") ||
        text.startsWith("Box(Modifier.size(size)") ||
        text.startsWith("Text(if (expanded)") ||
        text.startsWith("Box(\n") &&
        ("if (agreed)" in text || "when (tri)" in text)
    }
    assertTrue(outsideD6.isEmpty(), "RawCode not explained by constructs outside D6: $outsideD6")

    val scaffold = component("SlotSamples.kt")
    assertEquals(emptyList(), ComposeFixtures.raws(scaffold.root), "ScaffoldScreen is inside the supported subset")
  }

  @Test fun scaffoldScreenValueEditWritesBackOnlyThatValue() {
    val file = "SlotSamples.kt"
    val source = read(file)
    val recognized = component(file, source)
    assertEquals(emptyList(), ComposeFixtures.raws(recognized.root), "ScaffoldScreen ingests with 0 RawCode")

    val original = PropValue.Lit("s", s = "First line under the bar")
    val node = ComposeFixtures.widgets(recognized.root).single {
      it.type.startsWith("dev.keliver.compose.material3.Text#") && it.props["text"] == original
    }
    val base = UiDocument("slot-samples", recognized.root, recognized.contract, version = 0, nextHandle = 1000)
    val target = base.apply(DocOp.SetProp(node.handle, "text", PropValue.Lit("s", s = "Edited first line"))).doc

    val outcome = WriteBack.attempt(source, target, fileName = file, base = base, asComponent = true)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text
      ?: error("portal write-back refused the single value edit: $outcome")
    assertEquals(
      source.replace("Text(\"First line under the bar\"", "Text(\"Edited first line\""),
      merged,
    )
    assertEquals(1, source.split("First line under the bar").size - merged.split("First line under the bar").size)
  }
}
