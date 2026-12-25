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
package dev.keliver.compose.ui.text

import dev.keliver.ui.TextStyleSnapshot

/** The prefix of a reference to one of Material 3's own styles (`Typography()`'s defaults), whatever the host's theme is. */
internal const val BASELINE_TYPOGRAPHY: String = "baselineTypography."

/** What a read of a [BASELINE_TYPOGRAPHY] style answers (`ThemeScopeValuesTest` compares it with Compose's), or null for another reference. */
internal fun baselineTextStyle(reference: String): TextStyleSnapshot? =
  if (reference.startsWith(BASELINE_TYPOGRAPHY)) baselineTextStyles[reference.removePrefix(BASELINE_TYPOGRAPHY)] else null

private val baselineTextStyles: Map<String, TextStyleSnapshot> = mapOf(
  "displayLarge" to TextStyleSnapshot(57f, 64f, -0.2f, 400),
  "displayMedium" to TextStyleSnapshot(45f, 52f, 0f, 400),
  "displaySmall" to TextStyleSnapshot(36f, 44f, 0f, 400),
  "headlineLarge" to TextStyleSnapshot(32f, 40f, 0f, 400),
  "headlineMedium" to TextStyleSnapshot(28f, 36f, 0f, 400),
  "headlineSmall" to TextStyleSnapshot(24f, 32f, 0f, 400),
  "titleLarge" to TextStyleSnapshot(22f, 28f, 0f, 400),
  "titleMedium" to TextStyleSnapshot(16f, 24f, 0.2f, 500),
  "titleSmall" to TextStyleSnapshot(14f, 20f, 0.1f, 500),
  "bodyLarge" to TextStyleSnapshot(16f, 24f, 0.5f, 400),
  "bodyMedium" to TextStyleSnapshot(14f, 20f, 0.2f, 400),
  "bodySmall" to TextStyleSnapshot(12f, 16f, 0.4f, 400),
  "labelLarge" to TextStyleSnapshot(14f, 20f, 0.1f, 500),
  "labelMedium" to TextStyleSnapshot(12f, 16f, 0.5f, 500),
  "labelSmall" to TextStyleSnapshot(11f, 16f, 0.5f, 500),
)
