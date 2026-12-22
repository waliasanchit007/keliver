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

import dev.keliver.portal.ingest.ComposeFixtures.raws
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B2 (S9, the simple half): what the editor does with a `KeliverNavKind.simple` kind. The tests of the
 * first commit pin what the editor did BEFORE this change; the next commit changes them to what it does now.
 */
class KindIngestTest {
  private val header = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.material3.Text
    import dev.keliver.nav.KeliverNavKind

  """.trimIndent() + "\n\n"

  /** Shape (i): a screen taking `route: Route.Detail?`. */
  private val routeScreen = header + """
    @Composable
    fun OrderScreen(route: Route.Detail?) {
      Column {
        Text(text = route?.id)
        Text(text = route?.title ?: "")
        if (route == null) Skeleton() else Body(route)
      }
    }
  """.trimIndent() + "\n"

  /** Shape (ii): a file with a kind declaration, a helper composable first, then the kind's screen. */
  private val declFile = header + """
    val OrderKind = KeliverNavKind.simple<Route, Route.Detail>(
      id = "order",
      match = { it as? Route.Detail },
      paneTitle = { "Order" },
    ) { route -> OrderScreen(route) }

    @Composable
    fun Helper() {
      Column { Text("helper") }
    }

    @Composable
    fun OrderScreen(route: Route.Detail?) {
      Column { Text("x") }
    }
  """.trimIndent() + "\n"

  /** Shape (iii): the host's content lambda calls `OrderKind.Destination(route)`. */
  private val hostFile = """
    package app

    import androidx.compose.runtime.Composable

    @Composable
    fun App(controller: Any) {
      KeliverNavHost(controller) { route ->
        when (route) {
          is Route.Detail -> OrderKind.Destination(route)
        }
      }
    }
  """.trimIndent() + "\n"

  @Test fun todayTheNullSafeReadsAndTheShellBranchAreRawCode() {
    val rec = Recognizer.recognize("app/screens/OrderScreen.kt", routeScreen) ?: error("no screen")
    assertEquals(3, raws(rec.root).size)
  }

  @Test fun todayTheDeclarationIsInvisibleAndTheFirstComposableIsTheScreen() {
    val rec = Recognizer.recognize("app/screens/OrderKind.kt", declFile) ?: error("no screen")
    assertEquals("Helper", rec.screenName)
  }

  @Test fun todayTheHostsDestinationCallIsOneRawCode() {
    val rec = Recognizer.recognize("app/App.kt", hostFile) ?: error("no screen")
    assertEquals(1, raws(rec.root).size)
  }
}
