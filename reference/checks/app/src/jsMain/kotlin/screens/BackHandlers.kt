package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.BackHandler
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.SearchBar
import dev.keliver.compose.material3.SearchBarDefaults
import dev.keliver.compose.material3.Switch
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberDrawerState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A `BackHandler` inside a drawer's sheet and inside an expanded search bar: it comes before the widget's own back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackHandlersScreen() {
  val scope = rememberCoroutineScope()
  val drawer = rememberDrawerState(DrawerValue.Closed)
  var handle by remember { mutableStateOf(true) }
  var inDrawer by remember { mutableIntStateOf(0) }
  var inSearch by remember { mutableIntStateOf(0) }
  var query by remember { mutableStateOf("") }
  var expanded by remember { mutableStateOf(false) }
  ModalNavigationDrawer(
    drawerState = drawer,
    gesturesEnabled = drawer.isOpen,
    drawerContent = {
      ModalDrawerSheet(drawer) {
        // The sheet is composed while the drawer is closed too, as in Compose: only an open drawer handles back.
        BackHandler(enabled = handle && drawer.isOpen) { inDrawer++ }
        Column(Modifier.padding(24.dp)) {
          Text("Drawer, back handled $inDrawer times")
          HandlerSwitch(handle) { handle = it }
        }
      }
    },
  ) {
    Screen("Back: handlers") {
      Column(Modifier.fillMaxSize()) {
        Button(onClick = { scope.launch { drawer.open() } }) { Text("Open the drawer") }
        Text("Back handled: drawer $inDrawer, search $inSearch")
        Text("Look: as in Compose, switch on: back counts and it stays open; off: back closes it, the next back leaves.")
        SearchBar(
          inputField = {
            SearchBarDefaults.InputField(
              query = query,
              onQueryChange = { query = it },
              onSearch = { expanded = false },
              expanded = expanded,
              onExpandedChange = { expanded = it },
              placeholder = { Text("Tap to expand the search") },
            )
          },
          expanded = expanded,
          onExpandedChange = { expanded = it },
        ) {
          BackHandler(enabled = handle) { inSearch++ }
          Column(Modifier.padding(24.dp)) {
            Text("Search, back handled $inSearch times")
            HandlerSwitch(handle) { handle = it }
          }
        }
      }
    }
  }
}

@Composable
private fun HandlerSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text("Back handler on ")
    Switch(checked = on, onCheckedChange = onChange)
  }
}
