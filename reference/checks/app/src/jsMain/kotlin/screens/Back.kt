package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.AlertDialog
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.rememberDrawerState
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** How many "Back" screens stack on the menu. */
const val BACK_SCREENS = 3

/**
 * Screens 1 to [BACK_SCREENS], one on the other, each with what back can meet: a dialog, a sheet, a drawer and the keyboard.
 * A screen that back leaves while one of them is open says FAIL; the rest, what moved, only the person sees.
 */
@Composable
fun BackScreen(level: Int) {
  val state = LocalChecks.current
  val nav = LocalNav.current
  val scope = rememberCoroutineScope()
  val drawer = rememberDrawerState(DrawerValue.Closed)
  var dialog by remember { mutableStateOf(false) }
  var sheet by remember { mutableStateOf(false) }
  var text by rememberSaveable { mutableStateOf("") }
  DisposableEffect(Unit) {
    onDispose {
      // Also disposed when it is only covered and not kept: that is not a back.
      if (Route.Back(level) !in nav.backstack) {
        val open = listOfNotNull("dialog".takeIf { dialog }, "sheet".takeIf { sheet }, "drawer".takeIf { drawer.isOpen })
        state.lastBack = if (open.isEmpty()) "screen $level left" else "FAIL: screen $level left with its ${open.joinToString()} open"
      }
    }
  }
  ModalNavigationDrawer(
    drawerState = drawer,
    gesturesEnabled = drawer.isOpen,
    drawerContent = {
      ModalDrawerSheet(drawer) {
        Text("A drawer", Modifier.padding(24.dp))
        Text("Back closes it, not the screen.", Modifier.padding(horizontal = 24.dp))
      }
    },
  ) {
    Screen("Back, screen $level of $BACK_SCREENS") {
      Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        val last = state.lastBack
        Text(if (last.startsWith("FAIL")) "Last back: $last" else "Last back: look, $last.")
        if (level < BACK_SCREENS) {
          Button(onClick = { nav.navigate(Route.Back(level + 1)) }) { Text("Go deeper") }
        }
        Button(onClick = { dialog = true }) { Text("Back dialog") }
        Button(onClick = { sheet = true }) { Text("Back sheet") }
        Button(onClick = { scope.launch { drawer.open() } }) { Text("Back drawer") }
        TextField(
          value = text,
          onValueChange = { text = it },
          modifier = Modifier.fillMaxWidth(),
          label = { Text("Tap for the keyboard") },
        )
        Text("Two quick swipes: look, from screen 3 you land on screen 1; from screen 1 the second leaves the app (Android 16 may ignore it).")
        Text("Cancelled swipe: look, swipe and bring the finger back: this screen stays and nothing changes.")
        Text("Dialog, sheet, drawer: look, back closes only that one, and no dimming is left.")
        Text("Keyboard: look, the first back hides the keyboard, this screen and its text stay.")
        Text("Push and swipe at once: look, tap Go deeper and swipe immediately: note whether you stay (the system may go home).")
      }
    }
  }
  if (dialog) {
    AlertDialog(
      onDismissRequest = {
        dialog = false
        state.lastBack = "the dialog closed, screen $level stayed"
      },
      title = { Text("Back, dialog") },
      text = { Text("Swipe back now.") },
      confirmButton = { TextButton(onClick = { dialog = false }) { Text("Close it") } },
    )
  }
  if (sheet) {
    ModalBottomSheet(
      onDismissRequest = {
        sheet = false
        state.lastBack = "the sheet closed, screen $level stayed"
      },
      sheetState = rememberModalBottomSheetState(),
    ) {
      Column(Modifier.fillMaxWidth().padding(24.dp)) {
        Text("Back, sheet: swipe back now.")
        Button(onClick = { sheet = false }) { Text("Close it") }
      }
    }
  }
}
