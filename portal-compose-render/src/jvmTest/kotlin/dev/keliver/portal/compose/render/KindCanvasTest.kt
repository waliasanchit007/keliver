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

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.Recognizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 B2 (S9): the canvas draws a kind's screen with a sample route bound: the data branch of `if (route == null)`, with
 * `route?.title ?: ""` reading the mock of `title`. keliver-nav is not on the editor's wasm route, so the kind's own
 * `samples` are not read here: the mocks are the preview's (see the PR's cost for reading them).
 */
class KindCanvasTest {
  private val source = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.material3.Text
    import dev.keliver.nav.KeliverNavKind

    val OrderKind = KeliverNavKind.simple<Route, Route.Detail>(id = "order", match = { it as? Route.Detail }) { route -> OrderScreen(route) }

    @Composable
    fun OrderScreen(route: Route.Detail?) {
      Column {
        Text(text = route?.title ?: "")
        if (route == null) {
          Text(text = "Loading")
        } else {
          Text(text = route.title)
        }
      }
    }
  """.trimIndent() + "\n"

  @Test fun theCanvasDrawsTheDataBranchWithTheBoundFieldsAndReportsNothing() {
    val rec = Recognizer.recognize("app/screens/OrderScreen.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    val problems = mutableListOf<String>()
    val wire = GuestWire {
      ComposeCanvas(rec.root, testEnv(bind = { if (it == "title") "Order 17" else null }, problem = { problems += it }))
    }
    val text = wire.take()
    wire.cancel()
    assertEquals(emptyList(), problems)
    assertTrue("Order 17" in text, text)
    // The data branch is drawn: its bound `route.title` shows the same mock; the shell's "Loading" is not.
    assertTrue("Loading" !in text && text.split("Order 17").size == 3, text)
    assertTrue(rec.root is DocNode.Widget)
  }
}
