/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.focus.onFocusChanged
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.input.TextFieldValue

/**
 * U76 (design §45.2): the text fields that hold a `TextFieldValue`, written as an app writes them. [transform] is the guest's own rule on
 * each value (a filter, an uppercase); the selection the field reports is shown, so a test reads what reached the guest.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3ValueFields(transform: (TextFieldValue) -> TextFieldValue) {
  var text by remember { mutableStateOf(TextFieldValue("")) }
  var outlined by remember { mutableStateOf(TextFieldValue("")) }
  var basic by remember { mutableStateOf(TextFieldValue("")) }
  Column {
    TextField(value = text, onValueChange = { text = transform(it) }, label = { Text("Plain") })
    Text("Typed: ${text.text}")
    Text("Sel: ${text.selection.start}-${text.selection.end}")
    OutlinedTextField(value = outlined, onValueChange = { outlined = transform(it) }, label = { Text("Outlined") })
    Text("Outlined: ${outlined.text}")
    BasicTextField(value = basic, onValueChange = { basic = transform(it) })
    Text("Basic: ${basic.text}")
  }
}

/** A phone number formatter: digits only, at most ten, "XXXXX-XXXXX", the cursor placed at the end. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3PhoneField() {
  var phone by remember { mutableStateOf(TextFieldValue("")) }
  Column {
    BasicTextField(
      value = phone,
      onValueChange = { new ->
        val digits = new.text.filter(Char::isDigit).take(10)
        val formatted = if (digits.length > 5) digits.take(5) + "-" + digits.drop(5) else digits
        phone = TextFieldValue(formatted, TextRange(formatted.length))
      },
    )
    Text("Phone: ${phone.text}")
  }
}

/** A mention picker: reads the selection to find the `@word` before the caret. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3MentionField() {
  var note by remember { mutableStateOf(TextFieldValue("")) }
  val before = note.text.substring(0, note.selection.min)
  val word = before.substringAfterLast(' ')
  Column {
    BasicTextField(value = note, onValueChange = { note = it })
    Text("Mention: ${if (word.startsWith("@")) word.drop(1) else "-"}")
  }
}

/** A field that selects all of its text when it takes focus. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3SelectAllOnFocus() {
  var v by remember { mutableStateOf(TextFieldValue("hello")) }
  Column {
    Box(Modifier.onFocusChanged { if (it.hasFocus) v = v.copy(selection = TextRange(0, v.text.length)) }) {
      BasicTextField(value = v, onValueChange = { v = it })
    }
    Text("Selected: ${v.text.substring(v.selection.min, v.selection.max)}")
  }
}
