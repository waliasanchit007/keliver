package checks.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType
import dev.keliver.compose.ui.platform.LocalHapticFeedback
import dev.keliver.compose.ui.platform.LocalSoftwareKeyboardController
import dev.keliver.compose.ui.platform.LocalUriHandler

/** A link from a button, hiding the keyboard, a haptic: all by the platform locals. */
@Composable
fun PlatformScreen() {
  val uris = LocalUriHandler.current
  val keyboard = LocalSoftwareKeyboardController.current
  val haptics = LocalHapticFeedback.current
  Screen("Platform") {
    Column {
      Button(onClick = { uris.openUri("https://example.com") }) { Text("Open example.com") }
      TextField(value = "", onValueChange = {}, label = { Text("Focus me, then hide") })
      Button(onClick = { keyboard?.hide() }) { Text("Hide the keyboard") }
      Button(onClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }) { Text("Haptic") }
    }
  }
}
