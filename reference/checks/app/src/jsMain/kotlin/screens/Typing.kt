package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import checks.logic.SLOW_MILLIS
import checks.logic.blurVerdict
import checks.logic.capVerdict
import checks.logic.chatVerdict
import checks.logic.chipVerdict
import checks.logic.filterVerdict
import checks.logic.formatPhone
import checks.logic.phoneVerdict
import checks.logic.refuseVerdict
import checks.logic.tagVerdict
import checks.logic.upperVerdict
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.text.KeyboardActions
import dev.keliver.compose.foundation.text.KeyboardOptions
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.AssistChip
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.HorizontalDivider
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.focus.onFocusChanged
import dev.keliver.compose.ui.platform.LocalFocusManager
import dev.keliver.compose.ui.text.input.ImeAction
import dev.keliver.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.flow.MutableStateFlow

/** The typing script of the sheet (steps 1-12 of PR #585's script; the TextFieldValue field waits for that pull request). */
@Composable
fun TypingScreen() {
  val state = LocalChecks.current
  val focus = LocalFocusManager.current
  Screen("Typing") {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).clickable { focus.clearFocus() }) {
      Text("Slow is ${if (state.slow) "on" else "off"} (switch on the menu)")
      EchoChat()
      FlowChat()
      SlowChat()
      HorizontalDivider()
      PhoneField()
      DigitsFields()
      CaseAndCapFields()
      LongField()
      ChipField()
      TagField()
      BlurField()
    }
  }
}

@Composable
private fun EchoChat() {
  val state = LocalChecks.current
  var text by rememberSaveable { mutableStateOf("") }
  val sent = remember { mutableStateListOf<String>() }
  Chat("echo", text, { state.work(); text = it }, sent) {
    sent.add(text)
    text = ""
  }
}

@Composable
private fun FlowChat() {
  val state = LocalChecks.current
  val flow = remember { MutableStateFlow("") }
  val text by flow.collectAsState()
  val sent = remember { mutableStateListOf<String>() }
  Chat("StateFlow", text, { state.work(); flow.value = it }, sent) {
    sent.add(flow.value)
    flow.value = ""
  }
}

/** Step 8 is for the eye: no jump, no lost letter while editing in the middle. */
@Composable
private fun LongField() {
  val state = LocalChecks.current
  var text by rememberSaveable { mutableStateOf("The quick brown fox jumps over the lazy dog, then naps.") }
  TextField(
    value = text,
    onValueChange = {
      state.work()
      text = it
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Step 8, edit in the middle") },
  )
}

/** A slow app, whatever the switch says: every change takes 300 ms. */
@Composable
private fun SlowChat() {
  val state = LocalChecks.current
  var text by rememberSaveable { mutableStateOf("") }
  val sent = remember { mutableStateListOf<String>() }
  Chat("slow app", text, { state.env.stall(SLOW_MILLIS); text = it }, sent) {
    sent.add(text)
    text = ""
  }
}

@Composable
private fun Chat(
  name: String,
  text: String,
  onValueChange: (String) -> Unit,
  sent: List<String>,
  onSend: () -> Unit,
) {
  TextField(
    value = text,
    onValueChange = onValueChange,
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Chat $name") },
    singleLine = true,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
    keyboardActions = KeyboardActions(onSend = { onSend() }),
  )
  Row {
    Button(onClick = onSend) { Text("Send $name") }
    Text(" sent ${sent.size}: ${sent.takeLast(3).joinToString(" | ")}")
  }
  VerdictLine("Step 1, $name", chatVerdict(sent, text))
}

@Composable
private fun PhoneField() {
  val state = LocalChecks.current
  var digits by rememberSaveable { mutableStateOf("") }
  TextField(
    value = formatPhone(digits),
    onValueChange = {
      state.work()
      digits = it.filter(Char::isDigit).take(10)
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Phone") },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
  )
  VerdictLine("Step 6, 9876543210", phoneVerdict(digits))
}

@Composable
private fun DigitsFields() {
  val state = LocalChecks.current
  var filtered by rememberSaveable { mutableStateOf("") }
  var refused by rememberSaveable { mutableStateOf("") }
  TextField(
    value = filtered,
    onValueChange = {
      state.work()
      filtered = it.filter(Char::isDigit)
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Digits, filtering") },
  )
  VerdictLine("Step 7, type 12a3", filterVerdict(filtered))
  TextField(
    value = refused,
    onValueChange = {
      state.work()
      if (it.all(Char::isDigit)) refused = it
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Digits, refusing") },
  )
  VerdictLine("Step 11, type 12a34", refuseVerdict(refused))
}

@Composable
private fun CaseAndCapFields() {
  val state = LocalChecks.current
  var upper by rememberSaveable { mutableStateOf("") }
  var capped by rememberSaveable { mutableStateOf("") }
  TextField(
    value = upper,
    onValueChange = {
      state.work()
      upper = it.uppercase()
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Upper case") },
  )
  VerdictLine("Type hello", upperVerdict(upper))
  TextField(
    value = capped,
    onValueChange = {
      state.work()
      if (it.length <= 10) capped = it
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("At most 10") },
  )
  VerdictLine("Type abcdefghijkl", capVerdict(capped))
}

@Composable
private fun ChipField() {
  val state = LocalChecks.current
  var text by rememberSaveable { mutableStateOf("") }
  TextField(
    value = text,
    onValueChange = {
      state.work()
      text = it
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Answer") },
  )
  AssistChip(onClick = { text = "Yes" }, label = { Text("Yes") })
  VerdictLine("Step 9, chip then \" please\"", chipVerdict(text))
}

@Composable
private fun TagField() {
  val state = LocalChecks.current
  var text by rememberSaveable { mutableStateOf("") }
  val tags = remember { mutableStateListOf<String>() }
  TextField(
    value = text,
    onValueChange = {
      state.work()
      if (it.endsWith(",")) {
        tags.add(it.dropLast(1))
        text = ""
      } else {
        text = it
      }
    },
    modifier = Modifier.fillMaxWidth(),
    label = { Text("Tags, a comma adds one") },
  )
  Text("tags: ${tags.joinToString(" ") { "[$it]" }}")
  VerdictLine("Type a,b,c,", tagVerdict(tags, text))
}

@Composable
private fun BlurField() {
  val state = LocalChecks.current
  var text by rememberSaveable { mutableStateOf("") }
  var focused by remember { mutableStateOf(false) }
  var validated by remember { mutableStateOf<String?>(null) }
  TextField(
    value = text,
    onValueChange = {
      state.work()
      text = it
    },
    modifier = Modifier.fillMaxWidth().onFocusChanged {
      if (focused && !it.isFocused) validated = text
      focused = it.isFocused
    },
    label = { Text("Validated on leaving") },
  )
  Text("validator saw: ${validated ?: "nothing yet"}")
  VerdictLine("Step 10, type then tap outside", blurVerdict(validated, text))
}
