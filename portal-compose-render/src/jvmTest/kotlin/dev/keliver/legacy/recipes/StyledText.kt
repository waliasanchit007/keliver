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
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.sp

/**
 * Whether [StyledText] sends its size and weight too (ReferenceAppCanvasTest composes the screens both ways). A test
 * switch read while composing on the test's own thread.
 */
internal var styledTextSendsSizeAndWeight: Boolean = true

/**
 * The reference app's `StyledText` (a host widget of the app's own group, absent from this module) as a stand-in that draws
 * core `Text`, as `ReferenceAppGoldenAndroidTest`'s does (`StyledTextStandIn.kt`): the same package and signature as the
 * app's guest function, so the app's screen files compile unchanged.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun StyledText(text: String, fontSize: Int, bold: Boolean = false) {
  if (styledTextSendsSizeAndWeight) {
    Text(text = text, fontSize = fontSize.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
  } else {
    Text(text = text)
  }
}
