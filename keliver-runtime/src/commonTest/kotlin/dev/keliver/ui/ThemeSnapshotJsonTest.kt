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
package dev.keliver.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * MS4-14 (design §44): `UiConfiguration.theme` through the JSON settings Zipline's bridge uses (`encodeDefaults` and
 * `ignoreUnknownKeys`), and between an older and a newer shape of the class.
 */
class ThemeSnapshotJsonTest {
  private val json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
  }

  /** `UiConfiguration` as a guest built before the theme field has it. */
  @Serializable
  private class OldUiConfiguration(
    val darkMode: Boolean = false,
    val density: Double = 1.0,
  )

  private val theme = ThemeSnapshot(
    colors = mapOf("colorScheme.primary" to 0xFF6750A4.toInt(), "LocalContentColor" to 0xFF1D1B20.toInt()),
    textStyles = mapOf(
      "typography.titleMedium" to TextStyleSnapshot(fontSize = 16f, lineHeight = 24f, letterSpacing = 0.15f, fontWeight = 500),
      "typography.labelSmall" to TextStyleSnapshot(fontSize = 11f),
    ),
    shapes = mapOf("shapes.medium" to ShapeSnapshot(12f, 12f, 12f, 12f)),
  )

  @Test fun aConfigurationWithATheme() {
    val configuration = UiConfiguration(darkMode = true, density = 2.0, theme = theme)
    val decoded = json.decodeFromString(UiConfiguration.serializer(), json.encodeToString(UiConfiguration.serializer(), configuration))
    assertThat(decoded).isEqualTo(configuration)
    assertThat(decoded.theme).isEqualTo(theme)
  }

  @Test fun aConfigurationWithoutAThemeKeepsNull() {
    val encoded = json.encodeToString(UiConfiguration.serializer(), UiConfiguration(darkMode = true))
    assertThat(json.decodeFromString(UiConfiguration.serializer(), encoded).theme).isNull()
  }

  @Test fun anOlderGuestIgnoresTheNewKey() {
    val encoded = json.encodeToString(UiConfiguration.serializer(), UiConfiguration(darkMode = true, density = 3.0, theme = theme))
    val old = json.decodeFromString(OldUiConfiguration.serializer(), encoded)
    assertThat(old.darkMode).isEqualTo(true)
    assertThat(old.density).isEqualTo(3.0)
  }

  @Test fun aNewerGuestReadsAnOlderHostsConfiguration() {
    val encoded = json.encodeToString(OldUiConfiguration.serializer(), OldUiConfiguration(darkMode = true, density = 2.0))
    val decoded = json.decodeFromString(UiConfiguration.serializer(), encoded)
    assertThat(decoded.theme).isNull()
    assertThat(decoded.darkMode).isEqualTo(true)
    assertThat(decoded.density).isEqualTo(2.0)
  }
}
