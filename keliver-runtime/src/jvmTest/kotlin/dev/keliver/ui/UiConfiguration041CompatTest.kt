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
import kotlinx.serialization.json.Json

/**
 * 0.4.1's `UiConfiguration` had six constructor parameters and a six-parameter `copy`; MS4-14 added `theme` and the window-insets
 * item `fontScale`. A host compiled against 0.4.1 calls the old JVM signatures, which source cannot name any more (they are
 * hidden), so this test calls them by reflection exactly as 0.4.1's bytecode did, including the `$default`
 * synthetic that fills in omitted arguments.
 */
class UiConfiguration041CompatTest {
  private val oldTypes = arrayOf(
    Boolean::class.javaPrimitiveType,
    Margin::class.java,
    Margin::class.java,
    Size::class.java,
    Double::class.javaPrimitiveType,
    LayoutDirection::class.java,
  )

  @Test fun oldConstructorStillLinks() {
    val constructor = UiConfiguration::class.java.getConstructor(*oldTypes)
    val insets = Margin(1.dp, 2.dp, 3.dp, 4.dp)
    val config = constructor.newInstance(true, Margin.Zero, insets, Size(10.dp, 20.dp), 2.0, LayoutDirection.Rtl)
    assertThat(config.darkMode).isEqualTo(true)
    assertThat(config.viewInsets).isEqualTo(insets)
    assertThat(config.viewportSize).isEqualTo(Size(10.dp, 20.dp))
    assertThat(config.density).isEqualTo(2.0)
    assertThat(config.layoutDirection).isEqualTo(LayoutDirection.Rtl)
    assertThat(config.theme).isNull()
    assertThat(config.fontScale).isEqualTo(1.0)
    assertThat(config.languageTags).isEqualTo(emptyList())
    assertThat(config.is24Hour).isNull()
    assertThat(config.motionDurationScale).isEqualTo(1.0)
  }

  /** What an older host's JSON (no field after `layoutDirection`) and a newer one's (a field this build lacks) decode to. */
  @Test fun anOlderHostsConfigurationDecodesToTheDefaults() {
    val json = Json { ignoreUnknownKeys = true }
    assertThat(json.decodeFromString(UiConfiguration.serializer(), """{"density":2.0,"later":7}"""))
      .isEqualTo(UiConfiguration(density = 2.0))
    val sent = UiConfiguration(languageTags = listOf("hi-IN", "en"), is24Hour = true, motionDurationScale = 0.0)
    assertThat(json.decodeFromString(UiConfiguration.serializer(), json.encodeToString(UiConfiguration.serializer(), sent))).isEqualTo(sent)
  }

  @Test fun oldDefaultConstructorStillLinks() {
    // `UiConfiguration()` in 0.4.1 compiled to the synthetic (..., int mask, DefaultConstructorMarker) constructor.
    val synthetic = UiConfiguration::class.java.getConstructor(
      *oldTypes,
      Int::class.javaPrimitiveType,
      Class.forName("kotlin.jvm.internal.DefaultConstructorMarker"),
    )
    val config = synthetic.newInstance(false, null, null, null, 0.0, null, 0b111111, null)
    assertThat(config).isEqualTo(UiConfiguration())
  }

  @Test fun oldCopyStillLinksAndKeepsTheFieldsItDoesNotKnow() {
    val copy = UiConfiguration::class.java.getMethod("copy", *oldTypes)
    val original = UiConfiguration(density = 3.0, fontScale = 1.3, languageTags = listOf("hi-IN"), is24Hour = true, motionDurationScale = 0.0)
    val copied = copy.invoke(original, true, Margin.Zero, Margin.Zero, null, 3.0, LayoutDirection.Ltr)
    assertThat(copied).isEqualTo(original.copy(darkMode = true))
  }
}
