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
package dev.keliver.compose.generator

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-18 remainder, design §32 (PR #408 M2): `DefaultsMirror.themeTokens` writes a design-token default (`XTokens.Member.value`, internal
 * to Compose) as the public theme value it stands for, read from the jar: each colour and each shape branch of its table, and a
 * token that is neither (typography) refused.
 */
class ThemeTokensTest {
  private val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
  private val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
  private val api = ApiReader(classpath)
  private val mirror = DefaultsMirror(api, SourceReader(sources), classpath)
  private val pkg = "androidx.compose.material3"

  // Compose's source imports the token objects from `androidx.compose.material3.tokens`.
  private val imports = listOf("NavigationDrawerTokens", "FilledCardTokens", "SuggestionChipTokens", "DialogTokens").associateWith { "$pkg.tokens.$it" }

  private fun rewrite(token: String) = mirror.themeTokens(token, imports, pkg)

  @Test fun aColourTokenIsTheColourSchemeProperty() {
    val (text, imports) = rewrite("NavigationDrawerTokens.ActiveIndicatorColor.value")!!
    assertEquals("MaterialTheme.colorScheme.secondaryContainer", text)
    assertEquals("androidx.compose.material3.MaterialTheme", imports["MaterialTheme"])
    assertEquals("MaterialTheme.colorScheme.onSecondaryContainer", rewrite("NavigationDrawerTokens.ActiveIconColor.value")!!.first)
    assertEquals("MaterialTheme.colorScheme.onSurfaceVariant", rewrite("NavigationDrawerTokens.InactiveIconColor.value")!!.first)
  }

  @Test fun theFullCornerIsCircleShape() {
    val (text, imports) = rewrite("NavigationDrawerTokens.ActiveIndicatorShape.value")!!
    assertEquals("CircleShape", text)
    assertEquals("androidx.compose.foundation.shape.CircleShape", imports["CircleShape"])
  }

  @Test fun aSizedCornerIsTheThemesShape() {
    // Each of these tokens holds one corner size (`ShapeKeyTokens.CornerMedium`, `CornerSmall`, `CornerExtraLarge`).
    assertEquals("MaterialTheme.shapes.medium", rewrite("FilledCardTokens.ContainerShape.value")!!.first)
    assertEquals("MaterialTheme.shapes.small", rewrite("SuggestionChipTokens.ContainerShape.value")!!.first)
    assertEquals("MaterialTheme.shapes.extraLarge", rewrite("DialogTokens.ContainerShape.value")!!.first)
  }

  @Test fun aTypographyTokenIsRefused() {
    val font = api.propertyNames("$pkg.tokens.NavigationDrawerTokens").firstOrNull { it.endsWith("Font") }
    assertNotNull(font, "NavigationDrawerTokens has a typography token to refuse")
    assertNull(rewrite("NavigationDrawerTokens.$font.value"))
  }

  @Test fun anUnreadableTokenIsRefusedAndAnExpressionWithoutOneIsUntouched() {
    assertNull(rewrite("NavigationDrawerTokens.NoSuchToken.value"))
    val (text, imports) = rewrite("Color.Transparent")!!
    assertEquals("Color.Transparent", text)
    assertTrue(imports.isEmpty())
  }
}
