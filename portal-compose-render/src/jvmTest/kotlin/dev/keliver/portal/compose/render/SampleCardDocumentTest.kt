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
package dev.keliver.portal.compose.render

import dev.keliver.portal.document.DocJson
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.ComposeCatalog
import dev.keliver.portal.ingest.ComposeIngest
import dev.keliver.portal.ingest.Recognizer
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json

/**
 * The canvas tests' document is what portal-ingest reads from Gate A's sample screen:
 * this test reads the sample again and fails when the checked-in golden ([SAMPLE_CARD_DOCUMENT])
 * is not that reading (`-Ped0.updateGolden=true` rewrites it).
 */
class SampleCardDocumentTest {
  @Test fun theGoldenDocumentIsTheSampleAsIngested() {
    checkGolden(ingestSampleCard(), "SAMPLE_CARD_DOCUMENT", "dev.keliver.portal.ed0.golden", "Gate A's sample")
  }

  /** The Repeat form: the document the canvas tests draw for the Repeat, the 50% clip and the item's Text. */
  @Test fun theTagChipsGoldenDocumentIsTheSampleAsIngested() {
    checkGolden(ingestTagChips(), "TAG_CHIPS_DOCUMENT", "dev.keliver.portal.ed0.tagChipsGolden", "the tag chips sample")
  }

  private fun checkGolden(root: DocNode, constName: String, goldenProperty: String, what: String) {
    val json = Json(DocJson) { prettyPrint = true }.encodeToString(DocNode.serializer(), root)
    val text = buildString {
      append("// Written by SampleCardDocumentTest (jvmTest) from $what through portal-ingest. Do not edit:\n")
      append("// run :portal-compose-render:jvmTest -Ped0.updateGolden=true and review the diff.\n")
      append("package dev.keliver.portal.compose.render\n\n")
      append("internal const val $constName: String = \"\"\"")
      append(json.replace("$", "\${'$'}"))
      append("\"\"\"\n")
    }
    val golden = File(System.getProperty(goldenProperty))
    if (System.getProperty("dev.keliver.portal.ed0.updateGolden") == "true") golden.writeText(text)
    assertEquals(text, golden.readText(), "the golden document is stale: run with -Ped0.updateGolden=true")
  }
}

private fun readSample(property: String, fileName: String): dev.keliver.portal.ingest.Recognized {
  val catalog = ComposeCatalog.load(listOf(File(System.getProperty("dev.keliver.portal.ed0.editorJson"))))
  val source = File(System.getProperty(property)).readText()
  return ComposeIngest.with(catalog) { Recognizer.recognize(fileName, source, asComponent = true) }
    ?: error("$fileName did not read as a component")
}

/**
 * Gate A's sample screen read by portal-ingest (as a component: it takes parameters). Its `for` loop
 * is RawCode (DECISIONS.md D6): the canvas tests pin that, and draw [ingestTagChips] for the Repeat.
 */
internal fun ingestSampleCard(): DocNode {
  val rec = readSample("dev.keliver.portal.ed0.sample", "SampleCard.kt")
  check(rec.rawReasons.size == 1 && rec.rawReasons.single().contains("not a widget call or grammar construct")) {
    "the sample's imperative for loop should be RawCode: ${rec.rawReasons}"
  }
  return rec.root
}

/** The `forEach` sample: a Repeat, no RawCode. */
internal fun ingestTagChips(): DocNode {
  val rec = readSample("dev.keliver.portal.ed0.tagChips", "SampleTagChips.kt")
  check(rec.rawReasons.isEmpty()) { "RawCode in the tag chips sample: ${rec.rawReasons}" }
  return rec.root
}
