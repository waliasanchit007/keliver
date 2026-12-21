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
package dev.keliver.legacy.recipes

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/** The text the editor's placeholder for an app component shows after its name (ReferenceAppCanvasTest sets it from the registry's reason). */
internal var styledTextPlaceholderReason: String = ""

/**
 * The reference app's `StyledText` as this module can compose it: NOT the app's guest function (that sends the app's own widget
 * `GenStyledText1`, which this module's protocol does not carry), but what the editor's canvas draws in its place, composed
 * with the guest's own stubs: decision 8's placeholder (a Box with a surfaceVariant background and 12dp padding holding a 12sp
 * `Text` "▢ StyledText: <why>"). The same package and signature as the app's guest function, so the app's screen files
 * compile unchanged. The text, size and weight the call was given are NOT sent: the placeholder does not send them.
 */
@Suppress("ktlint:compose:modifier-missing-check", "UNUSED_PARAMETER")
@Composable
fun StyledText(text: String, fontSize: Int, bold: Boolean = false) {
  Box(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 12.dp)) {
    Text(text = "▢ StyledText: $styledTextPlaceholderReason", fontSize = 12.sp)
  }
}
