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
package dev.keliver.portal.ingest

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.jetbrains.kotlin.psi.KtExpression

/**
 * MS4-29f: the common value types the editor refused as "not in the ED0 value table" read: a solid `BorderStroke` and the
 * `*Defaults` borders, `IntrinsicSize`, `ToggleableState`, `PageSize` and a `Long`. Each reads to its guest wire, spells back as
 * the same Kotlin, and reads back as the same wire; a screen using them ingests with no RawCode and writes back unedited byte for byte.
 */
class CommonValueTypesIngestTest {
  private fun expr(text: String): KtExpression = PsiEnv.factory.createExpression(text)

  private fun read(text: String, type: String): String =
    (ComposeValues.read(expr(text), type) as? ComposeValues.Read.Ok)?.json ?: error("`$text` is not read as $type: ${ComposeValues.read(expr(text), type)}")

  /** Reads [text], spells the wire, and reads the spelling back: the wire must be the same. */
  private fun roundTrip(text: String, type: String, spelled: String = text): String {
    val json = read(text, type)
    assertEquals(spelled, ComposeValues.spell(type, json).text, "spelling of $text")
    assertEquals(json, read(spelled, type), "reading the spelling of $text")
    return json
  }

  @Test fun anEnumLikeMirrorReadsByName() {
    assertEquals("\"Min\"", roundTrip("IntrinsicSize.Min", ComposeValues.INTRINSIC_SIZE))
    assertEquals("\"Max\"", roundTrip("IntrinsicSize.Max", ComposeValues.INTRINSIC_SIZE))
    assertEquals("\"Indeterminate\"", roundTrip("ToggleableState.Indeterminate", ComposeValues.TOGGLEABLE_STATE))
    assertEquals("\"On\"", roundTrip("ToggleableState.On", ComposeValues.TOGGLEABLE_STATE))
    assertTrue(ComposeValues.read(expr("IntrinsicSize.Middle"), ComposeValues.INTRINSIC_SIZE) is ComposeValues.Read.No)
    assertTrue("IntrinsicSize" in ComposeValues.spell(ComposeValues.INTRINSIC_SIZE, "\"Min\"").imports.single())
  }

  @Test fun aPageSizeReadsFillAndFixed() {
    assertEquals("[\"fill\"]", roundTrip("PageSize.Fill", ComposeValues.PAGE_SIZE))
    assertEquals("[\"fixed\",120.0]", roundTrip("PageSize.Fixed(120.dp)", ComposeValues.PAGE_SIZE))
    assertTrue(ComposeValues.read(expr("PageSize.Fixed(width)"), ComposeValues.PAGE_SIZE) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("PageSize.Threshold(10.dp)"), ComposeValues.PAGE_SIZE) is ComposeValues.Read.No)
  }

  @Test fun aSolidBorderStrokeReadsAndSpellsBack() {
    val wire = roundTrip("BorderStroke(1.dp, Color(0xFFD0D0D0))", ComposeValues.BORDER_STROKE)
    assertTrue("\"w\"" in wire && "\"c\"" in wire, wire)
    // A brush overload and a width that is not a literal stay refused, with the reason.
    assertTrue(ComposeValues.read(expr("BorderStroke(1.dp, brush)"), ComposeValues.BORDER_STROKE) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("BorderStroke(width, Color.Red)"), ComposeValues.BORDER_STROKE) is ComposeValues.Read.No)
  }

  @Test fun aDefaultsBorderIsTheRecordedFactoryCall() {
    val catalog = ComposeIngest.catalog()
    val borders = catalog.factoriesMaking(ComposeValues.BORDER_STROKE)
    assertEquals(
      setOf("ButtonDefaults.outlinedButtonBorder", "CardDefaults.outlinedCardBorder", "IconButtonDefaults.outlinedIconButtonBorder", "SegmentedButtonDefaults.borderStroke"),
      borders.map { it.owner.substringAfterLast('.') + "." + it.name }.toSet(),
    )
    roundTrip("ButtonDefaults.outlinedButtonBorder(enabled = false)", ComposeValues.BORDER_STROKE)
    roundTrip(
      "SegmentedButtonDefaults.borderStroke(color = Color(0xFFB3261E), width = 2.dp)",
      ComposeValues.BORDER_STROKE,
    )
    assertTrue(ComposeValues.read(expr("ButtonDefaults.noSuchBorder()"), ComposeValues.BORDER_STROKE) is ComposeValues.Read.No)
  }

  @Test fun aPainterAndATintReadAndSpellBack() {
    assertEquals("{\"vec\":\"Filled.Info\"}", roundTrip("rememberVectorPainter(Icons.Filled.Info)", ComposeValues.PAINTER))
    val colour = roundTrip("ColorPainter(Color(0xFF3366CC))", ComposeValues.PAINTER)
    assertTrue("\"color\"" in colour, colour)
    val tint = roundTrip("ColorFilter.tint(Color(0xFF3366CC))", ComposeValues.COLOR_FILTER)
    assertTrue("\"tint\"" in tint, tint)
    assertTrue("rememberVectorPainter" in ComposeValues.spell(ComposeValues.PAINTER, "{\"vec\":\"Filled.Info\"}").imports.joinToString())
    // A resource painter, a blend mode and a non-icon argument are not read (they stay RawCode with a reason).
    assertTrue(ComposeValues.read(expr("painterResource(1)"), ComposeValues.PAINTER) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("rememberVectorPainter(icon)"), ComposeValues.PAINTER) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("ColorFilter.tint(Color.Red, BlendMode.Multiply)"), ComposeValues.COLOR_FILTER) is ComposeValues.Read.No)
  }

  @Test fun anAppsOwnIconIsNotReadAndTheReasonSaysWhereItIsDrawn() {
    for ((code, type) in listOf(
      "Bookmark" to ComposeValues.IMAGE_VECTOR,
      "AppIcons.Bookmark" to ComposeValues.IMAGE_VECTOR,
      "rememberVectorPainter(AppIcons.Bookmark)" to ComposeValues.PAINTER,
      "rememberVectorPainter(image = Bookmark)" to ComposeValues.PAINTER,
    )) {
      val read = ComposeValues.read(expr(code), type)
      assertTrue(read is ComposeValues.Read.No && "Bookmark` is not one of `Icons`" in read.why && "on the device" in read.why, "$code: $read")
    }
    assertFailsWith<IllegalArgumentException> { ComposeValues.spell(ComposeValues.IMAGE_VECTOR, """{"s":[24],"n":"Home","p":[]}""") }
  }

  @Test fun aFadeAndATweenReadAndSpellBack() {
    val enter = roundTrip("fadeIn()", ComposeValues.ENTER_TRANSITION)
    assertTrue("fadeIn" in enter, enter)
    assertTrue("fadeOut" in roundTrip("fadeOut()", ComposeValues.EXIT_TRANSITION))
    assertEquals("{\"tween\":[300,0,[0.4,0,0.2,1]]}", read("tween(300)", ComposeValues.FINITE_ANIMATION_SPEC))
    assertEquals(read("tween(300)", ComposeValues.FINITE_ANIMATION_SPEC), read("tween(durationMillis = 300)", ComposeValues.FINITE_ANIMATION_SPEC))
    roundTrip("tween(300)", ComposeValues.FINITE_ANIMATION_SPEC)
    roundTrip("tween(150, delayMillis = 40)", ComposeValues.FINITE_ANIMATION_SPEC)
    roundTrip("tween(150, easing = LinearEasing)", ComposeValues.FINITE_ANIMATION_SPEC)
    // Not read: arguments (a fade with an alpha, a custom easing, a duration that is not a literal) and other transitions.
    assertTrue(ComposeValues.read(expr("fadeIn(initialAlpha = 0.5f)"), ComposeValues.ENTER_TRANSITION) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("slideInVertically()"), ComposeValues.ENTER_TRANSITION) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("tween(duration)"), ComposeValues.FINITE_ANIMATION_SPEC) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("tween(300, easing = EaseIn)"), ComposeValues.FINITE_ANIMATION_SPEC) is ComposeValues.Read.No)
  }

  @Test fun aLongReadsItsLiteral() {
    assertEquals("100", roundTrip("100", ComposeValues.LONG))
    assertEquals("100", read("100L", ComposeValues.LONG))
    assertTrue(ComposeValues.read(expr("minDuration"), ComposeValues.LONG) is ComposeValues.Read.No)
  }

  private fun screen(body: String): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.BorderStroke",
      "import dev.keliver.compose.foundation.layout.Box",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.foundation.layout.IntrinsicSize",
      "import dev.keliver.compose.foundation.layout.height",
      "import dev.keliver.compose.foundation.pager.HorizontalPager",
      "import dev.keliver.compose.foundation.pager.PageSize",
      "import dev.keliver.compose.foundation.pager.rememberPagerState",
      "import dev.keliver.compose.material3.ButtonDefaults",
      "import dev.keliver.compose.material3.Surface",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.ui.Modifier",
      "import dev.keliver.compose.ui.graphics.Color",
      "import dev.keliver.compose.ui.unit.dp",
      "",
      "@Composable",
      "fun S() {",
      "  Column {",
    ) + body.trimIndent().lines().map { "    $it" } + listOf("  }", "}")
    ).joinToString("\n") + "\n"

  /** Review of #576 (optional item): a static `Brush` argument is kept as written; one that names a binding or local stays RawCode with the reason. */
  @Test fun aStaticBrushIsKeptAsWrittenAndABoundOneIsNot() {
    val gradient = "Brush.horizontalGradient(listOf(Color(0xFFD32F2F), Color.Blue), startX = 0f)"
    val json = roundTrip(gradient, ComposeValues.BRUSH)
    assertTrue(json.startsWith("{\"code\":"), json)
    assertEquals(gradient, ComposeValues.spell(ComposeValues.BRUSH, json).text)
    roundTrip("SolidColor(Color.Red)", ComposeValues.BRUSH)
    roundTrip("Brush.verticalGradient(0f to Color.Red, 1f to Color.Blue)", ComposeValues.BRUSH)
    val bound = ComposeValues.read(expr("Brush.verticalGradient(listOf(accent, Color.Blue))"), ComposeValues.BRUSH)
    assertTrue(bound is ComposeValues.Read.No && "out of scope" in bound.why, bound.toString())

    val src = (
      listOf(
        "package app.screens",
        "",
        "import androidx.compose.runtime.Composable",
        "import dev.keliver.compose.foundation.background",
        "import dev.keliver.compose.foundation.layout.Box",
        "import dev.keliver.compose.foundation.layout.size",
        "import dev.keliver.compose.foundation.shape.RoundedCornerShape",
        "import dev.keliver.compose.ui.Modifier",
        "import dev.keliver.compose.ui.graphics.Brush",
        "import dev.keliver.compose.ui.graphics.Color",
        "import dev.keliver.compose.ui.unit.dp",
        "",
        "@Composable",
        "fun S() {",
        "  Box(Modifier.size(80.dp).background($gradient, RoundedCornerShape(8.dp)))",
        "}",
      )
      ).joinToString("\n") + "\n"
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc) as? WriteBack.Outcome.Merged)?.text ?: src)
  }

  /** Window insets (design §46): a static `WindowInsets` argument is kept as written, a bound one stays RawCode with the reason, and the source round-trips. */
  @Test fun staticWindowInsetsAreKeptAsWrittenAndABoundOneIsNot() {
    val insets = "WindowInsets.statusBars.union(WindowInsets.ime).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)"
    val json = roundTrip(insets, ComposeValues.WINDOW_INSETS)
    assertTrue(json.startsWith("{\"code\":"), json)
    assertEquals(insets, ComposeValues.spell(ComposeValues.WINDOW_INSETS, json).text)
    roundTrip("WindowInsets(left = 6.dp, top = 4.dp)", ComposeValues.WINDOW_INSETS)
    roundTrip("WindowInsets(0)", ComposeValues.WINDOW_INSETS)
    val bound = ComposeValues.read(expr("WindowInsets.systemBars.exclude(inner)"), ComposeValues.WINDOW_INSETS)
    assertTrue(bound is ComposeValues.Read.No && "out of scope" in bound.why, bound.toString())

    val src = (
      listOf(
        "package app.screens",
        "",
        "import androidx.compose.runtime.Composable",
        "import dev.keliver.compose.foundation.layout.Box",
        "import dev.keliver.compose.foundation.layout.WindowInsets",
        "import dev.keliver.compose.foundation.layout.statusBars",
        "import dev.keliver.compose.foundation.layout.windowInsetsPadding",
        "import dev.keliver.compose.ui.Modifier",
        "",
        "@Composable",
        "fun S() {",
        "  Box(Modifier.windowInsetsPadding(WindowInsets.statusBars))",
        "}",
      )
      ).joinToString("\n") + "\n"
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc) as? WriteBack.Outcome.Merged)?.text ?: src)
  }

  @Test fun aMaskBorderWithASegmentedButtonDefaultsBorderIsNotRawCode() {
    // The generated corpus's S141, the one inner cause MS4-29e left: a BorderStroke from a `*Defaults` call as a modifier's argument.
    val src = (
      listOf(
        "package app.screens",
        "",
        "import androidx.compose.runtime.Composable",
        "import dev.keliver.compose.foundation.layout.Box",
        "import dev.keliver.compose.foundation.layout.padding",
        "import dev.keliver.compose.foundation.layout.size",
        "import dev.keliver.compose.foundation.shape.RoundedCornerShape",
        "import dev.keliver.compose.foundation.background",
        "import dev.keliver.compose.material3.SegmentedButtonDefaults",
        "import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel",
        "import dev.keliver.compose.material3.carousel.maskBorder",
        "import dev.keliver.compose.material3.carousel.rememberCarouselState",
        "import dev.keliver.compose.ui.Modifier",
        "import dev.keliver.compose.ui.graphics.Color",
        "import dev.keliver.compose.ui.unit.dp",
        "",
        "@Composable",
        "fun S() {",
        "  HorizontalUncontainedCarousel(rememberCarouselState { 5 }, itemWidth = 120.dp, modifier = Modifier.size(160.dp, 120.dp)) { _ ->",
        "    Box(Modifier.maskBorder(border = SegmentedButtonDefaults.borderStroke(color = Color(0xFFB3261E), width = 2.dp), shape = RoundedCornerShape(8.dp)).background(Color(0xFF3366CC)).padding(4.dp))",
        "  }",
        "}",
      )
      ).joinToString("\n") + "\n"
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc) as? WriteBack.Outcome.Merged)?.text ?: src)
  }

  @Test fun aScreenOfTheseValuesIngestsWithNoRawCodeAndWritesBackByteForByte() {
    val src = screen(
      """
      Surface(border = BorderStroke(1.dp, Color(0xFFD0D0D0))) { Text("solid") }
      Surface(border = ButtonDefaults.outlinedButtonBorder(enabled = false)) { Text("defaults") }
      Box(Modifier.height(intrinsicSize = IntrinsicSize.Min)) { Text("min") }
      HorizontalPager(state = rememberPagerState { 3 }, pageSize = PageSize.Fixed(200.dp)) { page -> Text("p") }
      """,
    )
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val doc = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    assertEquals(src, (WriteBack.attempt(src, doc, fileName = "S.kt", base = doc) as? WriteBack.Outcome.Merged)?.text ?: src)
    // An edit of the solid border's colour rewrites only that value.
    val surface = widgets(rec.root).first { it.type.contains(".Surface#") && it.props["border"] != null }
    val widthOnly = (surface.props["border"] as PropValue.Lit).copy(s = ComposeValues.read(expr("BorderStroke(3.dp, Color(0xFFD0D0D0))"), ComposeValues.BORDER_STROKE).let { (it as ComposeValues.Read.Ok).json })
    val edited = doc.apply(DocOp.SetProp(surface.handle, "border", widthOnly)).doc
    val out = WriteBack.attempt(src, edited, fileName = "S.kt", base = doc) as WriteBack.Outcome.Merged
    assertEquals(src.replace("BorderStroke(1.dp,", "BorderStroke(3.dp,"), out.text)
  }
}
