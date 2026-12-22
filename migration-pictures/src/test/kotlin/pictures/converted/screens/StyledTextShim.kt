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
package pictures.converted.screens

import androidx.compose.runtime.Composable
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.sp

/**
 * The picture comparison's stand-in for the `StyledText` recipe (`dev.keliver.legacy.recipes.StyledText`, an app
 * component): the repository has no host renderer for the recipes' group (the app-specific root of an adopter's build),
 * so the converted reference-app screens cannot draw the recipe itself. The recipe's body is one Material 3 `Text`
 * call (`migration-recipes/.../StyledText.kt`); this is that call on the generated API, for the three parameters the
 * reference app's two screens pass (the build's filter replaces the screens' recipe import with this function; a screen
 * that passes another parameter fails to compile here, which is the alarm to extend it).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun StyledText(text: String, fontSize: Int = 14, bold: Boolean = false) {
  Text(text = text, fontSize = fontSize.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}
