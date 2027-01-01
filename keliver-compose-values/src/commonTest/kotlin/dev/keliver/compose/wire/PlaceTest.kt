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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.BorderStrokeCodec
import dev.keliver.compose.material3.ColorScheme
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.ColorFilterCodec
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** Values read in one place and used in another (docs/COMPOSE_GENERATOR_DESIGN.md §51, "Places"): what crosses, and what a read answers. */
class PlaceTest {
  private val type = Typography.Host

  private fun sent(color: Color, use: Place) = ColorCodec.toJson(color.at(use)).toString()
  private fun sent(style: TextStyle, use: Place) = TextStyleCodec.toJson(style.at(use)).toString()

  /** `LocalContentColor.current` in a scope is what the scope provided: Compose's value, and it means the same everywhere. */
  @Test fun aScopesContentColorIsTheColorItProvided() {
    val scope = ScopePlace(ScreenPlace, givesTheme = false)
    assertEquals(Color.reference("LocalContentColor"), scope.contentColor)
    scope.providedColor = Color(0x80FF0000)
    assertEquals(Color(0x80FF0000), scope.contentColor)
    assertFalse(scope.contentColor.isPlaced)
    // A theme colour: the reference to it, and the reads follow the host's theme (the baseline here).
    scope.providedColor = ColorScheme.Host.primary
    assertEquals("""{"ref":"colorScheme.primary"}""", ColorCodec.toJson(scope.contentColor).toString())
    assertEquals(ColorScheme.Host.primary.green, scope.contentColor.green)
  }

  /** A content colour only the host knows says how far out it was read, and nothing when it is used where it was read. */
  @Test fun aContentColorCarriesTheDistanceToThePlaceItWasReadIn() {
    val button = SlotPlace(ScreenPlace, "Button.content")
    val scope = ScopePlace(button, givesTheme = false)
    val card = SlotPlace(scope, "Card.content")
    val screens = ScreenPlace.contentColor
    val buttons = button.contentColor
    assertEquals(Color.reference("LocalContentColor"), screens)
    assertNotEquals(screens, buttons)
    assertEquals("""{"ref":"LocalContentColor"}""", sent(screens, ScreenPlace))
    assertEquals("""{"ref":"LocalContentColor"}""", sent(buttons, button))
    // The scope provides no colour, so the button's is the one here: nothing extra.
    assertEquals(buttons, scope.contentColor)
    assertEquals("""{"ref":"LocalContentColor"}""", sent(buttons, scope))
    assertEquals("""{"ref":"LocalContentColor","up":2}""", sent(buttons, card))
    assertEquals("""{"ref":"LocalContentColor","up":3}""", sent(screens, card))
    assertEquals(sent(Color.reference("LocalContentColor", 0.2f), ScreenPlace).replace("}", ""","up":1}"""), sent(screens.copy(alpha = 0.2f), button))
    // A place that is not around the widget (a colour kept in a holder).
    assertEquals("""{"ref":"LocalContentColor","up":-1}""", sent(card.contentColor, button))
    // With a colour of the scope's own, the button's is one further out.
    scope.providedColor = Color.Red
    assertEquals("""{"ref":"LocalContentColor","up":1}""", sent(buttons, scope))
    // Sent once, it is not resolved again.
    assertEquals(screens.at(card), screens.at(card).at(button))
  }

  @Test fun theHostReadsTheDistance() {
    for ((json, up) in listOf(
      """{"ref":"LocalContentColor","up":2}""" to 2,
      """{"ref":"LocalContentColor","up":-1}""" to -1,
      """{"ref":"LocalContentColor"}""" to 0,
    )) {
      val read = Json.decodeFromString(ColorCodec, json)
      assertEquals(up, read.up)
      assertEquals(json, ColorCodec.toJson(read).toString())
      assertEquals(up, Json.decodeFromString(TextStyleCodec, json.replace("ContentColor", "TextStyle")).up)
      assertEquals(up, Json.decodeFromString(ShapeCodec, json.replace("LocalContentColor", "CardDefaults.shape")).let { (it as ShapeReference).up })
    }
    // Numbers no guest sends are an unknown place, not another one.
    assertEquals(-1, Json.decodeFromString(ColorCodec, """{"ref":"LocalContentColor","up":-7}""").up)
    assertEquals(-1, Json.decodeFromString(ColorCodec, """{"ref":"LocalContentColor","up":70000}""").up)
  }

  /** Design §61: what a widget takes with its style stands beside the style, and is no part of it. */
  @Test fun aStyleCarriesAValueForItsWidget() {
    val density = Json.parseToJsonElement("[2.0,1.2]")
    for ((style, json) in listOf(
      TextStyle.Default to """{"density":[2.0,1.2]}""",
      TextStyle(fontSize = 20.sp) to """{"set":{"fontSize":"20sp"},"density":[2.0,1.2]}""",
      TextStyle.reference("LocalTextStyle", 2) to """{"ref":"LocalTextStyle","up":2,"density":[2.0,1.2]}""",
    )) {
      val sent = style.carrying("density", density)
      assertEquals(json, TextStyleCodec.toJson(sent).toString())
      val read = Json.decodeFromString(TextStyleCodec, json)
      assertEquals(sent, read)
      assertEquals(density, read.carried!!["density"])
      assertEquals(emptyList(), read.wireProblems)
      // Two widgets with one style and two values are not the same property.
      assertNotEquals(style, sent)
      assertEquals(null, sent.copy(fontWeight = FontWeight.Bold).carried)
      assertEquals(setOf("density", "autoSize"), sent.carrying("autoSize", density).carried!!.keys)
    }
    assertEquals(null, Json.decodeFromString(TextStyleCodec, """{"set":{"fontSize":"20sp"}}""").carried)
  }

  /** Every other colour is the same in every place. */
  @Test fun aLiteralAndAThemeColorHaveNoPlace() {
    val button = SlotPlace(ScreenPlace, "Button.content")
    for (color in listOf(Color.Red, Color.Unspecified, Color.Transparent, ColorScheme.Host.primary, ColorScheme.Host.surface.copy(alpha = 0.3f))) {
      assertFalse(color.isPlaced)
      assertEquals(color, color.at(button))
      assertEquals(0, color.up)
    }
  }

  /** `LocalTextStyle.current`: a style the guest set is that style; the screen's own and a library slot's are references. */
  @Test fun aTextStyleCarriesTheDistanceToThePlaceItWasReadIn() {
    val scope = ScopePlace(ScreenPlace, givesTheme = false)
    val card = SlotPlace(scope, "Card.content")
    val screens = ScreenPlace.textStyle(type)
    assertEquals("""{"ref":"LocalTextStyle"}""", sent(screens, ScreenPlace))
    assertEquals("""{"ref":"LocalTextStyle"}""", sent(scope.textStyle(type), scope))
    assertEquals("""{"ref":"LocalTextStyle","up":2}""", sent(screens, card))
    // A copy and a merge keep the place, and set their own field only.
    assertEquals("""{"ref":"LocalTextStyle","up":2,"set":{"lineHeight":"30sp"}}""", sent(screens.copy(lineHeight = 30.sp), card))
    assertEquals("""{"ref":"LocalTextStyle","up":2,"set":{"fontWeight":700}}""", sent(screens.merge(TextStyle(fontWeight = FontWeight.Bold)), card))
    val read = Json.decodeFromString(TextStyleCodec, """{"ref":"LocalTextStyle","up":2,"set":{"lineHeight":"30sp"}}""")
    assertEquals(2 to 30.sp, read.up to read.lineHeight)
  }

  /** `ProvideTextStyle(TextStyle(…))` is merged with what is around it, as in Compose; `LocalTextStyle provides …` replaces it. */
  @Test fun aStyleTheGuestSetIsThatStyle() {
    val outer = ScopePlace(ScreenPlace, givesTheme = false)
    outer.providedStyle = TextStyle(fontSize = 20.sp, color = Color.Blue)
    val inner = ScopePlace(outer, givesTheme = false)
    inner.providedStyle = TextStyle(fontWeight = FontWeight.Bold, color = Color.Red)
    inner.styleMerges = true
    val style = inner.textStyle(type)
    assertEquals(Triple(20.sp, FontWeight.Bold, Color.Red), Triple(style.fontSize, style.fontWeight, style.color))
    assertEquals(TextUnit.Unspecified, style.lineHeight)
    assertFalse(style.isPlaced)
    inner.styleMerges = false
    assertEquals(TextStyle(fontWeight = FontWeight.Bold, color = Color.Red), inner.textStyle(type))
  }

  /** A theme's style: the host has it, a read answers from the guest's copy of the theme. */
  @Test fun aThemesStyleIsReadFromTheTheme() {
    val scope = ScopePlace(ScreenPlace, givesTheme = false)
    val title = Typography(titleMedium = TextStyle(fontSize = 21.sp)).titleMedium
    scope.providedStyle = title
    scope.styleMerges = true
    assertEquals(21.sp, scope.textStyle(type).fontSize)
    val slot = SlotPlace(ScreenPlace, "Button.content")
    val theme = Typography(labelLarge = TextStyle(fontSize = 9.sp))
    val style = slot.textStyle(theme)
    assertEquals(9.sp, style.fontSize)
    assertEquals("""{"ref":"LocalTextStyle"}""", sent(style, slot))
    // Read again it is the same object, so a Text's default compares at once.
    assertSame(style, slot.textStyle(theme))
  }

  /** The values that hold a colour carry its place; a `*Defaults` colour, shape and call have one of their own. */
  @Test fun valuesMadeOfAPlacedColorCarryIt() {
    val button = SlotPlace(ScreenPlace, "Button.content")
    val screens = ScreenPlace.contentColor
    val up = """{"ref":"LocalContentColor","up":1}"""
    val border = BorderStroke(1.dp, screens)
    assertTrue(border.isPlaced)
    assertTrue(up in BorderStrokeCodec.toJson(border.at(button)).toString())
    assertEquals(BorderStrokeCodec.toJson(BorderStroke(1.dp, Color.reference("LocalContentColor"))), BorderStrokeCodec.toJson(border.at(ScreenPlace)))
    val brush = Brush.horizontalGradient(listOf(screens, Color.Red))
    assertTrue(brush.isPlaced)
    assertTrue(up in BrushCodec.toJson(brush.at(button)).toString())
    val filter = ColorFilter.tint(screens)
    assertTrue(filter.isPlaced)
    assertTrue(up in Json.encodeToString(ColorFilterCodec, filter.at(button)))
    val style = TextStyle(color = screens)
    assertTrue(style.isPlaced)
    assertTrue(up in sent(style, button))
  }

  /** What a `*Defaults` member gives is the theme's: no library slot changes it, a `MaterialTheme` of the guest's does. */
  @Test fun aDefaultsValueIsTheOneOfTheThemeItWasReadUnder() {
    val button = SlotPlace(ScreenPlace, "Button.content")
    val theme = ScopePlace(button, givesTheme = true)
    val color = Color.reference("DividerDefaults.color").readIn(ScreenPlace)
    assertEquals("""{"ref":"DividerDefaults.color"}""", sent(color, button))
    assertEquals("""{"ref":"DividerDefaults.color","up":2}""", sent(color, theme))
    val shape = ShapeReference.readIn("CardDefaults.shape", ScreenPlace)
    assertEquals("""{"ref":"CardDefaults.shape"}""", Json.encodeToString(ShapeCodec, shape.at(button)))
    assertEquals("""{"ref":"CardDefaults.shape","up":2}""", Json.encodeToString(ShapeCodec, shape.at(theme)))
    // A factory (`CardDefaults.cardColors()`) reads the content colour too, so its place is the slot it was called in.
    val call = DefaultsCall(3, emptyMap(), button)
    assertEquals("""{"f":3}""", call.inPlace(button).toJson().toString())
    assertEquals("""{"f":3,"up":1}""", call.inPlace(theme).toJson().toString())
    assertEquals(1, DefaultsCall.fromJson(call.inPlace(theme).toJson()).up)
    assertFalse(DefaultsCall(3).placed)
  }
}
