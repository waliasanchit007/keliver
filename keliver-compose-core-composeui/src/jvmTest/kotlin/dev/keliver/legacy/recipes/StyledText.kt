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
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.sp

/**
 * A test-only stand-in for the reference app's app component `StyledText` (MS4-32 slice 3b), drawn with core's `Text`.
 *
 * TemplateCachedFrameHostTest compiles the app's real 0.5 screens (`reference/inventory/app-0.5/src/jsMain/kotlin/screens`)
 * against the 0.5 host template's default groups. Those groups carry no app components: the app's own `StyledText`
 * (its guest stub in `reference/inventory/app-0.5/compose`, its host renderer in `app-0.5/composeui`) lives in the
 * app's build, not this one. The test checks the template's cached-first-frame wiring, not the app component, so the
 * screens' calls go to this stand-in. It takes the parameters the two screens pass (text, font size, bold) with the
 * component's defaults.
 */
@Composable
fun StyledText(
  text: String,
  modifier: Modifier = Modifier,
  fontSize: Int = 14,
  bold: Boolean = false,
) {
  Text(text = text, modifier = modifier, fontSize = fontSize.sp, fontWeight = if (bold) FontWeight.Bold else null)
}
