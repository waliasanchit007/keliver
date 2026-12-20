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
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.material3.OutlinedSecureTextField
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.OutlinedTextFieldDefaults
import dev.keliver.compose.material3.SecureTextField
import dev.keliver.compose.material3.Switch
import dev.keliver.compose.material3.SwitchDefaults
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.TextFieldDefaults
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/**
 * MS4-17f: a coloured switch (checked, unchecked, and one disabled each, which set a colour Compose computes from the theme) and a
 * padded text field of each kind (`TextField` and `OutlinedTextField` on a `TextFieldState`, `SecureTextField` and
 * `OutlinedSecureTextField`), each through the `*Defaults` factory Compose names for its `contentPadding`.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SwitchColorsPadding() {
  val filled = rememberTextFieldState("Filled")
  val bare = rememberTextFieldState("No label")
  val outlined = rememberTextFieldState("Outlined")
  val secure = rememberTextFieldState("secret")
  val outlinedSecure = rememberTextFieldState("secret")
  Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Switch(
        checked = true,
        onCheckedChange = { },
        colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF00695C), checkedThumbColor = Color(0xFFFFF59D)),
      )
      Switch(
        checked = false,
        onCheckedChange = { },
        colors = SwitchDefaults.colors(
          uncheckedTrackColor = Color(0xFFFFCDD2),
          uncheckedThumbColor = Color(0xFFB71C1C),
          uncheckedBorderColor = Color(0xFFB71C1C),
        ),
      )
      Switch(
        checked = true,
        onCheckedChange = { },
        enabled = false,
        colors = SwitchDefaults.colors(disabledCheckedTrackColor = Color(0xFF80CBC4), disabledCheckedThumbColor = Color(0xFFFFFDE7)),
      )
      Switch(
        checked = false,
        onCheckedChange = { },
        enabled = false,
        colors = SwitchDefaults.colors(disabledUncheckedTrackColor = Color(0xFFFFEBEE), disabledUncheckedBorderColor = Color(0xFFEF9A9A)),
      )
    }
    TextField(
      state = filled,
      label = { Text("Label, start 4dp") },
      contentPadding = TextFieldDefaults.contentPaddingWithLabel(start = 4.dp, top = 2.dp),
      modifier = Modifier.fillMaxWidth(),
    )
    TextField(
      state = bare,
      contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(top = 4.dp, bottom = 4.dp),
      modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
      state = outlined,
      label = { Text("Outlined, start 32dp") },
      contentPadding = OutlinedTextFieldDefaults.contentPadding(start = 32.dp, top = 8.dp, bottom = 8.dp),
      modifier = Modifier.fillMaxWidth(),
    )
    SecureTextField(
      state = secure,
      label = { Text("Secure, end 40dp") },
      contentPadding = TextFieldDefaults.contentPaddingWithLabel(end = 40.dp),
      modifier = Modifier.fillMaxWidth(),
    )
    OutlinedSecureTextField(
      state = outlinedSecure,
      contentPadding = OutlinedTextFieldDefaults.contentPadding(top = 4.dp, bottom = 4.dp),
      modifier = Modifier.fillMaxWidth(),
    )
  }
}
