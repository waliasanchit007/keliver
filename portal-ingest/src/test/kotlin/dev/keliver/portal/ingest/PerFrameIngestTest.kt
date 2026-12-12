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
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-51b (D14, review of #422): a screen with per-frame lambdas, `LinearProgressIndicator(progress = { … })` (the editor
 * metadata's `"function0"` kind) and `Modifier.offset { … }` (a `Density.() -> IntOffset` receiver lambda). What the
 * recognizer reads them as is recorded here; whatever it reads, the screen writes back byte for byte, and an edit to another
 * property of the screen is surgical.
 */
class PerFrameIngestTest {
  private val src = listOf(
    "package app.screens",
    "",
    "import androidx.compose.runtime.Composable",
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.offset",
    "import dev.keliver.compose.material3.LinearProgressIndicator",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
    "import dev.keliver.compose.ui.unit.IntOffset",
    "",
    "@Composable",
    "fun S(fill: Float) {",
    "  Column {",
    "    Text(\"hello\")",
    "    LinearProgressIndicator(progress = { fill })",
    "    Text(\"moved\", modifier = Modifier.offset { IntOffset(8, 4) })",
    "  }",
    "}",
  ).joinToString("\n") + "\n"

  private fun read() = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")

  @Test fun aScreenWithPerFrameLambdasRoundTripsByteForByte() {
    val rec = read()
    val root = rec.root
    println("MS4-51b ingest: raw reasons ${rec.rawReasons}; RawCode nodes ${raws(root).map { it.text.trim() }}")
    println("MS4-51b ingest: widgets ${widgets(root).map { it.type.substringBefore('#').substringAfterLast('.') }}")
    assertEquals(EXPECTED_RAW, raws(root).map { it.text.trim() }, "what the recognizer reads as RawCode")
    val original = UiDocument("s", root, rec.contract, version = 0, nextHandle = 1000)
    val same = WriteBack.attempt(src, original, fileName = "S.kt", base = original)
    assertEquals(src, (same as? WriteBack.Outcome.Merged)?.text ?: src)
    // The RawCode row "moved" is not a widget node, so the first Text is "hello".
    val hello = widgets(root).first { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    val edited = original.apply(DocOp.SetProp(hello.handle, "text", PropValue.Lit("s", s = "hi"))).doc
    val merged = (WriteBack.attempt(src, edited, fileName = "S.kt", base = original) as? WriteBack.Outcome.Merged)?.text ?: error("refused")
    assertEquals(src.replace("Text(\"hello\")", "Text(\"hi\")"), merged)
  }

  private companion object {
    /**
     * Recorded from the first run (2026-12-09): both per-frame lambdas read as RawCode, so the editor shows them and keeps
     * their text but cannot edit them (MS4-29's "Must also read" in docs/MS4_PLAN.md). The reasons: `progress`'s Function0
     * value is not in the ED0 value table, and the `offset(…)` overloads the recognizer knows take no trailing lambda.
     */
    val EXPECTED_RAW = listOf(
      "LinearProgressIndicator(progress = { fill })",
      "Text(\"moved\", modifier = Modifier.offset { IntOffset(8, 4) })",
    )
  }
}
