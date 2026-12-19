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
import kotlin.test.assertTrue

/**
 * MS4-29f (U71): a local `val` before a screen's root composable stays code (no node, no RawCode) and the root is the composable,
 * not a made-up wrapper. A `var` or a delegated local is still RawCode (it is state, not a value the editor may drop).
 */
class ValBeforeRootIngestTest {
  private fun source(vararg body: String): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.material3.Text",
      "",
      "@Composable",
      "fun S() {",
    ) + body.map { "  $it" } + listOf("}")
    ).joinToString("\n") + "\n"

  private fun recognize(src: String) = Recognizer.recognize("app/screens/S.kt", src, asComponent = true) ?: error("no screen")

  @Test fun aValBeforeTheRootIsCodeAndTheRootIsRecognised() {
    val src = source(
      "val greeting = \"Hello\"",
      "val limit = 3 * 4",
      "Column {",
      "  Text(\"Title\")",
      "  Text(\"Body\")",
      "}",
    )
    val rec = recognize(src)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    // The root is the Column itself (not a made-up wrapper), and the two Texts are its children.
    assertTrue(rec.root.type.contains(".Column#"), rec.root.type)
    assertEquals(false, rec.root.synthetic)
    assertEquals(2, widgets(rec.root).count { it.type.contains(".Text#") })
  }

  @Test fun uneditedIsByteForByteAndAnEditChangesOnlyItsBytes() {
    val src = source(
      "val greeting = \"Hello\"",
      "Column {",
      "  Text(\"Title\")",
      "}",
    )
    val rec = recognize(src)
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc, asComponent = true) as? WriteBack.Outcome.Merged)?.text ?: src)
    val text = widgets(rec.root).single { it.type.contains(".Text#") }
    val edited = doc.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "Heading"))).doc
    val outcome = WriteBack.attempt(src, edited, fileName = "S.kt", base = doc, asComponent = true)
    val out = outcome as? WriteBack.Outcome.Merged ?: error("not merged: $outcome")
    assertEquals(src.replace("\"Title\"", "\"Heading\""), out.text)
    // Undo gives the file back byte for byte.
    val undo = WriteBack.attempt(out.text, doc, fileName = "S.kt", base = edited, asComponent = true) as WriteBack.Outcome.Merged
    assertEquals(src, undo.text)
  }

  @Test fun aStateLocalIsStillRawCodeAndAUseOfAValIsRaw() {
    // `var` and a delegated local are state: RawCode (as before). A widget that READS a val stays RawCode too (the val is not a binding).
    val state = recognize(source("var count = 0", "Column { Text(\"x\") }"))
    assertTrue(state.rawReasons.any { "var count" in it }, state.rawReasons.toString())
    val delegated = recognize(source("val shown by lazy { 1 }", "Column { Text(\"x\") }"))
    assertTrue(delegated.rawReasons.isNotEmpty())
    val read = recognize(source("val greeting = \"Hello\"", "Column { Text(greeting) }"))
    assertTrue(read.rawReasons.any { "greeting" in it }, read.rawReasons.toString())
    assertEquals(1, raws(read.root).size)
    assertTrue(read.root.type.contains(".Column#"))
  }

  @Test fun aValAfterAComposableStaysVisibleSoNoMoveCanHideIt() {
    // [A, B, val g, C(g)]: moving C above `val g` would not compile, so `val g` must not be hidden (it is RawCode, and C reads it).
    val src = source("Text(\"A\")", "Text(\"B\")", "val g = \"g\"", "Text(g)")
    val rec = recognize(src)
    val kids = rec.root.children
    assertEquals(4, kids.size, kids.toString())
    val g = kids[2]
    assertTrue(g is DocNode.RawCode && "val g" in g.text, g.toString())
    // A val BEFORE the first composable is still hidden.
    val before = recognize(source("val g = \"g\"", "Text(\"A\")", "Text(\"B\")"))
    assertEquals(2, before.root.children.size)
  }

  @Test fun twoComposablesAfterAValKeepTheMadeUpRoot() {
    val src = source("val greeting = \"Hello\"", "Text(\"a\")", "Text(\"b\")")
    val rec = recognize(src)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(true, rec.root.synthetic)
    assertEquals(2, rec.root.children.size)
    assertTrue(rec.root.children.none { it is DocNode.RawCode })
  }
}
