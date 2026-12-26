package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import checks.logic.BUNDLE_LABEL
import checks.logic.CLOSE_GRACE_MILLIS
import checks.logic.Verdict
import checks.logic.closeVerdict
import dev.keliver.compose.BackHandler
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.AlertDialog
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.PrimaryTabRow
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.rememberModalBottomSheetState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.focus.FocusRequester
import dev.keliver.compose.ui.focus.focusRequester
import dev.keliver.compose.ui.text.LinkAnnotation
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.withLink
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Publish v2, leave the app and come back: the menu reads v2. An update starts clean, so the text typed here is gone; this
 * screen, opened again, takes text as before.
 */
@Composable
fun SwapScreen() {
  var text by rememberSaveable { mutableStateOf("") }
  val requester = remember { FocusRequester() }
  LaunchedEffect(Unit) { requester.requestFocus() }
  Screen("Swap") {
    Text("Bundle $BUNDLE_LABEL", fontSize = 32.sp)
    TextField(
      value = text,
      onValueChange = { text = it },
      modifier = Modifier.fillMaxWidth().focusRequester(requester),
      label = { Text("Focused field") },
    )
    Text("Field holds: $text")
    Text(
      "Look: after a start from the stored copy the update is announced and applied at the next start; after a start from " +
        "the network, when the app comes back to the front. v2 starts clean on the menu, with no blank frame.",
    )
  }
}

/** Tabs (the second takes Back for itself), a sheet and a dialog: swipe back with each open. */
@Composable
fun SheetsScreen() {
  var tab by rememberSaveable { mutableIntStateOf(0) }
  var backInTab by remember { mutableIntStateOf(0) }
  var sheet by remember { mutableStateOf(false) }
  var dialog by remember { mutableStateOf(false) }
  var closed by remember { mutableIntStateOf(0) }
  Screen("Sheets and tabs") {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
      val names = listOf("First", "Second", "Third")
      PrimaryTabRow(selectedTabIndex = tab) {
        names.forEachIndexed { i, name -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name) }) }
      }
      Text("Tab: ${names[tab]}")
      if (tab == 1) {
        BackHandler {
          backInTab++
          tab = 0
        }
        Text("Back on this tab goes to First, not out of the screen")
      }
      Text("Back taken by the tab: $backInTab")
      Button(onClick = { sheet = true }) { Text("Open sheet") }
      Button(onClick = { dialog = true }) { Text("Open dialog") }
      Text("Sheets and dialogs closed: $closed")
      Text("Look: back removes only the dialog or sheet, the page under it stays, and no dimming is left.")
    }
  }
  if (sheet) {
    ModalBottomSheet(
      onDismissRequest = {
        sheet = false
        closed++
      },
      sheetState = rememberModalBottomSheetState(),
    ) {
      Column(Modifier.fillMaxWidth().padding(24.dp)) {
        Text("A sheet")
        Button(
          onClick = {
            sheet = false
            closed++
          },
        ) { Text("Close sheet") }
      }
    }
  }
  if (dialog) {
    AlertDialog(
      onDismissRequest = {
        dialog = false
        closed++
      },
      title = { Text("A dialog") },
      text = { Text("The screen under it stays.") },
      confirmButton = {
        TextButton(
          onClick = {
            dialog = false
            closed++
          },
        ) { Text("OK") }
      },
    )
  }
}

/** "Discard?" before closing the whole app's screen: the Close button, and Back once something is typed. */
@Composable
fun CloseScreen() {
  val state = LocalChecks.current
  var draft by rememberSaveable { mutableStateOf("") }
  var asking by remember { mutableStateOf(false) }
  var stays by remember { mutableIntStateOf(0) }
  var asked by remember { mutableIntStateOf(0) }
  var stillHere by remember { mutableStateOf(false) }
  // A screen that closes takes this effect with it; one still here after a moment did not close.
  LaunchedEffect(asked) {
    if (asked > 0) {
      delay(CLOSE_GRACE_MILLIS)
      stillHere = true
    }
  }
  BackHandler(enabled = draft.isNotEmpty() && !asking) { asking = true }
  Screen("Close") {
    TextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(), label = { Text("A draft") })
    Button(onClick = { asking = true }) { Text("Close") }
    Text("Chose Stay: $stays times")
    val canClose = state.env.closeScreen != null
    val failed = closeVerdict(canClose, stillHere) == Verdict.FAIL
    Text(
      when {
        !canClose -> "Close: FAIL. Opened without a route, so this screen has no way to close itself."
        failed -> "Close: FAIL. Discard asked the screen to close, and it is still here."
        else -> "Close: look, after Discard the whole Keliver screen must close once (home on Android, the chooser on iPhone)."
      },
    )
  }
  if (asking) {
    AlertDialog(
      onDismissRequest = { asking = false },
      title = { Text("Discard?") },
      text = { Text("Closing loses the draft.") },
      confirmButton = {
        TextButton(
          onClick = {
            asking = false
            state.env.closeScreen?.invoke()
            asked++
          },
        ) { Text("Discard") }
      },
      dismissButton = {
        TextButton(
          onClick = {
            asking = false
            stays++
          },
        ) { Text("Stay") }
      },
    )
  }
}

/** A link in text, which the host opens in the browser; and a tap in text that the app counts. */
@Composable
fun LinksScreen() {
  var taps by remember { mutableIntStateOf(0) }
  Screen("Links") {
    Text(
      buildAnnotatedString {
        withLink(LinkAnnotation.Url("https://example.com")) { append("Open example.com in the browser") }
      },
      Modifier.padding(vertical = 16.dp),
    )
    Text(
      buildAnnotatedString {
        withLink(LinkAnnotation.Clickable("count") { taps++ }) { append("Count a tap in text") }
      },
      Modifier.padding(vertical = 16.dp),
    )
    Text("Taps counted: $taps")
    Text("Look: the first link must open the browser, and coming back shows this screen.")
  }
}
