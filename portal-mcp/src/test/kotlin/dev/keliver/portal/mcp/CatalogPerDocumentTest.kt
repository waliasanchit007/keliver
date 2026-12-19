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
package dev.keliver.portal.mcp

import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.WidgetCatalog
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocJson
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.UiDocument
import kotlin.test.Test
import kotlin.test.assertSame
import kotlinx.serialization.encodeToString

/** MS4-30 (MS4-53 precondition (b)): the MCP server types each relay document against the catalog of its own kind. */
class CatalogPerDocumentTest {
  private val generated = ComposeWidgetCatalog.parse(
    """{"group":"t","widgets":[{"name":"Text","guest":"dev.keliver.compose.material3.Text","tag":10,"params":[
      {"name":"text","kind":"string","type":"kotlin.String"}]}],"modifiers":[]}""",
  )

  private fun json(root: DocNode) = DocJson.encodeToString(UiDocument("s", root, Contract(), 0, 10))

  @Test fun aGeneratedScreenIsTypedByTheGeneratedCatalog() {
    val root = DocNode.Widget(Handle(1), "dev.keliver.compose.foundation.layout.Column#6", children = listOf(DocNode.Widget(Handle(2), "dev.keliver.compose.material3.Text#10")))
    assertSame(generated, Tools.decodeDocument(json(root), generated).catalog)
  }

  @Test fun aLegacyScreenIsTypedByTheLegacyCatalog() {
    val root = DocNode.Widget(Handle(1), "Column", children = listOf(DocNode.Widget(Handle(2), "Text")))
    assertSame(LegacyCatalog, Tools.decodeDocument(json(root), generated).catalog)
  }

  @Test fun aGeneratedScreenWithoutAServedCatalogIsNeverTypedByLegacy() {
    val root = DocNode.Widget(Handle(1), "dev.keliver.compose.material3.Text#10")
    assertSame(WidgetCatalog.Empty, Tools.decodeDocument(json(root), null).catalog)
  }

  /** No widget of either kind (a logic root alone): generated when the relay serves `/compose-catalog`, legacy when it does not. */
  private val emptyRoot = DocNode.Widget(Handle(1), "Condition")

  @Test fun anEmptyScreenIsGeneratedWhenTheRelayServesTheGeneratedCatalog() {
    assertSame(generated, Tools.decodeDocument(json(emptyRoot), generated).catalog)
  }

  @Test fun anEmptyScreenKeepsTheLegacyDefaultWithoutAServedCatalog() {
    assertSame(LegacyCatalog, Tools.decodeDocument(json(emptyRoot), null).catalog)
  }

  /** An app component's node type is `<guest fq>#<tag>` (a tagged generated guest), so a screen of only those is generated. */
  @Test fun aScreenOfOnlyAppComponentsIsGenerated() {
    val root = DocNode.Widget(Handle(1), "dev.keliver.legacy.recipes.StyledText#100")
    assertSame(generated, Tools.decodeDocument(json(root), generated).catalog)
  }
}
