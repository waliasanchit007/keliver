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
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-17i (KNOWN_BUGS U49): `Modifier.semantics { … }`, `clearAndSetSemantics { … }` and `testTag(…)` ingest with 0 RawCode, the
 * block kept as the recorded commands the device receives, and write back byte-for-byte when nothing in them changed.
 */
class SemanticsIngestTest {
  private fun source(vararg modifiers: String, imports: List<String> = emptyList()): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.ui.Modifier",
      "import dev.keliver.compose.ui.platform.testTag",
      "import dev.keliver.compose.ui.semantics.clearAndSetSemantics",
      "import dev.keliver.compose.ui.semantics.contentDescription",
      "import dev.keliver.compose.ui.semantics.heading",
      "import dev.keliver.compose.ui.semantics.semantics",
      "import dev.keliver.compose.ui.semantics.stateDescription",
      "import dev.keliver.compose.ui.semantics.traversalIndex",
    ) + imports.map { "import $it" } + listOf("", "@Composable", "fun S() {", "  Column {") +
      modifiers.map { "    $it" } + listOf("  }", "}")
    ).joinToString("\n") + "\n"

  private fun read(source: String) = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")

  private fun textWith(modifier: String) = "Text(\"hello\", modifier = $modifier)"

  @Test fun aContentDescriptionBlockIngestsWithNoRawCode() {
    val rec = read(source(textWith("Modifier.semantics { contentDescription = \"x\" }")))
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val text = widgets(rec.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    assertEquals(PropValue.Lit("b", b = true), text.modifiers["0:semantics#511"])
    assertEquals(
      PropValue.Lit("c", s = """[{"c":920,"a":{"contentDescription":"x"}}]"""),
      text.modifiers["0:semantics#511.properties"],
    )
  }

  @Test fun theBlocksSettersAndFunctionsAreKeptInOrderAsTheDeviceRecordsThem() {
    val rec = read(
      source(
        textWith("Modifier.semantics(mergeDescendants = true) { heading(); stateDescription = \"on\"; traversalIndex = 1f }"),
      ),
    )
    assertEquals(emptyList(), rec.rawReasons)
    val text = widgets(rec.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    assertEquals(PropValue.Lit("b", b = true), text.modifiers["0:semantics#511.mergeDescendants"])
    assertEquals(
      PropValue.Lit("c", s = """[{"c":946},{"c":939,"a":{"stateDescription":"on"}},{"c":945,"a":{"traversalIndex":1.0}}]"""),
      text.modifiers["0:semantics#511.properties"],
    )
  }

  @Test fun aMultiLineBlockAndClearAndSetSemanticsAndTestTagIngest() {
    val rec = read(
      source(
        "Text(",
        "  \"hello\",",
        "  modifier = Modifier",
        "    .testTag(\"greeting\")",
        "    .clearAndSetSemantics {",
        "      contentDescription = \"Greeting\"",
        "      heading()",
        "    },",
        ")",
      ),
    )
    assertEquals(emptyList(), rec.rawReasons)
    val text = widgets(rec.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    assertEquals("greeting", (text.modifiers["0:testTag#511.tag"] as PropValue.Lit).s)
    assertEquals(
      PropValue.Lit("c", s = """[{"c":920,"a":{"contentDescription":"Greeting"}},{"c":946}]"""),
      text.modifiers["1:clearAndSetSemantics#511.properties"],
    )
  }

  @Test fun aCallbackMemberOrAReadStaysRawCodeWithTheReasonOfItsStatement() {
    val callback = read(source(textWith("Modifier.semantics { onClick { true } }")))
    assertEquals(1, raws(callback.root).size)
    assertTrue("onClick" in callback.rawReasons.single() && "semantics" in callback.rawReasons.single(), callback.rawReasons.single())
    val nonLiteral = read(source("val name = \"x\"", textWith("Modifier.semantics { contentDescription = name }")))
    // The `val` is its own row; the Text with the unreadable value is the other.
    assertEquals(2, raws(nonLiteral.root).size, "${nonLiteral.rawReasons}")
    assertTrue(nonLiteral.rawReasons.any { "contentDescription = name" in it }, "${nonLiteral.rawReasons}")
  }

  @Test fun aSemanticsScreenRoundTripsByteForByteAndAnEditToAnotherPropertyIsSurgical() {
    val src = source(
      "Text(\"hello\", modifier = Modifier.semantics { contentDescription = \"x\"; heading() })",
    )
    val rec = read(src)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val text = widgets(rec.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    // No change: the surgical write-back changes nothing.
    val same = WriteBack.attempt(src, original, fileName = "S.kt", base = original)
    assertEquals(src, (same as? WriteBack.Outcome.Merged)?.text ?: src)
    // Another property of the node: the block is untouched, byte for byte.
    val edited = original.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "hi"))).doc
    val merged = (WriteBack.attempt(src, edited, fileName = "S.kt", base = original) as? WriteBack.Outcome.Merged)?.text ?: error("refused")
    assertEquals(src.replace("Text(\"hello\"", "Text(\"hi\""), merged)
  }

  @Test fun aChangedBlockIsSpelledBackFromItsRecordedCommands() {
    // The source does not import `heading`: the spelled-back block needs it, so the write-back must add the import.
    val src = source(textWith("Modifier.semantics { contentDescription = \"x\" }"))
      .replace("import dev.keliver.compose.ui.semantics.heading\n", "")
    val rec = read(src)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val text = widgets(rec.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    val changedJson = """[{"c":920,"a":{"contentDescription":"y \"quoted\""}},{"c":946}]"""
    val changed = PropValue.Lit("c", s = changedJson)
    val edited = original.apply(DocOp.SetModifier(text.handle, "0:semantics#511.properties", changed)).doc
    val outcome = WriteBack.attempt(src, edited, fileName = "S.kt", base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
    val expected = src
      .replace("Modifier.semantics { contentDescription = \"x\" }", "Modifier.semantics { contentDescription = \"y \\\"quoted\\\"\"; heading() }")
      .replace(
        "import dev.keliver.compose.ui.semantics.contentDescription\n",
        "import dev.keliver.compose.ui.semantics.contentDescription\nimport dev.keliver.compose.ui.semantics.heading\n",
      )
    assertEquals(expected, merged)
    // And the result reads back into the same commands.
    val again = read(merged)
    assertEquals(emptyList(), again.rawReasons)
    val back = widgets(again.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    assertEquals(Json.parseToJsonElement(changedJson), Json.parseToJsonElement((back.modifiers["0:semantics#511.properties"] as PropValue.Lit).s!!))
  }

  @Test fun spellingARecordedBlockReadsBackAsTheSameCommands() {
    val json = """[{"c":920,"a":{"contentDescription":"a \"b\""}},{"c":936,"a":{"role":0}},{"c":945,"a":{"traversalIndex":2.5}},{"c":946},{"c":954,"a":{"description":"bad"}}]"""
    val spelled = SemanticsBlocks.spell(json)
    assertEquals(
      """{ contentDescription = "a \"b\""; role = Role.Button; traversalIndex = 2.5f; heading(); error("bad") }""",
      spelled.text,
    )
    val lambda = PsiEnv.factory.createExpression("Modifier.semantics ${spelled.text}")
    val block = (lambda as org.jetbrains.kotlin.psi.KtDotQualifiedExpression).selectorExpression as org.jetbrains.kotlin.psi.KtCallExpression
    val read = SemanticsBlocks.read(block.lambdaArguments.single().getLambdaExpression()!!) as ComposeValues.Read.Ok
    assertEquals(Json.parseToJsonElement(json), Json.parseToJsonElement(read.json))
    assertTrue("dev.keliver.compose.ui.semantics.Role" in spelled.imports)
  }

  /** The table's tags are the values lock's: a lock change cannot make the editor read one setter as another. */
  @Test fun everyTableEntryMatchesTheValuesLocksTag() {
    val lock = Json.parseToJsonElement(File(System.getProperty("dev.keliver.portal.valuesLock")).readText()).jsonObject
    val scopes = lock.getValue("scopes").jsonObject
    val prefix = "androidx.compose.ui.semantics.SemanticsPropertyReceiver#"
    fun tagOf(key: (String) -> Boolean): Int? = scopes.entries.firstOrNull { key(it.key) }?.value?.let { (it as JsonObject).getValue("tag").jsonPrimitive.int }
    for (s in SemanticsBlocks.setters) assertEquals(s.tag, tagOf { it == "$prefix${s.name}=" }, "setter ${s.name}")
    for (f in SemanticsBlocks.functions) assertEquals(f.tag, tagOf { it.startsWith("$prefix${f.name}(") }, "function ${f.name}")
  }

  @Test fun aPlainScreenWithoutSemanticsKeepsItsReading() {
    val rec = read(source("Text(\"hello\", modifier = Modifier)"))
    assertEquals(emptyList(), rec.rawReasons)
    assertTrue(widgets(rec.root).single { it.type.startsWith("dev.keliver.compose.material3.Text#") }.modifiers.keys.none { "semantics" in it })
    assertTrue(DocNode.Widget::class.java.name.isNotEmpty())
  }
}
