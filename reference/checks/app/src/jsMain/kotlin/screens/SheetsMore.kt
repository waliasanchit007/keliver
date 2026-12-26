package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.BottomSheetScaffold
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.SearchBar
import dev.keliver.compose.material3.SearchBarDefaults
import dev.keliver.compose.material3.SheetState
import dev.keliver.compose.material3.SheetValue
import dev.keliver.compose.material3.SnackbarData
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Switch
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.rememberBottomSheetScaffoldState
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A sheet that keeps a draft, a scaffold with a sheet and snackbars of the app's own look, and a search bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetsMoreScreen() {
  val scope = rememberCoroutineScope()
  val scaffold = rememberBottomSheetScaffoldState()
  var draft by remember { mutableStateOf("half a letter") }
  var open by remember { mutableStateOf(false) }
  var second by remember { mutableStateOf(false) }
  var undone by remember { mutableStateOf("") }
  var query by remember { mutableStateOf("") }
  var searched by remember { mutableStateOf("nothing") }
  var expanded by remember { mutableStateOf(false) }
  val sheet = rememberModalBottomSheetState(
    skipPartiallyExpanded = true,
    confirmValueChange = { it != SheetValue.Hidden || draft.isEmpty() },
  )
  Screen("Sheets: more") {
    BottomSheetScaffold(
      scaffoldState = scaffold,
      sheetContent = { Text("The scaffold's sheet: drag it up and down.", Modifier.height(160.dp).padding(16.dp)) },
      snackbarHost = { host -> SnackbarHost(host) { data -> OwnSnackbar(data) } },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(padding)) {
        // Not in the scrolling column: an open search bar is as high as it may be, and there that has no end (Compose throws).
        SearchBar(
          inputField = {
            SearchBarDefaults.InputField(
              query = query,
              onQueryChange = { query = it },
              onSearch = {
                searched = it
                expanded = false
              },
              expanded = expanded,
              onExpandedChange = { expanded = it },
              placeholder = { Text("Search items") },
            )
          },
          expanded = expanded,
          onExpandedChange = { expanded = it },
        ) {
          Text("Results for \"$query\"", Modifier.padding(16.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
          Button(onClick = { open = true }) { Text("Open the draft sheet") }
          Text("Draft: \"$draft\", the sheet is ${if (open) "open" else "closed"}")
          Text(
            "Look: with a draft, swiping down and the scrim leave the sheet open; after Discard each closes it. " +
              "Back closes it with a draft too: Compose calls onDismissRequest whatever confirmValueChange said.",
          )
          Button(
            onClick = {
              undone = ""
              for (item in 1..2) {
                scope.launch {
                  val answer = scaffold.snackbarHostState.showSnackbar("Item deleted", "Undo").name
                  undone += " item $item: $answer."
                }
              }
            },
          ) { Text("Delete two") }
          Text("Answers:$undone")
          Text("Look: two \"Item deleted\" snackbars, one after the other; each Undo answers for its own item.")
          Text("Searched: $searched")
        }
      }
    }
  }
  if (open) {
    // Two places for one sheet: the switch moves the same state from one to the other.
    val form = @Composable { name: String ->
      DraftForm(name, draft, second, onDraft = { draft = it }, onSecond = { second = it }, sheet = sheet)
    }
    if (second) {
      ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) { form("Sheet B") }
    } else {
      ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet) { form("Sheet A") }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftForm(
  name: String,
  draft: String,
  second: Boolean,
  onDraft: (String) -> Unit,
  onSecond: (Boolean) -> Unit,
  sheet: SheetState,
) {
  Column(Modifier.fillMaxWidth().padding(24.dp)) {
    Text("$name, ${sheet.currentValue.name}. Draft: \"$draft\"")
    Button(onClick = { onDraft("") }) { Text("Discard") }
    Button(onClick = { onDraft("half a letter") }) { Text("Write a draft") }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text("The other sheet ")
      Switch(checked = second, onCheckedChange = onSecond)
    }
  }
}

@Composable
private fun OwnSnackbar(data: SnackbarData) {
  Surface(Modifier.fillMaxWidth().padding(12.dp), color = Color(0xFF204060), contentColor = Color.White) {
    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("${data.visuals.message} ")
      Button(onClick = { data.performAction() }) { Text(data.visuals.actionLabel.orEmpty()) }
      Button(onClick = { data.dismiss() }, modifier = Modifier.padding(start = 8.dp)) { Text("Close") }
    }
  }
}
