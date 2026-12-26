@file:OptIn(ExperimentalKeliverNavApi::class)

package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import checks.logic.SLOW_MILLIS
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.material3.CircularProgressIndicator
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavDataArrives
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.core.revealsPrepared
import kotlinx.coroutines.delay

private const val ITEMS = 100
private const val SLOW_ITEM_MILLIS = 1_500L

/**
 * The item whose data takes [SLOW_ITEM_MILLIS] to arrive: a kind, so that the list prepares it and the tap shows its
 * "Loading" at once (the host's reveal, with its "Dismiss" action for screen readers). Opt-in: an ordinary screen needs none of this.
 */
val SlowItemKind: KeliverNavKind<Route, Route.SlowItem> = KeliverNavKind.simple<Route, Route.SlowItem>(
  id = "slow-item",
  dataArrives = KeliverNavDataArrives.Fetch,
  samples = listOf(Route.SlowItem(1), Route.SlowItem(2)),
) { route ->
  SlowItemScreen(route?.n)
}

/** The list's entry [index]: the slow item's row, then the items. */
private fun entryName(index: Int): String = if (index <= 0) "\"Open the slow item\"" else "Item ${index - 1}"

@Composable
fun ItemsScreen() {
  val state = LocalChecks.current
  val nav = LocalNav.current
  val listState = rememberLazyListState()
  Screen("List") {
    Text("Items opened: ${state.itemOpens}")
    // No verdict: the app hears where the list is only when the host says so, so whether the list really kept its place
    // only the eyes can tell.
    val left = state.listIndexAtOpen
    Text(
      "List keeps its place: look, after back the top entry must be the one you left" +
        if (left < 0) "." else " (the app was last told ${entryName(left)}).",
    )
    Text("Now the app is told: ${entryName(listState.firstVisibleItemIndex)}")
    fun open(route: Route) {
      state.itemOpens++
      state.listIndexAtOpen = listState.firstVisibleItemIndex
      nav.navigate(route)
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
      item {
        Text(
          "Open the slow item",
          Modifier.fillMaxWidth().clickable { open(Route.SlowItem(1)) }.revealsPrepared(SlowItemKind).padding(16.dp),
        )
        HorizontalDivider()
      }
      items(ITEMS) { n ->
        Column(Modifier.fillMaxWidth().clickable { open(Route.Item(n)) }) {
          Text("Item $n", Modifier.padding(16.dp))
          HorizontalDivider()
        }
      }
    }
    KeliverNavPrepare(nav, SlowItemKind)
  }
}

@Composable
fun ItemScreen(n: Int) {
  val state = LocalChecks.current
  var text by remember(n) { mutableStateOf<String?>(null) }
  LaunchedEffect(n) {
    if (state.slow) delay(SLOW_MILLIS)
    text = "The details of item $n"
  }
  Screen("Item $n") {
    Text(text ?: "Loading item $n")
  }
}

@Composable
private fun SlowItemScreen(n: Int?) {
  var text by remember(n) { mutableStateOf<String?>(null) }
  LaunchedEffect(n) {
    if (n != null) {
      delay(SLOW_ITEM_MILLIS)
      text = "The details of slow item $n"
    }
  }
  Screen("Slow item") {
    val shown = text
    Text("Look: \"Loading\" must show at your tap, with no blank frame before it.")
    if (shown == null) {
      CircularProgressIndicator()
      Text("Loading")
    } else {
      Text(shown)
    }
  }
}
