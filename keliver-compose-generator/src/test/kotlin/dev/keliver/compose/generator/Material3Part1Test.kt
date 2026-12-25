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
import kotlin.test.assertTrue

/** MS4-16: Material 3 part 1 (buttons, cards, chips, surfaces, badges, dividers, progress) is generated, not stubbed. */
class Material3Part1Test {
  private val guest = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/material3/Generated.kt").readText()

  /**
   * Names with a generated (non-stub) overload: a Composable `public fun` that is not preceded by an
   * `@Deprecated(…)` line (the overloads that drop a parameter are error stubs too).
   */
  private val generated: Set<String> =
    Regex("""@androidx\.compose\.runtime\.Composable\s+public fun (\w+)\(""").findAll(guest)
      .filter { !guest.substring(0, it.range.first).trimEnd().lines().last().startsWith("@Deprecated(") }
      .map { it.groupValues[1] }.toSet()

  @Test fun everyFamilyHasAGeneratedWidget() {
    for (name in listOf(
      "Button", "ElevatedButton", "FilledTonalButton", "OutlinedButton", "TextButton",
      "IconButton", "FilledIconButton", "FilledTonalIconButton", "OutlinedIconButton",
      "IconToggleButton", "FilledIconToggleButton", "FilledTonalIconToggleButton", "OutlinedIconToggleButton",
      "Card", "ElevatedCard", "OutlinedCard", "Surface",
      "AssistChip", "ElevatedAssistChip", "FilterChip", "ElevatedFilterChip", "InputChip", "SuggestionChip", "ElevatedSuggestionChip",
      "ListItem", "HorizontalDivider", "VerticalDivider", "Badge", "BadgedBox", "Text",
      "LinearProgressIndicator", "CircularProgressIndicator",
      "SmallFloatingActionButton", "LargeFloatingActionButton", "ExtendedFloatingActionButton",
    )) {
      assertTrue(name in generated, "$name is generated, not only an error stub")
    }
  }

  /**
   * MS4-51b: the `progress = { }` overloads with `gapSize` are generated and take the lambda (the guest sends its probed
   * form); the overloads Material 3 deprecates stay error stubs naming the generated one and the indeterminate alternative.
   */
  @Test fun determinateProgressTakesTheLambdaAndTheDeprecatedOverloadsNameIt() {
    for (name in listOf("LinearProgressIndicator", "CircularProgressIndicator")) {
      val generatedOverload = Regex("""public fun $name\(\s*progress: \(\) -> kotlin\.Float,[^)]*gapSize""").find(guest)
      assertTrue(generatedOverload != null, "$name(progress: () -> Float, …, gapSize) is generated")
      val stubs = Regex("""@Deprecated\("([^"\n]*(?:\\"[^"\n]*)*)", level = DeprecationLevel\.ERROR\)\s+@dev\.keliver\.compose\.KeliverErrorStub\s+public fun $name\(progress: Any\?""")
        .findAll(guest).toList()
      assertTrue(stubs.isNotEmpty(), "the deprecated $name(progress = …) overloads are error stubs")
      for (s in stubs) {
        assertTrue(
          "gapSize" in s.groupValues[1] && "evaluates each frame" in s.groupValues[1] && "indeterminate" in s.groupValues[1],
          "the stub names the generated overload and the indeterminate indicator: ${s.groupValues[1]}",
        )
      }
    }
  }

  /**
   * The progress message is keyed by name, so it must not reach a future stub of these names that is
   * about something else: every marked stub of them takes `progress` first.
   */
  @Test fun everyMarkedProgressStubTakesProgressFirst() {
    for (name in listOf("LinearProgressIndicator", "CircularProgressIndicator")) {
      val stubs = Regex("""@dev\.keliver\.compose\.KeliverErrorStub\s+public fun $name\((\w+)""").findAll(guest).toList()
      assertTrue(stubs.isNotEmpty(), "$name has marked stubs")
      for (s in stubs) assertTrue(s.groupValues[1] == "progress", "a marked $name stub starts with ${s.groupValues[1]}, not progress")
    }
  }

  /** Divider is the Material 2 name: its stub says to use HorizontalDivider. */
  @Test fun dividerStubNamesHorizontalDivider() {
    val m = Regex("""@Deprecated\("([^"\n]*)", level = DeprecationLevel\.ERROR\)\s+@dev\.keliver\.compose\.KeliverErrorStub\s+public fun Divider\(""").find(guest)
    assertTrue(m != null && "HorizontalDivider" in m.groupValues[1], "Divider's stub names HorizontalDivider")
  }

  @Test fun callArgumentsCountsPositionalAndNamedAtTheTopLevelOnly() {
    fun args(expr: String) = DefaultsMirror.callArguments(expr, expr.indexOf('(') + 1)
    assertEquals(0 to emptySet(), args("F()"))
    assertEquals(1 to emptySet(), args("F(enabled)"))
    assertEquals(1 to setOf("b"), args("F(a, b = 2)"))
    // Commas and parentheses inside a nested call, a lambda or a generic list belong to one argument.
    assertEquals(2 to emptySet(), args("F(g(1, 2), listOf(3, 4)) + other(5)"))
    assertEquals(0 to setOf("x", "y"), args("F(x = h(1, (2)), y = { a, b -> a })"))
    // `==` is not a named argument.
    assertEquals(1 to emptySet(), args("F(a == b)"))
  }

  /**
   * A default that calls a factory the guest cannot mirror (`SuggestionChipDefaults.suggestionChipBorder(enabled)` takes
   * theme tokens; `outlinedIconToggleButtonBorder` may return null) is a stand-in in the guest (MS4-08): left out it is sent as null and
   * the host evaluates Compose's text, and an explicit `null` is sent as one.
   */
  @Test fun aBorderDefaultNeedingTheThemeIsTheHostsAndAnExplicitNullCrosses() {
    val host = File("../keliver-compose-core-composeui/src/commonMain/kotlin/dev/keliver/compose/core/composeui/Generated.kt").readText()
    val defaults = mapOf(
      "AssistChip" to "AssistChipDefaults.assistChipBorder(enabled)",
      "SuggestionChip" to "SuggestionChipDefaults.suggestionChipBorder(enabled)",
      "FilterChip" to "FilterChipDefaults.filterChipBorder(enabled, selected)",
      "InputChip" to "InputChipDefaults.inputChipBorder(enabled, selected)",
      "OutlinedIconToggleButton" to "IconButtonDefaults.outlinedIconToggleButtonBorder(enabled, checked)",
    )
    for ((chip, default) in defaults) {
      val widget = Regex("""@androidx\.compose\.runtime\.Composable\s+public fun $chip\(\n(.*?)\n\) \{\n(.*?)\n\}""", RegexOption.DOT_MATCHES_ALL).find(guest)
      assertTrue(widget != null, "$chip is generated")
      val (params, body) = widget.destructured
      assertTrue("border: dev.keliver.compose.foundation.BorderStroke? = dev.keliver.compose.foundation.HostDefaultBorderStroke," in params, "$chip: $params")
      assertTrue(Regex("""border = if \(border == [\w.]+\) null else \(border\?\.atThisPlace\(here\) \?: dev\.keliver\.compose\.foundation\.BorderStroke\.ExplicitNull\),""").containsMatchIn(body), "$chip: $body")
      assertTrue(default in host, "$chip: the host evaluates Compose's own default")
    }
    // The elevated chips' border defaults to null, which is a literal, so they keep the parameter.
    // Outlined buttons and cards keep it (their border factories take only `enabled`, and are mirrored).
    assertTrue(Regex("""public fun OutlinedButton\([^{]*border:""").containsMatchIn(guest), "OutlinedButton keeps border")
  }
}
