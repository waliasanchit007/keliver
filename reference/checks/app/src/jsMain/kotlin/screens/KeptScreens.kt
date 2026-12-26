package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.keliver.compose.BackHandler
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.AlertDialog
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.SearchBar
import dev.keliver.compose.material3.SearchBarDefaults
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.rememberDrawerState
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A screen that back returns to is kept, with what was open on it: who takes each press. Each part counts the backs that did
 * something, so a press that nothing took shows as a number that did not grow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeptScreensScreen() {
  val state = LocalChecks.current
  val nav = LocalNav.current
  val scope = rememberCoroutineScope()
  val drawer = rememberDrawerState(DrawerValue.Closed)
  var query by remember { mutableStateOf("") }
  var expanded by remember { mutableStateOf(false) }
  var dialog by remember { mutableStateOf(false) }
  var sheet by remember { mutableStateOf(false) }
  // A drawer has no callback for closing: its state is watched.
  LaunchedEffect(drawer) {
    // currentValue: a drawer restored open reads isOpen false until the host's first report.
    var open = drawer.currentValue == DrawerValue.Open
    snapshotFlow { drawer.currentValue == DrawerValue.Open }.collect {
      if (open && !it) state.keptDrawerBacks++
      open = it
    }
  }
  ModalNavigationDrawer(
    drawerState = drawer,
    gesturesEnabled = drawer.isOpen,
    drawerContent = {
      ModalDrawerSheet(drawer) {
        Column(Modifier.padding(24.dp)) {
          Text("Backs taken here: ${state.keptDrawerBacks} (drawer)")
          Button(onClick = { nav.navigate(Route.KeptNext(KeptPart.Drawer)) }) { Text("Second screen from the drawer") }
          Text("Do not close the drawer by hand.")
        }
      }
    },
  ) {
    Screen("Back: kept screens") {
      Column(Modifier.fillMaxSize()) {
        SearchBar(
          inputField = {
            SearchBarDefaults.InputField(
              query = query,
              onQueryChange = { query = it },
              onSearch = {},
              expanded = expanded,
              onExpandedChange = { expanded = it },
              placeholder = { Text("Part 2: tap to expand the search") },
            )
          },
          expanded = expanded,
          onExpandedChange = {
            if (expanded && !it) state.keptSearchBacks++
            expanded = it
          },
        ) {
          Column(Modifier.padding(24.dp)) {
            Text("Backs taken here: ${state.keptSearchBacks} (search)")
            Button(onClick = { nav.navigate(Route.KeptNext(KeptPart.Search)) }) { Text("Second screen from the search") }
          }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          Text("Use the phone's back, not the ‹ Back button.")
          Text("Part 1, a drawer left open")
          Button(onClick = { scope.launch { drawer.open() } }) { Text("Open the drawer") }
          Text("Backs taken here: ${state.keptDrawerBacks} (drawer)")
          Text("Open the drawer. Tap Second screen. Do not close the drawer.")
          Text("Back once: you are here again at once. The drawer is still open.")
          Text("Back again: the drawer closes. The number grew by 2.")
          Text("Back again: you leave this screen. Then come back in.")
          Text("Part 2, a search bar left expanded")
          Text("Backs taken here: ${state.keptSearchBacks} (search)")
          Text("Tap the search bar above. Back once if a keyboard is up: only the keyboard goes.")
          Text("Tap Second screen. Back once: you are here again at once. The search is still expanded.")
          Text("Back again: the search closes. The number grew by 2.")
          Text("Back again: you leave this screen. Then come back in.")
          Text("Part 3, a draft in a dialog and in a sheet")
          Button(onClick = { dialog = true }) { Text("Draft dialog") }
          Button(onClick = { sheet = true }) { Text("Draft sheet") }
          Text("Backs taken here: ${state.keptDraftBacks} (dialog and sheet)")
          Text("Open each one. Type a text. Back once if a keyboard is up: only the keyboard goes.")
          Text("Back: it asks Discard the draft? and stays open. The number grows by 1.")
          Text("Tap Discard. Open it again and type nothing. Back: it closes. The number grows by 1.")
          Text("Part 4, the back swipe")
          Text("Do parts 1 to 3 again with the swipe: the back gesture on Android, the edge swipe on iPhone.")
          Text("First swipe slowly, stop in the middle and bring the finger back. Then let go.")
          Text("Nothing may stay half open, half moved or dimmed. No number grows. Then swipe all the way.")
        }
      }
    }
  }
  if (dialog) {
    var draft by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = {
        dialog = false
        state.keptDraftBacks++
      },
      title = { Text("A draft in a dialog") },
      text = {
        BackHandler(enabled = draft.isNotEmpty()) {
          asked = true
          state.keptDraftBacks++
        }
        Draft(draft, asked, { draft = it }) { dialog = false }
      },
      confirmButton = { TextButton(onClick = { dialog = false }) { Text("Close the draft dialog") } },
    )
  }
  if (sheet) {
    var draft by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf(false) }
    ModalBottomSheet(
      onDismissRequest = {
        sheet = false
        state.keptDraftBacks++
      },
      sheetState = rememberModalBottomSheetState(),
    ) {
      BackHandler(enabled = draft.isNotEmpty()) {
        asked = true
        state.keptDraftBacks++
      }
      Column(Modifier.fillMaxWidth().padding(24.dp)) {
        Draft(draft, asked, { draft = it }) { sheet = false }
        Button(onClick = { sheet = false }) { Text("Close the draft sheet") }
      }
    }
  }
}

/** The text of a draft, the count, and the question once back has asked it. */
@Composable
private fun Draft(
  text: String,
  asked: Boolean,
  onText: (String) -> Unit,
  onDiscard: () -> Unit,
) {
  val state = LocalChecks.current
  Column {
    Text("Backs taken here: ${state.keptDraftBacks} (dialog and sheet)")
    TextField(value = text, onValueChange = onText, modifier = Modifier.fillMaxWidth(), label = { Text("Type a draft") })
    if (asked && text.isNotEmpty()) {
      Text("Discard the draft?")
      TextButton(onClick = onDiscard) { Text("Discard") }
    }
  }
}

/** The screen over the one that is kept: the back that leaves it counts for the part that opened it. */
@Composable
fun KeptNextScreen(part: KeptPart) {
  val state = LocalChecks.current
  val nav = LocalNav.current
  DisposableEffect(Unit) {
    onDispose {
      if (Route.KeptNext(part) !in nav.backstack) {
        if (part == KeptPart.Drawer) state.keptDrawerBacks++ else state.keptSearchBacks++
      }
    }
  }
  Screen("Back: the second screen") {
    Column {
      Text("Back once: you must be on the first screen at once.")
      Text("With the swipe: stop in the middle and bring the finger back first. You stay here.")
    }
  }
}
