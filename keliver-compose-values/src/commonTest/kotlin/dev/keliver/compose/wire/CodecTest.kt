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
package dev.keliver.compose.wire

import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.HostDefaultBorderStroke
import dev.keliver.compose.foundation.ScrollStateCommand
import dev.keliver.compose.foundation.ScrollStateWire
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.lazy.LazyListStateWire
import dev.keliver.compose.foundation.lazy.ScrollCommand
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.CornerSize
import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.ColorScheme
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.RectangleShape
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.ui.graphics.painter.ColorPainter
import dev.keliver.compose.ui.graphics.painter.Painter
import dev.keliver.compose.ui.graphics.painter.VectorPainter
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

@OptIn(KeliverGeneratedApi::class)
class CodecTest {
  private fun <T> roundTrip(serializer: KSerializer<T>, value: T, wire: String) {
    val text = Json.encodeToString(serializer, value)

    // Kotlin/JS writes 0.0f as 0; compare without trailing ".0".
    fun norm(s: String) = s.replace(Regex("(\\d)\\.0(?=[,\\]}]|$)"), "$1")
    assertEquals(norm(wire), norm(text))
    assertEquals(value, Json.decodeFromString(serializer, text))
  }

  @Test fun units() {
    roundTrip(Dp.serializer(), 16.dp, "16")
    roundTrip(Dp.serializer(), 1.5.dp, "1.5")
    roundTrip(Dp.serializer(), Dp.Infinity, "\"inf\"")
    roundTrip(Dp.serializer(), Dp(Float.NEGATIVE_INFINITY), "\"-inf\"")
    roundTrip(TextUnit.serializer(), 14.sp, "\"14sp\"")
    roundTrip(TextUnit.serializer(), TextUnit.Unspecified, "\"u\"")
  }

  @Test fun colours() {
    roundTrip(Color.serializer(), Color(0xFF1F1F1F), "4280229663")
    roundTrip(Color.serializer(), Color.Unspecified, "\"u\"")
    roundTrip(Color.serializer(), ColorScheme.Host.primary, "{\"ref\":\"colorScheme.primary\"}")
    roundTrip(Color.serializer(), ColorScheme.Host.primary.copy(alpha = 0f), "{\"ref\":\"colorScheme.primary\",\"a\":0}")
  }

  @Test fun layout() {
    roundTrip(Alignment.serializer(), Alignment.Center, "[0.0,0.0]")
    roundTrip(Alignment.Vertical.serializer(), Alignment.CenterVertically, "0")
    roundTrip(Arrangement.Horizontal.serializer(), Arrangement.SpaceBetween, "\"sb\"")
    roundTrip(Arrangement.Vertical.serializer(), Arrangement.spacedBy(8.dp), "{\"sp\":8}")
    roundTrip(PaddingValues.serializer(), PaddingValues(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp), "[1,2,3,4]")
    roundTrip(ScrollStateWire.serializer(), ScrollStateWire(0, null), "0")
    roundTrip(ScrollStateWire.serializer(), ScrollStateWire(10, ScrollStateCommand(2, 300, true)), "{\"i\":10,\"c\":[2,300,true]}")
    roundTrip(ScrollStateWire.serializer(), ScrollStateWire(10, ScrollStateCommand(2, 300, true), stateId = 77), "{\"i\":10,\"s\":77,\"c\":[2,300,true]}")
  }

  /** Compose's corner forms in dp and percent, on the shapes' one wire form (four corners). */
  @Test fun cornerForms() {
    roundTrip(Shape.serializer(), CutCornerShape(topStart = 8.dp), "{\"cut\":[8,0,0,0]}")
    roundTrip(Shape.serializer(), CutCornerShape(8.dp, 4.dp, 2.dp, 1.dp), "{\"cut\":[8,4,2,1]}")
    roundTrip(Shape.serializer(), CutCornerShape(topStartPercent = 10, bottomEndPercent = 20), "{\"cut\":[\"10%\",\"0%\",\"20%\",\"0%\"]}")
    roundTrip(Shape.serializer(), RoundedCornerShape(topEndPercent = 30), "{\"rr\":[\"0%\",\"30%\",\"0%\",\"0%\"]}")
    roundTrip(Shape.serializer(), CutCornerShape(CornerSize(6.dp)), "{\"cut\":[6,6,6,6]}")
    // One argument is the one-size form, as in Compose.
    assertEquals(CutCornerShape(CornerSize(8.dp)), CutCornerShape(8.dp))
    assertEquals(RoundedCornerShape(CornerSize(50)), RoundedCornerShape(50))
  }

  @Test fun shapesAndText() {
    roundTrip(Shape.serializer(), RoundedCornerShape(12.dp), "{\"rr\":[12,12,12,12]}")
    roundTrip(Shape.serializer(), CircleShape, "{\"rr\":[\"50%\",\"50%\",\"50%\",\"50%\"]}")
    roundTrip(Shape.serializer(), RectangleShape, "\"rect\"")
    roundTrip(TextStyle.serializer(), Typography.Host.titleMedium.copy(fontWeight = FontWeight.Bold), "{\"ref\":\"typography.titleMedium\",\"set\":{\"fontWeight\":700}}")
  }

  /** Review of #576, blocking 2: `copy` is Compose's (`copy(width, brush)`); `stroke.copy(width = 4.dp)` keeps a gradient. */
  @Test fun borderStrokeCopyIsComposesAndKeepsTheBrush() {
    val gradient = dev.keliver.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFFFF0000), Color(0xFF0000FF)))
    val gradientBorder = BorderStroke(2.dp, gradient)
    val widened = gradientBorder.copy(width = 4.dp)
    assertEquals(gradient, widened.brush, "the gradient survives a copy of the width")
    assertEquals(BorderStroke(4.dp, gradient), widened)
    val solid = BorderStroke(1.dp, Color(0xFF00FF00))
    assertEquals(BorderStroke(3.dp, Color(0xFF00FF00)), solid.copy(width = 3.dp))
    assertEquals(BorderStroke(1.dp, gradient), solid.copy(brush = gradient))
    assertEquals(BorderStroke(2.dp, Color(0xFF00FF00)), gradientBorder.copy(brush = dev.keliver.compose.ui.graphics.SolidColor(Color(0xFF00FF00))))
  }

  /** Review of #576 (item 5): a copy of a border a `*Defaults` factory made would be an invisible one (no width, no colour): refused. */
  @Test fun aCopyOfADefaultsBorderIsRefused() {
    val made = BorderStroke.ofCall(DefaultsCall(7, mapOf(1 to defaultsArg(true))))
    assertFailsWith<UnsupportedOperationException> { made.copy(width = 4.dp) }
    assertFailsWith<UnsupportedOperationException> { BorderStroke.ExplicitNull.copy(brush = dev.keliver.compose.ui.graphics.SolidColor(Color(0xFF00FF00))) }
  }

  @Test fun gateBValues() {
    roundTrip(BorderStroke.serializer(), BorderStroke(1.dp, Color(0xFFD0D0D0)), "{\"w\":1,\"c\":4291875024}")
    roundTrip(BorderStroke.serializer(), BorderStroke.ofCall(DefaultsCall(7, mapOf(1 to defaultsArg(true)))), "{\"f\":7,\"a\":{\"1\":true}}")
    roundTrip(BorderStroke.serializer(), BorderStroke.ExplicitNull, "{\"f\":0}")
    roundTrip(Painter.serializer(), VectorPainter.of(ImageVector("Filled.Info")), "{\"vec\":\"Filled.Info\"}")
    roundTrip(Painter.serializer(), ColorPainter(ColorScheme.Host.primary), "{\"color\":{\"ref\":\"colorScheme.primary\"}}")
    // MS4-08: an explicit null where the default is a painter; the stand-in for a border only the host knows is no border a screen makes.
    roundTrip(Painter.serializer(), Painter.ExplicitNull, "{\"null\":1}")
    assertEquals(false, HostDefaultBorderStroke == BorderStroke.ExplicitNull || HostDefaultBorderStroke == BorderStroke(1.dp, Color(0xFFD0D0D0)))
    // MS4-13: a painter and a font family the host registered by name.
    roundTrip(Painter.serializer(), dev.keliver.compose.ui.graphics.painter.hostPainter("logo"), "{\"res\":\"logo\"}")
    roundTrip(dev.keliver.compose.ui.text.font.FontFamily.serializer(), dev.keliver.compose.ui.text.font.FontFamily.named("Brand"), "\"Brand\"")
    // §61: a picture of the guest's bundle.
    val sha = "0123456789abcdef".repeat(4)
    roundTrip(Painter.serializer(), dev.keliver.compose.ui.graphics.painter.BundledPicturePainter.of(sha, 20f, 10.5f), "{\"file\":\"$sha\",\"w\":20,\"h\":10.5}")
    roundTrip(ColorFilter.serializer(), ColorFilter.tint(Color.White), "{\"tint\":4294967295,\"bm\":5}")
    roundTrip(LazyListStateWire.serializer(), LazyListStateWire(3, 0, null), "{\"i\":3,\"o\":0}")
    roundTrip(LazyListStateWire.serializer(), LazyListStateWire(0, 0, ScrollCommand(2, 42, 8, true)), "{\"i\":0,\"o\":0,\"c\":[2,42,8,true]}")
    roundTrip(LazyListStateWire.serializer(), LazyListStateWire(0, 0, ScrollCommand(2, 42, 8, true), stateId = 9), "{\"i\":0,\"o\":0,\"s\":9,\"c\":[2,42,8,true]}")
    roundTrip(LazyListStateWire.serializer(), LazyListStateWire(3, 0, null, turn = 2, startIndex = 40, startOffset = 30), "{\"i\":3,\"o\":0,\"p\":[2,40,30]}")
  }

  @Test fun defaultsCallArguments() {
    val call = DefaultsCall(3, mapOf(1 to defaultsArg(ColorScheme.Host.primary), 2 to defaultsArg(2.dp)))
    assertEquals(ColorScheme.Host.primary, call.arg<Color>(1))
    assertEquals(2.dp, call.arg<Dp>(2))
    assertEquals(null, call.arg<Dp>(3))
    assertEquals(call, DefaultsCall.fromJson(call.toJson()))
  }

  @Test fun defaultsColourReferences() {
    // A generated `*Defaults` colour is a reference like a theme colour, with its own name.
    val divider = Color.reference("DividerDefaults.color")
    assertEquals("DividerDefaults.color", divider.referenceName)
    roundTrip(Color.serializer(), divider, "{\"ref\":\"DividerDefaults.color\"}")
    // A reference's alpha is a byte (0.5f packs as 128/255), so compare values, not text.
    val faded = divider.copy(alpha = 0.5f)
    assertEquals(faded, Json.decodeFromString(Color.serializer(), Json.encodeToString(Color.serializer(), faded)))
    assertEquals(128, kotlin.math.round(faded.alpha * 255f).toInt())
  }
}
