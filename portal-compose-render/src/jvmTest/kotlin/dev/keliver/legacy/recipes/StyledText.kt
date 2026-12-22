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
import dev.keliver.compose.ui.text.font.FontStyle
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.unit.sp

/**
 * The reference app's `StyledText` as this module can compose it: NOT the app's guest function (that sends the app's own widget
 * `GenStyledText1`, which this module's protocol does not carry), but the `Text` the recipe's body is for the arguments the
 * app's screens pass (text, size, bold), composed with the guest's own stubs. The same package and signature as the app's guest
 * function, so the app's screen files compile unchanged. What the editor's canvas draws for the call (the table,
 * `RecipeExpansions`) is compared with this wire, so a table that drops the text, the size or the weight fails; the recipe's
 * body itself, run as native Compose for every argument, is `RecipeExpansionBodyTest`'s.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun StyledText(text: String, fontSize: Int, bold: Boolean = false) {
  Text(
    text = text,
    fontSize = fontSize.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontStyle = FontStyle.Normal,
    textAlign = TextAlign.Start,
    overflow = TextOverflow.Clip,
  )
}
