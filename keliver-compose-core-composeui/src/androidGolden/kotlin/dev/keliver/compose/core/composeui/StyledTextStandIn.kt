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
 * MS4-33 slice 2: the reference app's `StyledText` is an app component (a host widget the app's own group
 * renders, `reference/inventory/app-0.5/components`), which this module's host does not have. The golden screens
 * draw it as the core `Text` with the same size and weight, so the goldens cover the screen's layout and the core
 * widgets it uses; the app component's own rendering is not covered (docs/REFERENCE_APP.md, "Golden screens").
 */
@Suppress("ktlint:compose:modifier-missing-check") // the app's own StyledText has no modifier either; same signature
@Composable
fun StyledText(text: String, fontSize: Int, bold: Boolean = false) {
  Text(text = text, fontSize = fontSize.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}
