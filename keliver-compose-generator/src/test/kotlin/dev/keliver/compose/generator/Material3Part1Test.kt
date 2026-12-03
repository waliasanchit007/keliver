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
import kotlin.test.assertTrue

/** MS4-16: Material 3 part 1 (buttons, cards, chips, surfaces, badges, dividers, progress) is generated, not stubbed. */
class Material3Part1Test {
  private val guest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()

  /** Names with a generated (non-stub) overload: a `public fun` whose body is not the stub's throw. */
  private val generated: Set<String> = Regex("""@androidx\.compose\.runtime\.Composable\s+public fun (\w+)\(""").findAll(guest).map { it.groupValues[1] }.toSet()

  @Test fun everyFamilyHasAGeneratedWidget() {
    for (name in listOf(
      "Button", "ElevatedButton", "FilledTonalButton", "OutlinedButton", "TextButton",
      "IconButton", "FilledIconButton", "FilledTonalIconButton", "OutlinedIconButton",
      "IconToggleButton", "FilledIconToggleButton", "FilledTonalIconToggleButton", "OutlinedIconToggleButton",
      "Card", "ElevatedCard", "OutlinedCard", "Surface",
      "AssistChip", "ElevatedAssistChip", "FilterChip", "ElevatedFilterChip", "InputChip", "SuggestionChip", "ElevatedSuggestionChip",
      "ListItem", "HorizontalDivider", "VerticalDivider", "Badge", "BadgedBox", "Text",
      "LinearProgressIndicator", "CircularProgressIndicator",
    )) {
      assertTrue(name in generated, "$name is generated, not only an error stub")
    }
  }

  /** The `progress = { }` overloads stay error stubs; their message names MS4-51b and the indeterminate alternative. */
  @Test fun determinateProgressStaysAStubNamingMS4_51b() {
    for (name in listOf("LinearProgressIndicator", "CircularProgressIndicator")) {
      val stubs = Regex("""@Deprecated\("([^"\n]*(?:\\"[^"\n]*)*)", level = DeprecationLevel\.ERROR\)\s+@dev\.keliver\.compose\.KeliverErrorStub\s+public fun $name\(progress: Any\?""")
        .findAll(guest).toList()
      assertTrue(stubs.isNotEmpty(), "$name(progress = …) is an error stub")
      for (s in stubs) {
        assertTrue("MS4-51b" in s.groupValues[1] && "indeterminate" in s.groupValues[1], "the stub names MS4-51b and the indeterminate indicator: ${s.groupValues[1]}")
      }
    }
  }

  /**
   * A default that calls a factory the guest cannot mirror (`SuggestionChipDefaults.suggestionChipBorder(enabled)` takes
   * theme tokens; `outlinedIconToggleButtonBorder` may return null) leaves the parameter out: the host's default applies.
   */
  @Test fun aBorderDefaultNeedingTheThemeIsLeftToTheHost() {
    for (chip in listOf("AssistChip", "SuggestionChip", "FilterChip", "InputChip", "OutlinedIconToggleButton")) {
      val widget = Regex("""@androidx\.compose\.runtime\.Composable\s+public fun $chip\(\n(.*?)\n\) \{""", RegexOption.DOT_MATCHES_ALL).find(guest)
      assertTrue(widget != null, "$chip is generated")
      assertTrue("border:" !in widget.groupValues[1], "$chip leaves `border` to the host: ${widget.groupValues[1]}")
    }
    // The elevated chips' border defaults to null, which is a literal, so they keep the parameter.
    // Outlined buttons and cards keep it (their border factories take only `enabled`, and are mirrored).
    assertTrue(Regex("""public fun OutlinedButton\([^{]*border:""").containsMatchIn(guest), "OutlinedButton keeps border")
  }
}
