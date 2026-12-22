package dev.keliver.portal.ingest

import dev.keliver.portal.ingest.ComposeFixtures.raws
import kotlin.test.Test

class KindProbeTest {
  private fun show(tag: String, name: String, src: String) {
    val rec = Recognizer.recognize(name, src)
    println("PROBE " + tag + " rec=" + (rec != null) + " screen=" + rec?.screenName + " raws=" + rec?.let { raws(it.root).size } + " reasons=" + rec?.rawReasons)
    rec?.let { println("PROBE " + tag + " root=" + it.root) }
  }

  @Test fun probe() {
    val decl = """
      package app.screens

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.foundation.layout.Column
      import dev.keliver.compose.material3.Text
      import dev.keliver.nav.KeliverNavKind

      val OrderKind = KeliverNavKind.simple<Route, Route.Detail>(
        id = "order",
        match = { it as? Route.Detail },
        paneTitle = { "Order" },
        samples = listOf(Route.Detail(1, "A")),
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
    show("decl", "app/screens/OrderKind.kt", decl)
    val host = """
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
    show("host", "app/App.kt", host)
  }
}
