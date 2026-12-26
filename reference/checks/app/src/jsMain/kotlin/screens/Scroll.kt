package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import checks.logic.FrameStats
import checks.logic.SLOW_MILLIS
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp

private const val ROWS = 200

/** A list that reads nothing: the guest hears of no scrolling. The baseline for the frame counters. */
@Composable
fun ScrollPlainScreen() {
  Screen("Scroll: Plain") {
    Opened()
    Rows(rememberLazyListState())
  }
}

/** A list whose position the guest reads and shows. With [slow], each new first row takes the guest 300 ms. */
@Composable
fun ScrollReportsScreen(slow: Boolean) {
  val listState = rememberLazyListState()
  Screen(if (slow) "Scroll: Reports, slow guest" else "Scroll: Reports", stats = remember { FrameStats() }) {
    if (slow) SlowPosition(listState) else Position(listState)
    Text("Look: when the list stops, the row named here must be the one at the top.")
    Opened()
    Rows(listState)
  }
}

@Composable
private fun Position(listState: LazyListState) {
  val state = LocalChecks.current
  state.work()
  Text("Position: row ${listState.firstVisibleItemIndex}, offset ${listState.firstVisibleItemScrollOffset} px")
}

@Composable
private fun SlowPosition(listState: LazyListState) {
  val state = LocalChecks.current
  var shown by remember { mutableStateOf("Position: row 0") }
  LaunchedEffect(listState) {
    snapshotFlow { listState.firstVisibleItemIndex }.collect {
      state.env.stall(SLOW_MILLIS)
      shown = "Position: row $it"
    }
  }
  Text(shown)
}

@Composable
private fun Opened() {
  val state = LocalChecks.current
  Text("Rows opened: ${state.rowOpens}, last: ${if (state.lastRow < 0) "none" else state.lastRow.toString()}")
  Text("Look: one tap on a still finger opens once, and opens the row you touched.")
}

@Composable
private fun Rows(listState: LazyListState) {
  val state = LocalChecks.current
  val nav = LocalNav.current
  LazyColumn(Modifier.fillMaxSize(), state = listState) {
    items(ROWS) { n ->
      Column(
        Modifier.fillMaxWidth().clickable {
          state.rowOpens++
          state.lastRow = n
          nav.navigate(Route.Row(n))
        },
      ) {
        Text("Row $n", Modifier.padding(16.dp))
        HorizontalDivider()
      }
    }
  }
}

@Composable
fun RowScreen(n: Int) {
  Screen("Row $n") {
    Text("Row $n opened")
  }
}
