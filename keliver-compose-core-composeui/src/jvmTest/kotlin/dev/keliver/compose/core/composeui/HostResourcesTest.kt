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
package dev.keliver.compose.core.composeui

import androidx.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontFamily as K_FontFamily
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** MS4-13: a font family the host registered resolves by the name the guest sent; an unknown one falls back and reports once. */
class HostResourcesTest {
  private val reports = mutableListOf<String>()
  private var old: (String) -> Unit = {}

  @BeforeTest fun setUp() {
    HostResources.clear()
    GeneratedMismatches.reset()
    old = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun tearDown() {
    GeneratedMismatches.sink = old
    HostResources.clear()
  }

  @Test fun aRegisteredFamilyResolvesByName() {
    val brand = FontFamily.Monospace
    HostResources.registerFontFamily("Brand", brand)
    assertEquals(brand, K_FontFamily.named("Brand").toCompose())
    assertEquals(emptyList(), reports)
  }

  @Test fun genericNamesNeverReachTheRegistry() {
    assertEquals(FontFamily.Serif, K_FontFamily.Serif.toCompose())
    assertEquals(emptyList(), reports)
  }

  @Test fun anUnknownFamilyFallsBackAndReportsOnce() {
    assertEquals(FontFamily.Default, K_FontFamily.named("Nope").toCompose())
    assertEquals(FontFamily.Default, K_FontFamily.named("Nope").toCompose())
    assertEquals(1, reports.size)
    assertEquals(true, "Nope" in reports.single())
  }
}
