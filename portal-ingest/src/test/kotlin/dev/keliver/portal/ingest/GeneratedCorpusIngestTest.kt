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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** MS4-29: every top-level composable in the same-source corpus is checked against the D6 subset. */
class GeneratedCorpusIngestTest {
  private val corpus = java.io.File(System.getProperty("dev.keliver.portal.ms429.corpus"))
  private val functions = linkedMapOf(
    "SampleCard.kt" to listOf("SampleCard"),
    "SampleOrders.kt" to listOf("SampleOrders"),
    "ItemDetail.kt" to listOf("ItemDetail", "StatCard"),
    "AnimatedPanel.kt" to listOf("AnimatedPanel", "FrameClockPanel", "InsertedModifierPanel"),
    "FoundationPanel.kt" to listOf("FoundationPanel"),
    "SlotSamples.kt" to listOf("ScaffoldScreen", "ConstraintsPanel", "ListItems", "DecoratedField", "ScaffoldList", "ScaffoldArithmetic"),
    "LongList.kt" to listOf("LongList", "LongRow"),
    "SizeCallbackSamples.kt" to listOf("SizeReadout", "PositionReadout", "PlacedReadout", "VisibilityReadout"),
  )

  private data class RawExpectation(val file: String, val function: String, val text: String, val reason: String)

  private data class ReadComponent(val file: String, val component: RecognizedComponent)

  private fun readCorpus(): List<ReadComponent> = functions.flatMap { (name, expectedNames) ->
    val source = java.io.File(corpus, name).readText()
    val declarations = PsiEnv.parse(name, source).declarations.filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
      .filter { function -> function.annotationEntries.any { it.shortName?.asString() == "Composable" } }
      .mapNotNull { it.name }
    assertEquals(expectedNames, declarations, "$name top-level composables")
    expectedNames.map { function ->
      ReadComponent(
        name,
        Recognizer.recognizeComponentNamed(name, source, function) ?: error("could not recognize $name::$function"),
      )
    }
  }

  @Test fun everyTopLevelComposableHasOnlyTheExactKnownRawCodeGaps() {
    val reads = readCorpus()
    val actual = reads.flatMap { (file, component) ->
      ComposeFixtures.raws(component.root ?: error("$file::${component.functionName} has no body")).map { raw ->
        RawExpectation(
          file,
          component.functionName,
          raw.text,
          component.rawReasonByHandle[raw.handle.v] ?: error("missing RawCode reason for ${raw.text}"),
        )
      }
    }
    val expected = javaClass.getResourceAsStream("/dev/keliver/portal/ingest/generated-compose-raw-expectations.json")!!
      .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonArray }
      .map { row -> row.jsonArray.map { it.jsonPrimitive.content }.let { RawExpectation(it[0], it[1], it[2], it[3]) } }
    assertEquals(expected, actual, "exact RawCode (file, function, text, reason) inventory changed")
  }

  @Test fun composeValueEditWritesBackAndUndoRestoresTheOriginalBytes() {
    val file = "InboxScreen.kt"
    val source = ComposeFixtures.INBOX_SCREEN
    val recognized = assertNotNull(Recognizer.recognize(file, source))
    val original = UiDocument("inbox", recognized.root, recognized.contract, version = 0, nextHandle = 1000)
    val text = ComposeFixtures.widgets(recognized.root).single {
      it.type.startsWith("dev.keliver.compose.material3.Text#") && it.props["fontSize"] == PropValue.Lit("c", s = "\"16sp\"")
    }
    val edited = original.apply(DocOp.SetProp(text.handle, "fontSize", PropValue.Lit("c", s = "\"20sp\""))).doc

    val outcome = WriteBack.attempt(source, edited, fileName = file, base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("Compose value write-back refused: $outcome")
    assertEquals(source.replace("fontSize = 16.sp", "fontSize = 20.sp"), merged)

    val undo = WriteBack.attempt(merged, original, fileName = file, base = edited)
    val restored = (undo as? WriteBack.Outcome.Merged)?.text ?: error("Compose value undo refused: $undo")
    assertEquals(source, restored)
  }
}
