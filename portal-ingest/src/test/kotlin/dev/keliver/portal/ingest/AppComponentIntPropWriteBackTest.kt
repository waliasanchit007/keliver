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
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-32 slice 3b, the reference app's D2 step: an app component whose `fontSize` is an Int (the StyledText recipe,
 * `fontSize: Int`). Its guest is `dev.keliver.legacy.recipes.StyledText#100`, not under `dev.keliver.compose.`: write-back
 * must still treat it as a catalog (generated) widget. It used to take the legacy path, whose result re-read differently
 * ("its properties would read differently", D2 on PR #481). The route now edits it with an Int literal (`"i"`); a
 * TextUnit wire literal (`"c"`, `"30sp"`, what the route posted for the generated Text this edit used to target) is
 * refused outright, not spelled wrongly.
 */
class AppComponentIntPropWriteBackTest {
  private val styledText = """
    {"group": "app-components", "widgets": [
      {"name": "StyledText", "compose": "legacy.recipes.StyledText", "guest": "dev.keliver.legacy.recipes.StyledText", "palette": "legacy.recipes", "tag": 100, "schemaClass": "GenStyledText1", "params": [
        {"name": "text", "kind": "string", "type": "kotlin.String"},
        {"name": "modifier", "kind": "modifier"},
        {"name": "fontSize", "kind": "int", "type": "kotlin.Int", "default": "14", "defaultCase": "literal"},
        {"name": "bold", "kind": "boolean", "type": "kotlin.Boolean", "default": "false", "defaultCase": "literal"}
      ]}
    ], "modifiers": []}
  """

  private val source = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.legacy.recipes.StyledText

    @Composable
    fun InboxScreen(b: InboxScreenBindings) {
      Column {
        StyledText(
          text = "Inventory",
          fontSize = 28,
          bold = true,
        )
      }
    }

    interface InboxScreenBindings {
      fun noop()
    }
  """.trimIndent().let { "$it\n" }

  private val catalog by lazy { ComposeCatalog.parse(ComposeFixtures.gateAJson, styledText) }

  private fun base(): UiDocument = ComposeIngest.with(catalog) {
    val rec = Recognizer.recognize("app/screens/InboxScreen.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    UiDocument("inbox", rec.root, rec.contract, version = 0, nextHandle = 1000)
  }

  private fun edit(fontSize: PropValue): WriteBack.Outcome = ComposeIngest.with(catalog) {
    val d0 = base()
    val st = widgets(d0.root).single { it.type.endsWith("StyledText#100") }
    val applied = d0.applyBatch(
      listOf(
        DocOp.SetProp(st.handle, "text", PropValue.Lit("s", s = "Stockroom")),
        DocOp.SetProp(st.handle, "fontSize", fontSize),
      ),
    ).let { it.result ?: error(it.error!!) }
    WriteBack.attempt(source, applied.doc, fileName = "InboxScreen.kt", base = d0)
  }

  @Test fun anIntLiteralOnAnIntParameterIsWrittenSurgically() {
    val o = edit(PropValue.Lit("i", i = 30))
    val merged = (o as? WriteBack.Outcome.Merged ?: throw AssertionError("not written: $o")).text
    assertEquals(source.replace("\"Inventory\"", "\"Stockroom\"").replace("fontSize = 28", "fontSize = 30"), merged)
  }

  @Test fun aTextUnitLiteralOnAnIntParameterIsRefused() {
    val o = edit(PropValue.Lit("c", s = "\"30sp\""))
    assertTrue(o is WriteBack.Outcome.NotSurgical, "refused, not written: $o")
    assertTrue("no spelling for kotlin.Int" in (o as WriteBack.Outcome.NotSurgical).reason, o.reason)
  }
}
