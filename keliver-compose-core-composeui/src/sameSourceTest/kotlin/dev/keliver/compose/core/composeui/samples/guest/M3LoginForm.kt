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
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.text.BasicTextField
import dev.keliver.compose.foundation.text.KeyboardActions
import dev.keliver.compose.foundation.text.KeyboardOptions
import dev.keliver.compose.foundation.text.input.KeyboardActionHandler
import dev.keliver.compose.foundation.text.input.TextFieldLineLimits
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.input.ImeAction
import dev.keliver.compose.ui.text.input.KeyboardCapitalization
import dev.keliver.compose.ui.text.input.KeyboardType
import dev.keliver.compose.ui.text.input.PasswordVisualTransformation
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17d: a login form. A single-line email field with an email keyboard and IME "Next", a password field
 * drawn as bullets with a password keyboard and IME "Done", a name field on a `TextFieldState` that capitalises
 * words on a single line, and a PIN on a `BasicTextField` with a number-password keyboard, two to three lines tall.
 * [onEvent] reports each change and IME action.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun M3LoginForm(onEvent: (String) -> Unit) {
  var email by remember { mutableStateOf("ada@example.com") }
  var password by remember { mutableStateOf("secret") }
  val name = rememberTextFieldState("Ada")
  val pin = rememberTextFieldState("1234")
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    OutlinedTextField(
      value = email,
      onValueChange = {
        email = it
        onEvent("email:$it")
      },
      label = { Text("Email") },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
      keyboardActions = KeyboardActions(
        onNext = {
          onEvent("email:next")
          defaultKeyboardAction(ImeAction.Next)
        },
      ),
      modifier = Modifier.fillMaxWidth(),
    )
    TextField(
      value = password,
      onValueChange = {
        password = it
        onEvent("password:$it")
      },
      label = { Text("Password") },
      singleLine = true,
      visualTransformation = PasswordVisualTransformation(),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
      keyboardActions = KeyboardActions(onDone = { onEvent("password:done") }),
      modifier = Modifier.fillMaxWidth(),
    )
    TextField(
      state = name,
      label = { Text("Name") },
      keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Next),
      onKeyboardAction = KeyboardActionHandler { performDefaultAction ->
        onEvent("name:next")
        performDefaultAction()
      },
      lineLimits = TextFieldLineLimits.SingleLine,
      modifier = Modifier.fillMaxWidth(),
    )
    BasicTextField(
      state = pin,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Go),
      onKeyboardAction = { onEvent("pin:go") },
      lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 3),
      modifier = Modifier.fillMaxWidth(),
    )
  }
}
