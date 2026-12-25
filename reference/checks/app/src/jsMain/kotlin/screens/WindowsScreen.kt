package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import checks.logic.Verdict
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DropdownMenu
import dev.keliver.compose.material3.DropdownMenuItem
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.DpOffset
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.window.Dialog
import dev.keliver.compose.ui.window.Popup
import dev.keliver.compose.ui.window.PopupProperties

/** A Dialog with a text field, a menu placed with an offset, and a Popup: each a window of its own on the host. */
@Composable
fun WindowsScreen() {
  var dialog by remember { mutableStateOf(false) }
  var popup by remember { mutableStateOf(false) }
  var menu by remember { mutableStateOf(false) }
  var picked by remember { mutableStateOf("nothing") }
  var behind by remember { mutableStateOf("") }
  var inDialog by remember { mutableStateOf("") }
  var behindTyped by remember { mutableStateOf(false) }
  Screen("Windows") {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
      TextField(
        value = behind,
        onValueChange = {
          if (dialog) behindTyped = true
          behind = it
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Behind the dialog") },
      )
      Button(onClick = { dialog = true }) { Text("Open a Dialog") }
      LookLine(
        "Field in a dialog",
        if (behindTyped) Verdict.FAIL else Verdict.WAITING,
        "the keyboard must write into the dialog only; behind holds \"$behind\", the dialog holds \"$inDialog\".",
      )
      Box {
        Button(onClick = { menu = true }) { Text("Open the menu") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, offset = DpOffset(48.dp, 0.dp)) {
          for (choice in listOf("First choice", "Second choice")) {
            DropdownMenuItem(
              text = { Text(choice) },
              onClick = {
                picked = choice
                menu = false
              },
            )
          }
        }
      }
      Text("Picked: $picked")
      Text("Look: the menu opens 48 dp to the right of its button's left edge, over the screen, and closes on a tap outside.")
      Button(onClick = { popup = !popup }) { Text("Toggle a Popup") }
      Text("Look: \"A popup\" shows over the screen; back or a tap outside closes it.")
      if (popup) {
        Popup(onDismissRequest = { popup = false }, properties = PopupProperties(focusable = true)) {
          Surface { Text("A popup", Modifier.padding(16.dp)) }
        }
      }
      if (dialog) {
        Dialog(onDismissRequest = { dialog = false }) {
          Surface {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
              TextField(value = inDialog, onValueChange = { inDialog = it }, label = { Text("In the dialog") })
              Button(onClick = { dialog = false }) { Text("Close the dialog") }
            }
          }
        }
      }
    }
  }
}
