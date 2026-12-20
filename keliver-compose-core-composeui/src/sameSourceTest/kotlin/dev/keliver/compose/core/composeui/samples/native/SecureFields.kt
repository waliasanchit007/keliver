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
package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * MS4-17e: the secure text fields. A hidden password (Compose's bullet), one that reveals the last typed character
 * (the default mode), one shown as typed, one hidden behind a `'*'`, and a `String` field with a custom
 * `PasswordVisualTransformation('*')` mask.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SecureFields() {
  val hidden = rememberTextFieldState("hunter2")
  val reveal = rememberTextFieldState("pass")
  val visible = rememberTextFieldState("visible text")
  val stars = rememberTextFieldState("starry")
  var legacy by remember { mutableStateOf("secret") }
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    SecureTextField(
      state = hidden,
      label = { Text("Hidden") },
      textObfuscationMode = TextObfuscationMode.Hidden,
      modifier = Modifier.fillMaxWidth(),
    )
    SecureTextField(
      state = reveal,
      label = { Text("Reveal last typed") },
      modifier = Modifier.fillMaxWidth(),
    )
    OutlinedSecureTextField(
      state = visible,
      label = { Text("Visible") },
      textObfuscationMode = TextObfuscationMode.Visible,
      modifier = Modifier.fillMaxWidth(),
    )
    OutlinedSecureTextField(
      state = stars,
      label = { Text("Stars") },
      textObfuscationMode = TextObfuscationMode.Hidden,
      textObfuscationCharacter = '*',
      modifier = Modifier.fillMaxWidth(),
    )
    TextField(
      value = legacy,
      onValueChange = { legacy = it },
      label = { Text("String field, '*' mask") },
      singleLine = true,
      visualTransformation = PasswordVisualTransformation('*'),
      modifier = Modifier.fillMaxWidth(),
    )
  }
}
