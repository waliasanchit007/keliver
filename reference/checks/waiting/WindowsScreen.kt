package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.window.Dialog
import dev.keliver.compose.ui.window.Popup

/** Sheet step I3: swipe back with a dialog open. The page underneath stays. */
@Composable
fun WindowsScreen() {
  var dialog by remember { mutableStateOf(false) }
  var popup by remember { mutableStateOf(false) }
  Screen("Dialog and Popup") {
    Column {
      Button(onClick = { dialog = true }) { Text("Open a Dialog") }
      Button(onClick = { popup = !popup }) { Text("Toggle a Popup") }
      if (dialog) {
        Dialog(onDismissRequest = { dialog = false }) {
          Surface { Button(onClick = { dialog = false }) { Text("Close the dialog") } }
        }
      }
      if (popup) {
        Popup(onDismissRequest = { popup = false }) {
          Surface { Text("A popup") }
        }
      }
    }
  }
}
