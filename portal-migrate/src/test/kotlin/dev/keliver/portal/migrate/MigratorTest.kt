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

  @Test fun aLazyListIsReportedByDefaultAndWithAcceptRawCodeBecomesALazyColumnWithoutItsPlaceholder() {
    val legacy = """
      import androidx.compose.runtime.Composable
      import dev.keliver.lazylayout.compose.LazyColumn
      import dev.keliver.material.compose.Text

      @Composable
      fun Screen() {
        LazyColumn(placeholder = { Text(text = "...") }) {}
      }
    """.trimIndent() + "\n"
    assertEquals(listOf("LazyColumn"), migrator.convert("Screen.kt", legacy).reported.map { it.subject })
    val out = Migrator(allowRawCode = true).convert(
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

  @Test fun positionalArgumentsAreReportedNotGuessed() {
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
    // Scroll is converted only with --accept-rawcode (the portal reads it as RawCode), here to pin the order.
    val out = Migrator(allowRawCode = true).convert(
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
    val untouched = migrator.convert("Plain.kt", plain)
    assertEquals(plain, untouched.source)
    assertEquals(emptyList(), untouched.findings)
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
