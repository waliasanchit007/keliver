package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.combinedClickable
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType
import dev.keliver.compose.ui.platform.LocalHapticFeedback
import dev.keliver.compose.ui.platform.LocalSoftwareKeyboardController
import dev.keliver.compose.ui.platform.LocalUriHandler
import dev.keliver.compose.ui.unit.dp

/**
 * A link from a button, hiding the keyboard, a haptic, long and double click, a click with no ripple. All of it happens on
 * the host, so every line is for the person.
 */
@Composable
fun PlatformScreen() {
  val uris = LocalUriHandler.current
  val keyboard = LocalSoftwareKeyboardController.current
  val haptics = LocalHapticFeedback.current
  var text by rememberSaveable { mutableStateOf("") }
  var clicks by remember { mutableIntStateOf(0) }
  var longClicks by remember { mutableIntStateOf(0) }
  var doubleClicks by remember { mutableIntStateOf(0) }
  var quietClicks by remember { mutableIntStateOf(0) }
  Screen("Platform") {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      Button(onClick = { uris.openUri("https://example.com") }) { Text("Open example.com from a button") }
      Text("Look: the browser must open, and coming back shows this screen.")
      TextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Focus me") })
      Button(onClick = { keyboard?.hide() }) { Text("Hide the keyboard") }
      Text("Look: the keyboard must go, and the field keeps its text.")
      Button(onClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }) { Text("Haptic") }
      Text("Look: you must feel one buzz (a phone only: an emulator has no motor).")
      Text(
        "Click, long click or double click me",
        Modifier.combinedClickable(onLongClick = { longClicks++ }, onDoubleClick = { doubleClicks++ }) { clicks++ }
          .padding(16.dp),
      )
      Text("Counted: $clicks clicks, $longClicks long, $doubleClicks double")
      Text("Look: each gesture adds one to its own count and to no other.")
      Text(
        "Click with no ripple",
        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { quietClicks++ }
          .padding(16.dp),
      )
      Text("Quiet clicks: $quietClicks")
      Text("Look: no ripple and no highlight, and one count for each tap.")
    }
  }
}
