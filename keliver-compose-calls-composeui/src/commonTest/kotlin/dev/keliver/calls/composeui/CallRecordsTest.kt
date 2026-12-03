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
@file:OptIn(InternalCallApi::class)

package dev.keliver.calls.composeui

import androidx.compose.foundation.shape.RoundedCornerShape as HostRoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Offset as HostOffset
import androidx.compose.ui.graphics.Brush as HostBrush
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.TileMode as HostTileMode
import androidx.compose.ui.graphics.drawscope.Stroke as HostStroke
import androidx.compose.ui.text.TextStyle as HostTextStyle
import androidx.compose.ui.text.font.FontWeight as HostFontWeight
import androidx.compose.ui.text.style.TextAlign as HostTextAlign
import androidx.compose.ui.unit.dp as hostDp
import androidx.compose.ui.unit.sp as hostSp
import dev.keliver.calls.compose.foundation.shape.RoundedCornerShape
import dev.keliver.calls.compose.ui.graphics.Brush
import dev.keliver.calls.compose.ui.graphics.Shape
import dev.keliver.calls.compose.ui.graphics.TileMode
import dev.keliver.calls.compose.ui.graphics.drawscope.Stroke
import dev.keliver.calls.compose.ui.text.TextStyle
import dev.keliver.calls.compose.ui.text.font.FontWeight
import dev.keliver.calls.compose.ui.text.style.TextAlign
import dev.keliver.calls.runtime.CallRecorded
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-42 (G1): a value built in the guest with the generated mirrors crosses as the call that built
 * it, and the host's generated replay makes the same call. The result equals the value Compose builds
 * from the same source text. Moved from #312's spike (docs/COMPOSE_GENERIC_MECHANISMS.md §1.1) and
 * extended with the product's lock tags, receiver call records and readable properties. It runs on the
 * JVM, JS, wasm and the iOS simulator: the guest half is common code, and so is Compose's.
 *
 * The call crosses as JSON text, which is what a protocol property of a call record carries; the
 * lock tags below are pinned on purpose: a tag never changes (values.lock.json is append-only).
 */
class CallRecordsTest {
  /** Through JSON text, as the protocol carries it. */
  private fun replay(v: CallRecorded): Any = GeneratedReplay.replay(Json.parseToJsonElement(v.call.toJson().toString()))

  @Test fun roundedCornerShape() {
    val guest = RoundedCornerShape(8.dp)
    // The wire: the declaration's tag in the shared values lock, not a string id; arguments by parameter name.
    assertEquals("""{"call":${Tags.ROUNDED_CORNER_SHAPE_SIZE},"args":{"size":8}}""", guest.call.toJson().toString())
    assertEquals(HostRoundedCornerShape(8.hostDp), replay(guest))
    // A RoundedCornerShape is a Shape in the guest too (its mirror implements Shape's mirror).
    val shape: Shape = guest
    assertEquals(guest, shape)
  }

  @Test fun textStyle() {
    val guest = TextStyle(color = Color(0xFF112233), fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, letterSpacing = 0.5.sp)
    val native = HostTextStyle(color = HostColor(0xFF112233), fontSize = 18.hostSp, fontWeight = HostFontWeight.Bold, textAlign = HostTextAlign.Center, letterSpacing = 0.5.hostSp)
    assertEquals(native, replay(guest))
    // Nested call records: a constructor-made FontWeight inside a TextStyle.
    assertEquals(HostTextStyle(fontWeight = HostFontWeight(600)), replay(TextStyle(fontWeight = FontWeight(600))))
  }

  @Test fun leftOutArgumentsTakeComposesDefaultOnTheHost() {
    // TextStyle() crosses with no arguments.
    assertEquals("""{"call":${Tags.TEXT_STYLE_CTOR}}""", TextStyle().call.toJson().toString())
    assertEquals(HostTextStyle.Default, replay(TextStyle()))
    // Brush.linearGradient's start, end and tileMode defaults (Offset.Zero, Offset.Infinite, TileMode.Clamp) are the host's.
    assertEquals(HostBrush.linearGradient(listOf(HostColor.Red, HostColor.Blue)), replay(Brush.linearGradient(listOf(Color.Red, Color.Blue))))
  }

  @Test fun brushLinearGradient() {
    val guest = Brush.linearGradient(colors = listOf(Color.Red, Color.Blue), start = Offset(0f, 0f), end = Offset(100f, 0f), tileMode = TileMode.Mirror)
    val native = HostBrush.linearGradient(colors = listOf(HostColor.Red, HostColor.Blue), start = HostOffset(0f, 0f), end = HostOffset(100f, 0f), tileMode = HostTileMode.Mirror)
    assertEquals(native, replay(guest))
  }

  @Test fun stroke() {
    assertEquals(HostStroke(width = 3f), replay(Stroke(width = 3f)))
  }

  /** `typography.titleMedium.copy(…)`: a call on a recorded value, carrying the receiver. */
  @Test fun receiverCallRecord() {
    val base = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium)
    val guest = base.copy(color = Color(0xFF445566), fontSize = 20.sp)
    val native = HostTextStyle(fontSize = 16.hostSp, fontWeight = HostFontWeight.Medium).copy(color = HostColor(0xFF445566), fontSize = 20.hostSp)
    assertEquals(native, replay(guest))
    // The receiver is part of the wire.
    assertEquals(true, guest.call.toJson().toString().contains(""""on":{"call":"""))
  }

  /** Design §5 case 1: a constructor-backed property is readable, because the guest holds the arguments. */
  @Test fun readableConstructorBackedProperties() {
    val style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)
    assertEquals(18.sp, style.fontSize)
    assertEquals(FontWeight.Bold, style.fontWeight)
    // Not passed: Compose's default, copied into the guest.
    assertEquals(dev.keliver.compose.ui.unit.TextUnit.Unspecified, style.letterSpacing)
    // A copy keeps the fields it did not change.
    assertEquals(24.sp, style.copy(fontSize = 24.sp).fontSize)
    assertEquals(FontWeight.Bold, style.copy(fontSize = 24.sp).fontWeight)
    // A value a factory or constant made has no fields in the guest: the read says why, at run time.
    val error = assertFailsWith<IllegalStateException> { FontWeight.Bold.weight }
    assertEquals(true, "not readable" in error.message.orEmpty())
  }

  /**
   * M2 (review of #339): a property is readable only when every constructor takes it. `TextStyle`'s
   * `brush`, `alpha` and `color` are not (the brush constructor has no `color`, the colour one no
   * `brush` or `alpha`), so a guest read is a compile-time error, where the old rule threw on `!!`
   * (`brush`), answered NaN (`alpha`), or kept a stale colour after `copy(brush = …)`. Compose's own
   * answers, which those reads would have had to match:
   */
  @Test fun composesOwnAnswersForTheFieldsThatAreNotReadable() {
    assertEquals(null, HostTextStyle(color = HostColor.Red).brush)
    assertEquals(1f, HostTextStyle(color = HostColor.Red).alpha)
    val b = HostBrush.linearGradient(listOf(HostColor.Red, HostColor.Blue))
    assertEquals(HostColor.Unspecified, HostTextStyle(color = HostColor.Red).copy(brush = b).color)
    // The guest holds no fields for those, and the readable ones still match Compose's.
    val guest = TextStyle(color = Color(0xFFFF0000), fontSize = 12.sp)
    assertEquals(12.sp, guest.fontSize)
    assertEquals(HostTextStyle(color = HostColor(0xFFFF0000), fontSize = 12.hostSp).fontSize, (replay(guest) as HostTextStyle).fontSize)
  }

  /** M3: an explicit `null` is a different call from leaving the argument out, for a nullable parameter whose default is not null. */
  @Test fun anExplicitNullIsNotTheSameAsNotPassed() {
    val base = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold)
    val hostBase = HostTextStyle(fontSize = 16.hostSp, fontWeight = HostFontWeight.Bold)
    // Not passed: copy keeps the receiver's weight, as before.
    assertEquals(hostBase.copy(fontSize = 20.hostSp), replay(base.copy(fontSize = 20.sp)))
    assertEquals(FontWeight.Bold, base.copy(fontSize = 20.sp).fontWeight)
    // Explicit null: Compose clears it, on the host and in the guest's values.
    val cleared = base.copy(fontWeight = null)
    assertEquals(null, (replay(cleared) as HostTextStyle).fontWeight)
    assertEquals(hostBase.copy(fontWeight = null), replay(cleared))
    assertEquals(null, cleared.fontWeight)
    assertEquals(16.sp, cleared.fontSize)
    assertNotEquals(base.copy(), cleared)
    // On the wire: absent, or JSON null.
    assertEquals(false, base.copy(fontSize = 20.sp).call.args.containsKey("fontWeight"))
    assertEquals(true, cleared.call.args.containsKey("fontWeight"))
    assertEquals(true, cleared.call.toJson().toString().contains(""""args":{"fontWeight":null}"""))
  }

  @Test fun anExplicitNullSizeTransformIsKept() {
    val enter = dev.keliver.calls.compose.animation.fadeIn()
    val exit = dev.keliver.calls.compose.animation.fadeOut()
    val defaulted = replay(dev.keliver.calls.compose.animation.ContentTransform(enter, exit)) as androidx.compose.animation.ContentTransform
    assertNotEquals(null, defaulted.sizeTransform, "Compose's default is a real SizeTransform")
    val none = replay(dev.keliver.calls.compose.animation.ContentTransform(enter, exit, sizeTransform = null)) as androidx.compose.animation.ContentTransform
    assertEquals(null, none.sizeTransform)
  }

  /** A primitive Float that JSON cannot write (NaN, infinity) crosses as a string, and the host reads it back. */
  @Test fun nonFinitePrimitiveFloatsCross() {
    val inf = Stroke(width = Float.POSITIVE_INFINITY)
    assertEquals(true, inf.call.toJson().toString().contains(""""width":"inf""""))
    assertEquals(Float.POSITIVE_INFINITY, (replay(inf) as HostStroke).width)
    assertEquals(Float.NEGATIVE_INFINITY, (replay(Stroke(width = Float.NEGATIVE_INFINITY)) as HostStroke).width)
    assertEquals(true, (replay(Stroke(width = Float.NaN)) as HostStroke).width.isNaN())
    // A finite one is still a number.
    assertEquals(true, Stroke(width = 3f).call.toJson().toString().contains(""""width":3""") && !Stroke(width = 3f).call.toJson().toString().contains(""""width":"3"""))
  }

  /** MS4-13 (C1-lite): the guest's Offset, Size and Rect are Compose's own; they cross as arrays of floats. */
  @Test fun offsetSizeAndRectRoundTrip() {
    val rect = androidx.compose.ui.geometry.Rect(1f, 2f, 30f, 40f)
    val guest = dev.keliver.calls.compose.ui.geometry.RoundRect(rect, dev.keliver.calls.compose.ui.geometry.CornerRadius.Zero)
    // A float prints as 1.0 on the JVM and 1 on JS; the wire is four numbers either way.
    val wire = guest.call.toJson().toString().replace(".0,", ",").replace(".0]", "]")
    assertEquals(true, wire.contains(""""rect":[1,2,30,40]"""), wire)
    assertEquals(androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius.Zero), replay(guest))
    // Arithmetic is Compose's, in the guest: the guest sends the result.
    assertEquals(androidx.compose.ui.geometry.Rect(0f, 0f, 30f, 40f), rect.copy(left = 0f, top = 0f))
    assertEquals(HostOffset(15.5f, 21f), rect.center)
    // Non-finite and unspecified values survive the wire.
    val wide = Brush.linearGradient(listOf(Color.Red, Color.Blue), start = Offset.Zero, end = Offset.Infinite)
    assertEquals(HostBrush.linearGradient(listOf(HostColor.Red, HostColor.Blue), start = HostOffset.Zero, end = HostOffset.Infinite), replay(wide))
    assertEquals(HostOffset.Unspecified, decodeOffset(Json.parseToJsonElement(dev.keliver.calls.compose.ui.geometry.offsetWire(Offset.Unspecified).toString())))
    assertEquals(androidx.compose.ui.geometry.Size(3f, 4f), decodeSize(Json.parseToJsonElement(dev.keliver.calls.compose.ui.geometry.sizeWire(androidx.compose.ui.geometry.Size(3f, 4f)).toString())))
    assertEquals(androidx.compose.ui.geometry.Size.Unspecified, decodeSize(Json.parseToJsonElement(dev.keliver.calls.compose.ui.geometry.sizeWire(androidx.compose.ui.geometry.Size.Unspecified).toString())))
    val infRect = androidx.compose.ui.geometry.Rect(0f, 0f, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    assertEquals(infRect, decodeRect(Json.parseToJsonElement(dev.keliver.calls.compose.ui.geometry.rectWire(infRect).toString())))
  }

  /**
   * Floats that are not binary-exact. A target may print a Float shortest-as-float ("0.1", JVM) or as
   * the double it widens to ("0.10000000149011612", what JS and Wasm may print); the decoder must give
   * the same Float for either text, and a value encoded on THIS target must come back exactly. The
   * test runs on every target the module has (jvm, js, wasmJs), so each decodes both spellings; the
   * encoding half of a JS-to-JVM crossing is each target's own `toJson()` text read back here, since
   * one test process cannot run two targets.
   */
  @Test fun nonBinaryExactFloatsCrossTargets() {
    val third = 1f / 3f
    for (text in listOf("[0.1,0.3333333432674408]", "[0.1,0.33333334]", "[0.10000000149011612,0.33333334]")) {
      assertEquals(HostOffset(0.1f, third), decodeOffset(Json.parseToJsonElement(text)), text)
    }
    assertEquals(androidx.compose.ui.geometry.Rect(0.1f, third, 2.2f, 7.3f), decodeRect(Json.parseToJsonElement("[0.10000000149011612,0.3333333432674408,2.2,7.3]")))
    val sent = Offset(0.1f, third)
    val wire = dev.keliver.calls.compose.ui.geometry.offsetWire(sent).toString()
    assertEquals(sent, decodeOffset(Json.parseToJsonElement(wire)), wire)
    // Whatever this target prints, it is a spelling of the same Float.
    val numbers = Json.parseToJsonElement(wire).jsonArray.map { it.jsonPrimitive.double }
    assertEquals(listOf(0.1f, third), numbers.map { it.toFloat() }, wire)
    val rect = androidx.compose.ui.geometry.Rect(0.1f, third, 2.2f, 7.3f)
    val rectWire = dev.keliver.calls.compose.ui.geometry.rectWire(rect).toString()
    assertEquals(rect, decodeRect(Json.parseToJsonElement(rectWire)), rectWire)
  }

  @Test fun equalityIsTheCallsNotTheValues() {
    assertEquals(TextStyle(fontSize = 18.sp), TextStyle(fontSize = 18.sp))
    assertEquals(TextStyle(fontSize = 18.sp).hashCode(), TextStyle(fontSize = 18.sp).hashCode())
    // What breaks (the doc's list): equal Compose values from different calls are different records.
    assertNotEquals(TextStyle(), TextStyle(color = Color.Unspecified))
    assertNotEquals(FontWeight.Bold, FontWeight(700))
    assertEquals(HostFontWeight.Bold, HostFontWeight(700))
  }
}

/** Lock tags the test pins (values.lock.json never changes a tag). */
private object Tags {
  const val ROUNDED_CORNER_SHAPE_SIZE = 192
  const val TEXT_STYLE_CTOR = 534
}
