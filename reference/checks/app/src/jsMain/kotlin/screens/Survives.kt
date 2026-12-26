package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.PrimaryTabRow
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp

/** An enum of the app's own: it needs no Saver. */
enum class SavedTab { First, Second, Third }

/**
 * A tab, a text, a counter and a scroll position that are saved (rememberSaveable, the list's state). One more counter is
 * plain `remember`: it reads 0 after the app was ended, which shows that it really was.
 */
@Composable
fun SurvivesScreen() {
  var tab by rememberSaveable { mutableStateOf(SavedTab.First) }
  var text by rememberSaveable { mutableStateOf("") }
  var kept by rememberSaveable { mutableIntStateOf(0) }
  var notKept by remember { mutableIntStateOf(0) }
  val list = rememberLazyListState()
  Screen("Survives a kill") {
    Column(Modifier.fillMaxSize().imePadding()) {
      PrimaryTabRow(selectedTabIndex = tab.ordinal) {
        SavedTab.entries.forEach { each -> Tab(selected = tab == each, onClick = { tab = each }, text = { Text(each.name) }) }
      }
      Text("Tab: ${tab.name}")
      TextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Kept text") })
      Button(
        onClick = {
          kept++
          notKept++
        },
      ) { Text("Count up") }
      Text("Kept: $kept, not kept: $notKept")
      Text(
        "Look: choose a tab, type, count, scroll the lines, press Home, run `adb shell am kill dev.keliver.sample`, " +
          "open again: this screen is back with the same tab, text, lines and Kept; \"not kept\" reads 0.",
      )
      LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
        items(100) { n -> Text("Line $n", Modifier.padding(12.dp)) }
      }
    }
  }
}
