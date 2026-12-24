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
package dev.keliver.portal.migrate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The migration tool on small legacy screens: layout, text, a button, a list, and what it refuses. */
class MigratorTest {
  private val migrator = Migrator()

  private fun run(source: String): Outcome = migrator.convert("Screen.kt", source.trimIndent() + "\n")

  private fun assertSource(expected: String, outcome: Outcome) {
    assertEquals(expected.trimIndent() + "\n", outcome.source, outcome.findings.joinToString("\n"))
  }

  @Test fun rowColumnBoxAndSpacerWithConstraintsAndMargin() {
    val out = run(
      """
      package app

      import androidx.compose.runtime.Composable
      import dev.keliver.layout.api.Constraint
      import dev.keliver.layout.api.CrossAxisAlignment
      import dev.keliver.layout.api.MainAxisAlignment
      import dev.keliver.layout.compose.Box
      import dev.keliver.layout.compose.Column
      import dev.keliver.layout.compose.Row
      import dev.keliver.layout.compose.Spacer
      import dev.keliver.ui.Dp
      import dev.keliver.ui.Margin

      @Composable
      fun Screen() {
        Column(
          width = Constraint.Fill,
          margin = Margin(horizontal = Dp(16.0), vertical = Dp(8.0)),
          horizontalAlignment = CrossAxisAlignment.Center,
        ) {
          Row(horizontalAlignment = MainAxisAlignment.SpaceBetween, verticalAlignment = CrossAxisAlignment.Center) {
            Spacer(width = Dp(4.0))
          }
          Box(height = Constraint.Fill, horizontalAlignment = CrossAxisAlignment.End) {}
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertSource(
      """
      package app

      import androidx.compose.runtime.Composable
      import dev.keliver.compose.foundation.layout.Arrangement
      import dev.keliver.compose.foundation.layout.Box
      import dev.keliver.compose.foundation.layout.Column
      import dev.keliver.compose.foundation.layout.Row
      import dev.keliver.compose.foundation.layout.Spacer
      import dev.keliver.compose.foundation.layout.fillMaxHeight
      import dev.keliver.compose.foundation.layout.fillMaxWidth
      import dev.keliver.compose.foundation.layout.padding
      import dev.keliver.compose.foundation.layout.width
      import dev.keliver.compose.ui.Alignment
      import dev.keliver.compose.ui.Modifier
      import dev.keliver.compose.ui.unit.dp

      @Composable
      fun Screen() {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Spacer(modifier = Modifier.width(4.dp))
          }
          Box(modifier = Modifier.fillMaxHeight(), contentAlignment = Alignment.TopEnd) {}
        }
      }
      """,
      out,
    )
  }

  @Test fun marginSizeAndFlexModifiersInTheirScopes() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.Modifier
      import dev.keliver.layout.compose.Column
      import dev.keliver.layout.compose.Row
      import dev.keliver.material.compose.Text
      import dev.keliver.ui.Dp
      import dev.keliver.ui.Margin

      @Composable
      fun Screen() {
        Row {
          Text(text = "a", modifier = Modifier.margin(Margin(all = Dp(4.0))).size(Dp(10.0), Dp(20.0)).flex(1.0))
          Text(text = "b", modifier = Modifier.width(Dp(8.5)).grow(2.0).shrink(0.0))
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(out.source.contains("""Text(text = "a", modifier = Modifier.padding(4.dp).size(10.dp, 20.dp).weight(1f))"""), out.source)
    assertTrue(out.source.contains("""Text(text = "b", modifier = Modifier.width(8.5.dp).weight(2f))"""), out.source)
    assertTrue(out.source.contains("import dev.keliver.compose.ui.Modifier"), out.source)
    assertTrue(!out.source.contains("import dev.keliver.Modifier"), out.source)
    assertTrue(!out.source.contains("import dev.keliver.ui.Margin"), out.source)
    // Flex and Grow are not exact (no shrink): reported as a NOTE (converted), Shrink is dropped with its reason.
    assertTrue(out.findings.any { it.converted && "flex" in it.subject && "weight(1f)" in it.message })
    assertTrue(out.findings.any { it.converted && "shrink" in it.subject && "dropped" in it.message })
  }

  @Test fun materialModifiersShapeFromCornerRadius() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.Modifier
      import dev.keliver.layout.compose.Column
      import dev.keliver.material.compose.Text
      import dev.keliver.material.compose.background
      import dev.keliver.material.compose.border
      import dev.keliver.material.compose.cornerRadius
      import dev.keliver.material.compose.padding
      import dev.keliver.material.compose.size
      import dev.keliver.material.compose.shadow

      @Composable
      fun Screen() {
        Column {
          Text(text = "a", modifier = Modifier.background(-15000801).cornerRadius(12).border(1, -1).shadow(4).size(100, 0).padding(8))
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(
      out.source.contains(
        "Modifier.background(Color(0xFF1B1B1F), RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))" +
          ".border(1.dp, Color(0xFFFFFFFF), RoundedCornerShape(12.dp)).shadow(4.dp, RoundedCornerShape(12.dp), clip = false)" +
          ".width(100.dp).padding(8.dp)",
      ),
      out.source,
    )
  }

  @Test fun textAndButtonAreRewrittenAndAButtonWithColoursIsReported() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Button
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen(onGo: () -> Unit) {
        Text(text = "Hello")
        Button(text = "Go", onClick = onGo)
        Button(text = "Plain")
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertSource(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.compose.material3.Button
      import dev.keliver.compose.material3.Text

      @Composable
      fun Screen(onGo: () -> Unit) {
        Text(text = "Hello")
        Button(onClick = onGo) { Text("Go") }
        Button(onClick = {}) { Text("Plain") }
      }
      """,
      out,
    )

    val coloured = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Button

      @Composable
      fun Screen() {
        Button(text = "Go", containerArgb = -1, contentArgb = 0, cornerRadiusDp = 8)
      }
      """,
    )
    // Slice 2: a literal colour and radius convert (0 = unset adds nothing; the colour is in the hex form the editor reads).
    assertEquals(emptyList(), coloured.reported.map { it.toString() })
    assertTrue(
      coloured.source.contains("""Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFFFFF)), shape = RoundedCornerShape(8.dp), onClick = {}) { Text("Go") }"""),
      coloured.source,
    )
    for (import in listOf("dev.keliver.compose.material3.ButtonDefaults", "dev.keliver.compose.ui.graphics.Color", "dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp")) {
      assertTrue("import $import\n" in coloured.source, "$import: ${coloured.source}")
    }
    val both = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Button

      @Composable
      fun Screen() {
        Button(text = "Go", containerArgb = 0xFF112233.toInt(), contentArgb = -16777216)
      }
      """,
    )
    // An expression is not a literal: reported (the colour cannot be decided before run time), left as written.
    assertEquals(1, both.reported.size)
    assertTrue("containerArgb" in both.reported.single().message, both.reported.single().toString())
    val hex = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Button

      @Composable
      fun Screen() {
        Button(text = "A", containerArgb = 0xFF112233, contentArgb = -16777216)
      }
      """,
    )
    assertEquals(emptyList(), hex.reported.map { it.toString() })
    assertTrue("""Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112233), contentColor = Color(0xFF000000)), onClick = {}) { Text("A") }""" in hex.source, hex.source)
    val variable = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Button

      @Composable
      fun Screen(tint: Int) {
        Button(text = "B", contentArgb = tint)
      }
      """,
    )
    assertEquals(listOf("Button"), variable.reported.map { it.subject })
    assertTrue("""Button(text = "B", contentArgb = tint)""" in variable.source, variable.source)

    val unconvertible = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.OutlinedButton

      @Composable
      fun Screen() {
        OutlinedButton(text = "Go", iconUrl = "u")
      }
      """,
    )
    assertEquals(1, unconvertible.reported.size)
    assertTrue("iconUrl" in unconvertible.reported.single().message, unconvertible.reported.single().toString())
    // Left as written, import kept.
    assertTrue(unconvertible.source.contains("""OutlinedButton(text = "Go", iconUrl = "u")"""), unconvertible.source)
    assertTrue(unconvertible.source.contains("import dev.keliver.material.compose.OutlinedButton"), unconvertible.source)
  }

  @Test fun aRefreshableLazyColumnBecomesTheRecipeUnderAcceptRawCodeAndIsReportedOtherwise() {
    val legacy = """
      import androidx.compose.runtime.Composable
      import dev.keliver.lazylayout.compose.LazyColumn
      import dev.keliver.lazylayout.compose.items
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen(names: List<String>, loading: Boolean, reload: () -> Unit) {
        LazyColumn(refreshing = loading, onRefresh = reload, placeholder = { Text(text = "...") }, pullRefreshContentColor = 0xFF112233u) {
          items(names) { Text(text = it) }
        }
      }
    """.trimIndent() + "\n"
    // The lazy content is RawCode on ingest, so the default is to report.
    assertEquals(listOf("LazyColumn"), migrator.convert("Screen.kt", legacy).reported.map { it.subject })
    val out = Migrator(allowRawCode = true).convert("Screen.kt", legacy)
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(
      "RefreshableLazyColumn(isRefreshing = loading, onRefresh = reload, pullRefreshContentColor = Color(0xFF112233)) {" in out.source,
      out.source,
    )
    assertTrue("import dev.keliver.legacy.recipes.RefreshableLazyColumn\n" in out.source, out.source)
    assertTrue("import dev.keliver.compose.foundation.lazy.items\n" in out.source, out.source)
    assertTrue("foundation.lazy.LazyColumn" !in out.source, out.source)
    // A colour that is a variable, and a refreshable row, are reported.
    val variable = Migrator(allowRawCode = true).convert("Screen.kt", legacy.replace("0xFF112233u", "tint").replace("loading: Boolean", "loading: Boolean, tint: UInt"))
    assertEquals(listOf("LazyColumn"), variable.reported.map { it.subject })
    val row = Migrator(allowRawCode = true).convert("Screen.kt", legacy.replace("LazyColumn", "LazyRow"))
    assertEquals(listOf("LazyRow"), row.reported.map { it.subject })
  }

  @Test fun aLazyListBecomesALazyColumnWithoutItsPlaceholder() {
    // MS4-29c: the portal reads LazyColumn content (item / items), so the tool converts it by default.
    val out = migrator.convert(
      "Screen.kt",
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.api.Constraint
      import dev.keliver.lazylayout.compose.LazyColumn
      import dev.keliver.lazylayout.compose.items
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen(names: List<String>) {
        LazyColumn(placeholder = { Text(text = "...") }, width = Constraint.Fill) {
          items(names) { Text(text = it) }
        }
      }
      """.trimIndent() + "\n",
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertSource(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.compose.foundation.layout.fillMaxWidth
      import dev.keliver.compose.foundation.lazy.LazyColumn
      import dev.keliver.compose.foundation.lazy.items
      import dev.keliver.compose.material3.Text
      import dev.keliver.compose.ui.Modifier

      @Composable
      fun Screen(names: List<String>) {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
          items(names) { Text(text = it) }
        }
      }
      """,
      out,
    )
  }

  @Test fun aRecipeKeepsItsCallAndOnlyTheImportMoves() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.StyledBox
      import dev.keliver.material.compose.StyledText

      @Composable
      fun Screen() {
        StyledBox(colorArgb = -1, paddingDp = 8) {
          StyledText(text = "Hi", fontSize = 22, bold = true)
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertSource(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.legacy.recipes.StyledBox
      import dev.keliver.legacy.recipes.StyledText

      @Composable
      fun Screen() {
        StyledBox(colorArgb = -1, paddingDp = 8) {
          StyledText(text = "Hi", fontSize = 22, bold = true)
        }
      }
      """,
      out,
    )
  }

  @Test fun whatItCannotConvertIsReportedAndLeftAsWritten() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.api.CrossAxisAlignment
      import dev.keliver.layout.compose.Column
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen() {
        Column(horizontalAlignment = CrossAxisAlignment.Stretch) {
          Text(text = "a")
        }
      }
      """,
    )
    val problem = out.reported.single()
    assertTrue("Stretch" in problem.message, problem.toString())
    assertTrue(out.source.contains("Column(horizontalAlignment = CrossAxisAlignment.Stretch)"), out.source)
    assertTrue(out.source.contains("import dev.keliver.layout.compose.Column"), out.source)
    // The Text inside is a different name and still converts.
    assertTrue(out.source.contains("""Text(text = "a")"""), out.source)
    assertTrue(out.source.contains("import dev.keliver.compose.material3.Text"), out.source)
  }

  /** A plain Compose screen is not this tool's input: it says so, and says what to change, instead of "all is well". */
  @Test fun aComposeScreenIsReportedNotPassed() {
    val source =
      """
      import androidx.compose.foundation.layout.Column
      import androidx.compose.material3.Text
      import androidx.compose.runtime.Composable
      import androidx.compose.ui.Modifier

      @Composable
      fun Screen() {
        Column { Text("a") }
      }
      """
    val out = run(source)
    val problem = out.reported.single()
    assertEquals(1, problem.line)
    assertTrue("3 Compose imports" in problem.message, problem.toString())
    assertTrue("dev.keliver.compose." in problem.message && "androidx.compose.runtime" in problem.message, problem.toString())
    assertTrue("MOVING_A_COMPOSE_SCREEN.md" in problem.message, problem.toString())
    assertEquals(source.trimIndent() + "\n", out.source)
  }

  /** A star import of the runtime parses as the package name with no trailing dot: still the runtime. */
  @Test fun aStarImportOfTheComposeRuntimeIsNotReported() {
    val out = run(
      """
      import androidx.compose.runtime.*

      @Composable
      fun Screen() {}
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.message })
  }

  /** The libraries a Compose screen leans on besides Compose itself do not compile in a guest either. */
  @Test fun theOtherComposeScreenLibrariesAreReported() {
    for (import in listOf("androidx.activity.compose.BackHandler", "androidx.navigation.compose.NavHost", "androidx.lifecycle.viewmodel.compose.viewModel", "coil3.compose.AsyncImage")) {
      val problem = run("import $import\n\nfun screen() {}\n").reported.single()
      assertEquals(1, problem.line, import)
      assertTrue("1 Compose import" in problem.message, problem.toString())
    }
  }

  /** `androidx.compose.runtime` is what a generated screen imports: nothing to say. */
  @Test fun theComposeRuntimeImportsAreNotReported() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import androidx.compose.runtime.remember

      @Composable
      fun Screen() {
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
  }

  @Test fun aPositionalTextIsNamedByTheLegacyOrder() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen() {
        Text("a")
      }
      """,
    )
    // M7: the legacy order is the schema's (legacy-params.json), so `Text("a")` is `Text(text = "a")`.
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(out.source.contains("""Text(text = "a")"""), out.source)
  }

  @Test fun positionalArgumentsMeanTheLegacyPropertyOrder() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column
      import dev.keliver.material.compose.Button
      import dev.keliver.material.compose.Divider

      @Composable
      fun Screen() {
        Button("Go", false, { })
        Divider(2)
        Column {}
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue("""Button(enabled = false, onClick = { }) { Text("Go") }""" in out.source, out.source)
    assertTrue("HorizontalDivider(thickness = 2.dp)" in out.source, out.source)
    // Past the properties' end: only `modifier` follows them, anything more is refused.
    val past = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Divider

      @Composable
      fun Screen() {
        Divider(1, Modifier, 3)
      }
      """,
    )
    assertEquals(listOf("Divider"), past.reported.map { it.subject })
    assertTrue("""Divider(1, Modifier, 3)""" in past.source, past.source)
  }

  @Test fun everythingTheToolDoesNotTouchSurvivesByteForByte() {
    val src = """
      package app

      // header comment
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Text

      /** KDoc stays. */
      @Composable
      fun Screen(b: Bindings) {
        // inside
        if (b.on) {
          Text(text = b.title)   // trailing comment
        }
        val x = listOf(1, 2,   3)
      }

      interface Bindings { val on: Boolean; val title: String }
    """.trimIndent() + "\n"
    val out = migrator.convert("Screen.kt", src)
    assertEquals(src.replace("import dev.keliver.material.compose.Text", "import dev.keliver.compose.material3.Text"), out.source)
  }

  @Test fun aFileWithNoLegacyCodeIsReturnedUnchanged() {
    val src = "package app\n\nimport androidx.compose.runtime.Composable\n\n@Composable\nfun Nothing() {}\n"
    val out = migrator.convert("Nothing.kt", src)
    assertEquals(src, out.source)
    assertEquals(emptyList(), out.findings)
  }

  // ---- review of #409 (2026-12-07) ------------------------------------------------------------------------------

  private val legacyHeader = """
    import androidx.compose.runtime.Composable
    import dev.keliver.Modifier
    import dev.keliver.layout.api.Constraint
    import dev.keliver.layout.api.Overflow
    import dev.keliver.layout.compose.Column
    import dev.keliver.layout.compose.Row
    import dev.keliver.layout.compose.Spacer
    import dev.keliver.material.compose.Text
    import dev.keliver.material.compose.background
    import dev.keliver.ui.Dp
    import dev.keliver.ui.Margin
    import dev.keliver.ui.dp
  """.trimIndent()

  @Test fun theGrowSpacerPushApartIdiomKeepsItsMeaning() {
    val out = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Row {
          Text(text = "left")
          Spacer(modifier = Modifier.grow(1.0))
          Text(text = "right")
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    // weight(1f), fill = true: a `fill = false` weight would leave the Spacer 0 wide.
    assertTrue(out.source.contains("Spacer(modifier = Modifier.weight(1f))"), out.source)
  }

  @Test fun aContainerKeepsTheLegacyOrderAuthorsChainFillScrollThenMargin() {
    // Scroll is converted by default since MS4-29c (the portal reads a scroll state); this pins the order.
    val out = migrator.convert(
      "Screen.kt",
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Column(
          modifier = Modifier.background(-1),
          width = Constraint.Fill,
          margin = Margin(all = Dp(8.0)),
          overflow = Overflow.Scroll,
        ) {}
      }
      """.trimIndent() + "\n",
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(
      out.source.contains("Column(modifier = Modifier.background(Color(0xFFFFFFFF)).fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp)) { }") ||
        out.source.contains("Column(modifier = Modifier.background(Color(0xFFFFFFFF)).fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp)) {}"),
      out.source,
    )
  }

  /** MS4-31, `scroll-fill-centres`: the legacy host centred short content in a scrolling Column that fills its height. */
  @Test fun aScrollingColumnThatFillsItsHeightIsConvertedWithAReviewItem() {
    val fill = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Column(height = Constraint.Fill, overflow = Overflow.Scroll) { Text(text = "short") }
      }
      """,
    )
    assertEquals(emptyList(), fill.reported.map { it.toString() }, "a review item is not a refusal")
    assertTrue(fill.source.contains("fillMaxHeight().verticalScroll(rememberScrollState())"), fill.source)
    assertEquals(1, fill.findings.count { it.converted && it.message == SCROLL_FILL_REVIEW }, fill.findings.toString())
    // A scroll that wraps its height, or a column that fills without scrolling, draws the same on both: no item.
    val wrap = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Column(overflow = Overflow.Scroll) { Text(text = "a") }
        Column(height = Constraint.Fill) { Text(text = "b") }
      }
      """,
    )
    assertEquals(0, wrap.findings.count { it.message == SCROLL_FILL_REVIEW }, wrap.findings.toString())
  }

  @Test fun childLayoutModifiersMoveToTheFrontOfTheChain() {
    val out = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Row {
          Text(text = "a", modifier = Modifier.background(-1).grow(1.0).width(Dp(100.0)).margin(Margin(all = Dp(4.0))))
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(out.source.contains("""modifier = Modifier.padding(4.dp).width(100.dp).weight(1f).background(Color(0xFFFFFFFF)))"""), out.source)
  }

  @Test fun legacyModifierImportsAndTheLegacyDpAreRemovedWhenNothingLegacyRemains() {
    val out = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Row {
          Text(text = "a", modifier = Modifier.background(-1).margin(Margin(all = 4.dp)))
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    val imports = out.source.lines().filter { it.startsWith("import ") }
    assertTrue(imports.none { it.startsWith("import dev.keliver.") && !it.startsWith("import dev.keliver.compose.") }, imports.toString())
    assertTrue("import dev.keliver.compose.foundation.background" in imports && "import dev.keliver.compose.ui.unit.dp" in imports, imports.toString())
  }

  @Test fun runningTheToolTwiceChangesNothingAndAPlainComposeFileIsUntouched() {
    val once = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Row {
          Text(text = "a", modifier = Modifier.margin(Margin(all = Dp(4.0))).width(Dp(10.0)))
          Spacer(width = Dp(4.0))
        }
      }
      """,
    )
    assertEquals(emptyList(), once.reported.map { it.toString() })
    val twice = migrator.convert("Screen.kt", once.source)
    assertEquals(once.source, twice.source)
    assertEquals(emptyList(), twice.findings)

    val plain = """
      package app

      import androidx.compose.foundation.layout.Row
      import androidx.compose.foundation.layout.width
      import androidx.compose.runtime.Composable
      import androidx.compose.ui.Modifier
      import androidx.compose.ui.unit.dp

      @Composable
      fun Plain() {
        Row(Modifier.width(4.dp)) {}
      }
    """.trimIndent() + "\n"
    // A Compose screen is not rewritten; it is reported once, so the run does not say that all is well.
    val untouched = migrator.convert("Plain.kt", plain)
    assertEquals(plain, untouched.source)
    assertEquals(listOf("Compose imports"), untouched.findings.map { it.subject })
  }

  @Test fun starAliasedAndFullyQualifiedLegacyUseIsReportedNotASilentNoOp() {
    val star = run("import dev.keliver.material.compose.*\n\nfun f() {}")
    assertTrue(star.reported.single().subject.startsWith("import dev.keliver.material.compose"), star.findings.toString())
    val alias = run("import dev.keliver.material.compose.Text as T\n\nfun f() {}")
    assertEquals(1, alias.reported.size, alias.findings.toString())
    val qualified = run("fun f() {\n  dev.keliver.material.compose.Text(text = \"a\")\n}")
    assertEquals(listOf("fully qualified legacy name"), qualified.reported.map { it.subject })
  }

  @Test fun reuseAndSelectionTagAreDroppedWithANoteAndMarginZeroAddsNothing() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.Modifier
      import dev.keliver.layout.compose.Row
      import dev.keliver.material.compose.Text
      import dev.keliver.material.compose.padding
      import dev.keliver.material.compose.reuse
      import dev.keliver.material.compose.selectionTag
      import dev.keliver.ui.Margin

      @Composable
      fun Screen() {
        Row {
          Text(text = "a", modifier = Modifier.reuse().selectionTag(3).padding(2).margin(Margin.Zero))
        }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue(out.source.contains("""Text(text = "a", modifier = Modifier.padding(2.dp))"""), out.source)
    assertTrue(out.findings.count { it.converted && "dropped" in it.message } == 2, out.findings.toString())
    assertTrue(out.source.lines().none { it.startsWith("import dev.keliver.material.compose.") }, out.source)
  }

  // ---- slice 2: the remaining conversions ---------------------------------------------------------------------------

  @Test fun aTextFieldAndAListItemWithIconsConvert() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.ListItem
      import dev.keliver.material.compose.TextField

      @Composable
      fun Screen(b: Bindings) {
        TextField(text = b.query, placeholder = "Search", onValueChange = { b.search(it) })
        TextField(text = b.query, align = 0)
        ListItem(headline = b.name, supporting = "", trailingIcon = "ArrowForward", onClick = { b.open() })
        ListItem(headline = "plain")
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    val src = out.source
    assertTrue("""TextField(value = b.query, onValueChange = { b.search(it) }, placeholder = { Text("Search") }, singleLine = true)""" in src, src)
    assertTrue("""TextField(value = b.query, onValueChange = {}, singleLine = true)""" in src, src)
    assertTrue(
      """ListItem(headlineContent = { Text(b.name) }, trailingContent = { Icon(imageVector = Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "ArrowForward") }, modifier = Modifier.clickable { b.open() }.fillMaxWidth())""" in src,
      src,
    )
    assertTrue("""ListItem(headlineContent = { Text("plain") }, modifier = Modifier.fillMaxWidth())""" in src, src)
    for (import in listOf(
      "dev.keliver.compose.material.icons.automirrored.filled.ArrowForward",
      "dev.keliver.compose.material.icons.Icons",
      "dev.keliver.compose.foundation.clickable",
      "dev.keliver.compose.foundation.layout.fillMaxWidth",
      "dev.keliver.compose.material3.Icon",
    )) {
      assertTrue("import $import\n" in src, "$import: $src")
    }
  }

  @Test fun anIconAnOutlinedFieldAChipTabsAndDialogsConvert() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.AlertDialog
      import dev.keliver.material.compose.Chip
      import dev.keliver.material.compose.Dialog
      import dev.keliver.material.compose.Icon
      import dev.keliver.material.compose.OutlinedTextField
      import dev.keliver.material.compose.Tab
      import dev.keliver.material.compose.TabRow
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen(b: Bindings) {
        Icon(name = "Search", sizeDp = 20, tintArgb = -65536)
        Icon(name = "Home", contentDescription = "home page")
        OutlinedTextField(text = b.q, label = "Amount", leadingText = "R", onValueChange = { b.set(it) }, isError = b.bad, borderArgb = 0)
        Chip(label = "tag")
        TabRow(selectedIndex = 1) {
          Tab(text = "One", selected = true, onClick = { b.go() })
        }
        AlertDialog(title = "Sure?", text = "x", dismissText = "No", onConfirm = { b.yes() }, onDismiss = { b.no() })
        Dialog(onDismiss = { b.no() }) { Text(text = "in") }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    val src = out.source
    assertTrue("""Icon(imageVector = Icons.Filled.Search, contentDescription = "Search", modifier = Modifier.size(20.dp), tint = Color(0xFFFF0000))""" in src, src)
    assertTrue("""Icon(imageVector = Icons.Filled.Home, contentDescription = "home page")""" in src, src)
    assertTrue(
      """OutlinedTextField(value = b.q, onValueChange = { b.set(it) }, label = { Text("Amount") }, leadingIcon = { Text("R") }, isError = b.bad, singleLine = true)""" in src,
      src,
    )
    assertTrue("""AssistChip(onClick = {}, label = { Text("tag") })""" in src, src)
    assertTrue("PrimaryTabRow(selectedTabIndex = 1) {" in src, src)
    // H1: the `text` slot overload, not the content overload.
    assertTrue("""Tab(selected = true, onClick = { b.go() }, text = { Text("One") })""" in src, src)
    // L1: the indicator difference is a per-call note.
    assertTrue(out.findings.any { it.converted && "underline" in it.message }, out.findings.toString())
    assertTrue(
      """AlertDialog(onDismissRequest = { b.no() }, confirmButton = { TextButton(onClick = { b.yes() }) { Text("OK") } }, dismissButton = { TextButton(onClick = { b.no() }) { Text("No") } }, title = { Text("Sure?") }, text = { Text("x") })""" in src,
      src,
    )
    assertTrue("BasicAlertDialog(onDismissRequest = { b.no() }) { Text(text = \"in\") }" in src, src)
  }

  @Test fun whatTheNewConversionsCannotDecideIsReportedAndLeftAsWritten() {
    fun single(call: String, member: String): Outcome = run(
      "import androidx.compose.runtime.Composable\nimport dev.keliver.material.compose.$member\n\n@Composable\nfun Screen(x: String, n: Int) {\n  $call\n}",
    )
    // An icon that is not in icons-core, one whose name is not a literal, and a size/colour only known at run time.
    for ((call, member, why) in listOf(
      Triple("Icon(name = \"ExitToApp\")", "Icon", "icons-core"),
      Triple("Icon(name = x)", "Icon", "string literal"),
      Triple("Icon(name = \"Add\", sizeDp = n)", "Icon", "run time"),
      Triple("Icon(name = \"Add\", tintArgb = n)", "Icon", "variable"),
      Triple("ListItem(headline = \"h\", leadingIcon = \"Wallet\")", "ListItem", "icons-core"),
      // MS4-29d: keyboardType 1-4 convert; 5 (password) also masked the text, which the portal reads as RawCode.
      Triple("OutlinedTextField(text = x, keyboardType = 5)", "OutlinedTextField", "PasswordVisualTransformation"),
      Triple("OutlinedTextField(text = x, keyboardType = n)", "OutlinedTextField", "run time"),
      Triple("AsyncImage(url = x, blurDp = 3)", "AsyncImage", "Modifier.blur"),
      Triple("AsyncImage(url = x, tintArgb = n)", "AsyncImage", "variable"),
      // ColorFilter is a hand-written value the portal reads as RawCode: any non-zero tint is reported.
      Triple("AsyncImage(url = x, tintArgb = -65536)", "AsyncImage", "ColorFilter"),
      Triple("AsyncImage(url = x, fillWidth = n > 1)", "AsyncImage", "run time"),
      Triple("LazyVerticalGrid(columns = n) { Text(text = \"a\") }", "LazyVerticalGrid", "run time"),
      Triple("LazyHorizontalGrid(rows = 2) { for (i in 0..2) { Text(text = \"a\") } }", "LazyHorizontalGrid", "items(list)"),
      // Each legacy child was its own cell: a loop call or a component call (several widgets) would merge into one `item { }`.
      Triple("LazyVerticalGrid(columns = 2) { listOf(x).forEach { Text(text = it) } }", "LazyVerticalGrid", "own cell"),
      Triple("LazyVerticalGrid(columns = 2) { repeat(3) { Text(text = \"a\") } }", "LazyVerticalGrid", "own cell"),
      Triple("LazyVerticalGrid(columns = 2) { PairOfTexts(x) }", "LazyVerticalGrid", "own cell"),
      Triple("OutlinedTextField(text = x, cornerRadiusDp = n)", "OutlinedTextField", "run time"),
      // M4: a non-zero (or variable) align is reported with the owner row.
      Triple("TextField(text = x, align = 1)", "TextField", "MS4-29"),
      Triple("TextField(text = x, align = n)", "TextField", "MS4-29"),
      Triple("OutlinedTextField(text = x, align = 2)", "OutlinedTextField", "MS4-29"),
    )) {
      val out = single(call, member)
      assertEquals(listOf(member), out.reported.map { it.subject }, call)
      assertTrue(why in out.reported.single().message, "$call: ${out.reported.single().message}")
      assertTrue("import dev.keliver.material.compose.$member" in out.source, "$call is left as written")
    }
  }

  @Test fun theImageWidgetsGridsAndKeyboardTypesConvertToWhatThePortalReads() {
    val src = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.AsyncImage
      import dev.keliver.material.compose.IconButton
      import dev.keliver.material.compose.LazyHorizontalGrid
      import dev.keliver.material.compose.LazyVerticalGrid
      import dev.keliver.material.compose.OutlinedTextField
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen(x: String) {
        AsyncImage(url = x)
        AsyncImage(url = x, contentScale = 2, widthDp = 40, heightDp = 30, onClick = { })
        AsyncImage(url = x, fillWidth = true, widthDp = 40, contentScale = 1)
        IconButton(imageUrl = x, onClick = { })
        LazyVerticalGrid(columns = 3) { Text(text = "a") }
        LazyHorizontalGrid(rows = 2) { }
        OutlinedTextField(text = x, keyboardType = 3)
      }
      """,
    )
    assertEquals(emptyList(), src.reported.map { it.toString() })
    val s = src.source
    assertTrue("AsyncImage(model = x, contentDescription = null)" in s, s)
    assertTrue(
      "AsyncImage(model = x, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.width(40.dp).height(30.dp).clickable { })" in s,
      s,
    )
    // fillWidth overrides widthDp and contentScale, as the legacy host did.
    assertTrue("contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth()" in s && "width(40.dp))" !in s, s)
    assertTrue("IconButton(onClick = { }) { AsyncImage(model = x, contentDescription = null) }" in s, s)
    assertTrue("LazyVerticalGrid(columns = GridCells.Fixed(3)) {" in s && "item { Text(text = \"a\") }" in s, s)
    assertTrue("LazyHorizontalGrid(rows = GridCells.Fixed(2)) { }" in s, s)
    assertTrue("keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)" in s, s)
    for (import in listOf(
      "dev.keliver.coil3.compose.AsyncImage",
      "dev.keliver.compose.foundation.lazy.grid.GridCells",
      "dev.keliver.compose.foundation.text.KeyboardOptions",
      "dev.keliver.compose.ui.text.input.KeyboardType",
      "dev.keliver.compose.ui.layout.ContentScale",
    )) {
      assertTrue("import $import\n" in s, "$import: $s")
    }
  }

  @Test fun aFillWidthImageImportsNoUnusedDp() {
    val out = run(
      "import androidx.compose.runtime.Composable\nimport dev.keliver.material.compose.AsyncImage\n\n@Composable\nfun Screen(x: String) {\n  AsyncImage(url = x, fillWidth = true, widthDp = 40)\n}",
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue("import dev.keliver.compose.ui.unit.dp" !in out.source && "import dev.keliver.compose.foundation.layout.width\n" !in out.source, out.source)
  }

  @Test fun aChildMarginOrSizeInsideALegacyBoxIsReportedNotConverted() {
    val box = run(
      """
      $legacyHeader
      import dev.keliver.layout.compose.Box

      @Composable
      fun Screen() {
        Box {
          Text(text = "a", modifier = Modifier.margin(Margin(all = Dp(4.0))))
        }
      }
      """,
    )
    assertEquals(listOf("Modifier"), box.reported.map { it.subject })
    assertTrue("a Box" in box.reported.single().message && "ignored" in box.reported.single().message, box.reported.single().message)
    assertTrue("""modifier = Modifier.margin(Margin(all = Dp(4.0)))""" in box.source, box.source)
    // The same chain in a Row converts (a Row honoured it), and so does a Box's own margin property.
    val row = run(
      """
      $legacyHeader
      import dev.keliver.layout.compose.Box

      @Composable
      fun Screen() {
        Row {
          Text(text = "a", modifier = Modifier.margin(Margin(all = Dp(4.0))))
        }
        Box(margin = Margin(all = Dp(4.0))) {
          Text(text = "b")
        }
      }
      """,
    )
    assertEquals(emptyList(), row.reported.map { it.toString() })
    assertTrue("modifier = Modifier.padding(4.dp)" in row.source, row.source)
  }

  @Test fun theTextNoteSaysMaterial2To3OncePerFile() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen() {
        Text(text = "a")
        Text(text = "b")
      }
      """,
    )
    val notes = out.findings.filter { it.converted && "Material 2 to 3" in it.message }
    assertEquals(1, notes.size, out.findings.toString())
    assertEquals(0, out.reported.size)
    // What is written is the plain Material 3 Text: it follows the theme, nothing is pinned.
    assertTrue("""Text(text = "a")""" in out.source && "lineHeight" !in out.source && "Color(" !in out.source, out.source)
  }

  @Test fun commentsInsideAConvertedCallAndChainSurvive() {
    val call = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Button

      @Composable
      fun Screen() {
        Button(
          // the primary action
          text = "Go",
          onClick = { },
          /* keep */
          enabled = true,
        )
      }
      """,
    )
    assertEquals(emptyList(), call.reported.map { it.toString() })
    assertTrue("// the primary action" in call.source && "/* keep */" in call.source, call.source)
    assertTrue(
      """Button(
    // the primary action
    /* keep */
    onClick = { },
    enabled = true,
  ) { Text("Go") }""" in call.source,
      call.source,
    )
    val again = migrator.convert("Screen.kt", call.source)
    assertEquals(call.source, again.source)

    val chain = run(
      """
      $legacyHeader

      @Composable
      fun Screen() {
        Row {
          Text(
            text = "a",
            modifier = Modifier
              // inset first
              .margin(Margin(all = Dp(4.0)))
              .width(Dp(10.0)),
          )
        }
      }
      """,
    )
    assertEquals(emptyList(), chain.reported.map { it.toString() })
    assertTrue("// inset first" in chain.source, chain.source)
    assertEquals(chain.source, migrator.convert("Screen.kt", chain.source).source)
  }

  @Test fun parenthesesInsideALambdaAreNeverTouchedAndAVariableSizeIsReported() {
    // L4: the empty-parentheses clean-up applies to the call head only.
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.Surface

      @Composable
      fun Screen() {
        Surface {
          render()
        }
      }
      """,
    )
    assertTrue("Surface {\n    render()\n  }" in out.source, out.source)
    // L8: a size that is a variable may be 0 at run time, which the legacy host skipped: reported.
    val size = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.Modifier
      import dev.keliver.layout.compose.Box
      import dev.keliver.material.compose.size

      @Composable
      fun Screen(w: Int) {
        Box(modifier = Modifier.size(w, 8)) {}
      }
      """,
    )
    assertEquals(listOf("Modifier"), size.reported.map { it.subject })
    assertTrue("0 at run time" in size.reported.single().message, size.reported.single().message)
  }

  @Test fun anOutlinedFieldThatIsNotSingleLineKeepsTheLegacyMaxLinesDefault() {
    fun field(props: String) = run(
      "import androidx.compose.runtime.Composable\nimport dev.keliver.material.compose.OutlinedTextField\n\n@Composable\nfun Screen(x: String, s: Boolean) {\n  OutlinedTextField(text = x$props)\n}",
    )
    assertTrue("singleLine = false, maxLines = 1)" in field(", singleLine = false").source, field(", singleLine = false").source)
    assertTrue("singleLine = s, maxLines = 1)" in field(", singleLine = s").source)
    assertTrue("singleLine = false, maxLines = 4)" in field(", singleLine = false, maxLines = 4").source)
    assertTrue("singleLine = true)" in field("").source && "maxLines" !in field("").source)
  }

  @Test fun aVariableInAnOptionalTextSlotCarriesANoteAndALiteralDoesNot() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.AlertDialog
      import dev.keliver.material.compose.ListItem
      import dev.keliver.material.compose.OutlinedTextField

      @Composable
      fun Screen(x: String) {
        ListItem(headline = "h", supporting = x, overline = "fixed")
        OutlinedTextField(text = x, label = x)
        AlertDialog(title = "t", text = "b", dismissText = x)
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    val notes = out.findings.filter { it.converted && "not a literal" in it.message }
    assertEquals(listOf("`supporting`", "`label`", "`dismissText`"), notes.map { it.message.substringBefore(" is not") }, out.findings.toString())
  }

  @Test fun aDialogNotesItsWidthBoxAndDropsTheModifierAndAnUnhandledPropertyIsReported() {
    val out = run(
      """
      import androidx.compose.runtime.Composable
      import dev.keliver.Modifier
      import dev.keliver.material.compose.Dialog
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen() {
        Dialog(onDismiss = { }, modifier = Modifier) { Text(text = "x") }
      }
      """,
    )
    assertEquals(emptyList(), out.reported.map { it.toString() })
    assertTrue("BasicAlertDialog(onDismissRequest = { }) {" in out.source && "modifier" !in out.source.substringAfter("BasicAlertDialog"), out.source)
    assertTrue(out.findings.any { it.converted && "280dp" in it.message }, out.findings.toString())
    assertTrue(out.findings.any { it.converted && "`modifier` dropped" in it.message }, out.findings.toString())
    // L2: the guard is the schema's parameter list; a property outside it is reported, not dropped.
    val unknown = run(
      "import androidx.compose.runtime.Composable\nimport dev.keliver.material.compose.Chip\n\n@Composable\nfun Screen() {\n  Chip(label = \"a\", surprise = 1)\n}",
    )
    assertEquals(listOf("Chip"), unknown.reported.map { it.subject })
    assertTrue("surprise" in unknown.reported.single().message, unknown.reported.single().message)
  }

  @Test fun theRecipesPackageIsAnOption() {
    val src = """
      import androidx.compose.runtime.Composable
      import dev.keliver.material.compose.StyledText

      @Composable
      fun Screen() {
        StyledText(text = "a")
      }
    """.trimIndent() + "\n"
    val out = Migrator(recipesPackage = "shop.parts").convert("Screen.kt", src)
    assertTrue("import dev.keliver.shop.parts.StyledText" in out.source, out.source)
  }
}
