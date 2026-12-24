package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import checks.logic.chatVerdict
import checks.logic.formatPhone
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.text.KeyboardActions
import dev.keliver.compose.foundation.text.KeyboardOptions
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.input.ImeAction
import dev.keliver.compose.ui.text.input.KeyboardType
import dev.keliver.compose.ui.text.input.TextFieldValue

/** #585's script, steps 1 (the TextFieldValue chat), 6 and 12 (the phone field keeps its caret). */
@Composable
fun TextFieldValueScreen() {
  Screen("TextFieldValue") {
    Column {
      var chat by remember { mutableStateOf(TextFieldValue("")) }
      val sent = remember { mutableStateListOf<String>() }
      TextField(
        value = chat,
        onValueChange = { chat = it },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(
          onSend = {
            sent.add(chat.text)
            chat = TextFieldValue("")
          },
        ),
        singleLine = true,
        label = { Text("Chat TextFieldValue") },
      )
      Text("sent ${sent.size}: ${sent.joinToString()}")
      LookLine("Step 1, TextFieldValue", chatVerdict(sent, chat.text), "the field must show only what you typed after Send.")

      var phone by remember { mutableStateOf(TextFieldValue("")) }
      TextField(
        value = phone,
        onValueChange = {
          val formatted = formatPhone(it.text)
          // The caret after as many digits as it was after before.
          val digits = it.text.take(it.selection.end).count(Char::isDigit)
          var caret = 0
          var seen = 0
          while (caret < formatted.length && seen < digits) {
            if (formatted[caret].isDigit()) seen++
            caret++
          }
          phone = TextFieldValue(formatted, TextRange(caret))
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        singleLine = true,
        label = { Text("Step 12, type 8 digits, then tap between the 2nd and 3rd") },
      )
    }
  }
}
