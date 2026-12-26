package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import checks.logic.chatVerdict
import checks.logic.fieldVerdict
import checks.logic.formatPhone
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.text.KeyboardActions
import dev.keliver.compose.foundation.text.KeyboardOptions
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.input.ImeAction
import dev.keliver.compose.ui.text.input.KeyboardType
import dev.keliver.compose.ui.text.input.TextFieldValue

/**
 * The typing steps that need a `TextFieldValue` (the text and the caret together): 1 (a chat), 6 and 12 (a phone field
 * that keeps its caret) and 11 (a field that refuses). Call it what Compose calls it; no line says PASS.
 */
@Composable
fun TextFieldValueScreen() {
  val state = LocalChecks.current
  Screen("Typing: values") {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
      var chat by remember { mutableStateOf(TextFieldValue("")) }
      val sent = remember { mutableStateListOf<String>() }
      fun send() {
        sent.add(chat.text)
        chat = TextFieldValue("")
      }
      TextField(
        value = chat,
        onValueChange = {
          state.work()
          chat = it
        },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { send() }),
        singleLine = true,
        label = { Text("Chat value") },
      )
      Row {
        Button(onClick = { send() }) { Text("Send value") }
        Button(
          onClick = {
            sent.clear()
            chat = TextFieldValue("")
          },
        ) { Text("Clear value") }
        Text(" sent ${sent.size}: ${sent.takeLast(3).joinToString(" | ")}")
      }
      LookLine(
        "Step 1, value",
        chatVerdict(sent, chat.text),
        "the field must show only what you typed after Send; the app holds \"${chat.text}\".",
      )

      var phone by remember { mutableStateOf(TextFieldValue("")) }
      TextField(
        value = phone,
        onValueChange = {
          state.work()
          phone = phoneValue(it)
        },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        singleLine = true,
        label = { Text("Step 6, phone") },
      )
      LookLine(
        "Step 6, 9876543210",
        fieldVerdict(formatPhone("9876543210"), phone.text),
        "the field must read 98765-43210 with the caret at the end; the app holds \"${phone.text}\".",
      )

      var refused by remember { mutableStateOf(TextFieldValue("")) }
      TextField(
        value = refused,
        onValueChange = {
          state.work()
          if (it.text.all(Char::isDigit)) refused = it
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Step 11, refusing") },
      )
      LookLine(
        "Step 11, type 12a34",
        fieldVerdict("1234", refused.text),
        "the field must read 1234; the app holds \"${refused.text}\".",
      )

      var caretPhone by remember { mutableStateOf(TextFieldValue("")) }
      TextField(
        value = caretPhone,
        onValueChange = {
          state.work()
          caretPhone = phoneValue(it)
        },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        singleLine = true,
        label = { Text("Step 12, caret in the middle") },
      )
      Text("Step 12: look, type 98765432, tap between the 2nd and 3rd digit: the caret stays where you tapped.")
    }
  }
}

/** The formatted phone number, with the caret after as many digits as it was after before. */
private fun phoneValue(typed: TextFieldValue): TextFieldValue {
  val formatted = formatPhone(typed.text.filter(Char::isDigit).take(10))
  val digits = typed.text.take(typed.selection.end).count(Char::isDigit)
  var caret = 0
  var seen = 0
  while (caret < formatted.length && seen < digits) {
    if (formatted[caret].isDigit()) seen++
    caret++
  }
  return TextFieldValue(formatted, TextRange(caret))
}
