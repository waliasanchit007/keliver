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
import androidx.compose.foundation.text.KeyboardOptions as HostKeyboardOptions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Offset as HostOffset
import androidx.compose.ui.graphics.BlurEffect as HostBlurEffect
import androidx.compose.ui.graphics.Brush as HostBrush
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.OffsetEffect as HostOffsetEffect
import androidx.compose.ui.graphics.TileMode as HostTileMode
import androidx.compose.ui.graphics.drawscope.Stroke as HostStroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo as HostProgressBarRangeInfo
import androidx.compose.ui.text.TextRange as HostTextRange
import androidx.compose.ui.text.TextStyle as HostTextStyle
import androidx.compose.ui.text.font.FontWeight as HostFontWeight
import androidx.compose.ui.text.input.ImeAction as HostImeAction
import androidx.compose.ui.text.input.TextFieldValue as HostTextFieldValue
import androidx.compose.ui.text.style.BaselineShift as HostBaselineShift
import androidx.compose.ui.text.style.TextAlign as HostTextAlign
import androidx.compose.ui.unit.dp as hostDp
import androidx.compose.ui.unit.sp as hostSp
import dev.keliver.calls.compose.foundation.shape.RoundedCornerShape
import dev.keliver.calls.compose.foundation.text.KeyboardOptions
import dev.keliver.calls.compose.ui.graphics.Brush
import dev.keliver.calls.compose.ui.graphics.Shape
import dev.keliver.calls.compose.ui.graphics.TileMode
import dev.keliver.calls.compose.ui.graphics.drawscope.Stroke
import dev.keliver.calls.compose.ui.text.TextStyle
import dev.keliver.calls.compose.ui.text.font.FontWeight
import dev.keliver.calls.compose.ui.text.input.ImeAction
import dev.keliver.calls.compose.ui.text.style.TextAlign
import dev.keliver.calls.runtime.CallRecorded
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.graphics.BlurEffect
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.OffsetEffect
import dev.keliver.compose.ui.semantics.ProgressBarRangeInfo
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.Json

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

  /**
   * Design §45.2, ONE `TextRange` and the hand-written `TextFieldValue` (in core-compose; its guest half is tested against Compose in
   * core-composeui's `TextFieldValueMirrorTest`): it crosses as calls 647, 530 and 531, which the host replays unchanged. The tags
   * are pinned here, on every platform: no wire and no lock change.
   */
  @Test fun theHostReplaysTheTextFieldValueCalls() {
    fun host(json: String): Any = GeneratedReplay.replay(Json.parseToJsonElement(json))
    assertEquals(
      HostTextFieldValue("abc", HostTextRange(2)),
      host("""{"call":647,"args":{"text":"abc","selection":{"call":530,"args":{"index":2}}}}"""),
    )
    assertEquals(
      HostTextFieldValue("abcdef", HostTextRange(1, 4), HostTextRange(0, 2)),
      host("""{"call":647,"args":{"text":"abcdef","selection":{"call":531,"args":{"start":1,"end":4}},"composition":{"call":531,"args":{"start":0,"end":2}}}}"""),
    )
    // A reversed selection keeps its direction across the wire.
    assertEquals(
      HostTextFieldValue("abcdef", HostTextRange(5, 1)),
      host("""{"call":647,"args":{"text":"abcdef","selection":{"call":531,"args":{"start":5,"end":1}}}}"""),
    )
    // No selection sent is Compose's default (TextRange.Zero), the host's to evaluate.
    assertEquals(HostTextFieldValue("x"), host("""{"call":647,"args":{"text":"x"}}"""))
  }

  /** A text's baseline shift in a recorded drawing has the limit it has in a widget's text; any other is the one Compose makes. */
  @Test fun aBaselineShiftIsLimited() {
    fun shift(v: String): Any = GeneratedReplay.replay(Json.parseToJsonElement("""{"call":657,"args":{"multiplier":$v}}"""))
    assertEquals(HostBaselineShift(10f), shift("1e30"))
    assertEquals(HostBaselineShift(-10f), shift("-1e30"))
    for (v in listOf(-10f, -0.5f, 0f, 0.5f, 10f)) assertEquals(HostBaselineShift(v), shift("$v"))
  }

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

  /**
   * MS4-08: `KeyboardOptions.copy` keeps `autoCorrectEnabled` when it is left out and clears it when it is null. A Boolean has no stand-in
   * for "left out", so the guest has a `copy` with it and one without. `showKeyboardOnFocus` is cleared either way: its default is null.
   */
  @Test fun anExplicitNullBooleanClearsWhatCopyWouldKeep() {
    val base = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next, showKeyboardOnFocus = false)
    val hostBase = HostKeyboardOptions(autoCorrectEnabled = false, imeAction = HostImeAction.Next, showKeyboardOnFocus = false)
    assertEquals(hostBase, replay(base))
    assertEquals(hostBase.copy(imeAction = HostImeAction.Done), replay(base.copy(imeAction = ImeAction.Done)))
    assertEquals(hostBase.copy(autoCorrectEnabled = null), replay(base.copy(autoCorrectEnabled = null)))
    assertEquals(hostBase.copy(showKeyboardOnFocus = null), replay(base.copy(showKeyboardOnFocus = null)))
    assertEquals(hostBase.copy(autoCorrectEnabled = null, showKeyboardOnFocus = null), replay(base.copy(autoCorrectEnabled = null, showKeyboardOnFocus = null)))
    assertEquals(
      hostBase.copy(autoCorrectEnabled = true, imeAction = HostImeAction.Done, showKeyboardOnFocus = null),
      replay(base.copy(autoCorrectEnabled = true, imeAction = ImeAction.Done, showKeyboardOnFocus = null)),
    )
    // Compose's copy keeps every property but this one, whose default is null: left out, it is cleared. The guest reads back the same.
    assertEquals(null, hostBase.copy(imeAction = HostImeAction.Done).showKeyboardOnFocus)
    assertEquals(null, base.copy(imeAction = ImeAction.Done).showKeyboardOnFocus)
    assertEquals(false, base.copy(showKeyboardOnFocus = false).showKeyboardOnFocus)
    // On the wire: absent, or JSON null.
    assertEquals(false, base.copy(imeAction = ImeAction.Done).call.args.containsKey("autoCorrectEnabled"))
    assertEquals(true, base.copy(autoCorrectEnabled = null).call.toJson().toString().contains(""""args":{"autoCorrectEnabled":null}"""))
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

  /** The layer effects by the names a screen imports, with the `TileMode` a screen has. */
  @Test fun aRenderEffectIsComposesOwn() {
    val decal = dev.keliver.compose.ui.graphics.TileMode.Decal
    assertEquals(HostBlurEffect(8f, 4f), replay(BlurEffect(8f, 4f)))
    assertEquals(HostBlurEffect(8f, 4f, HostTileMode.Decal), replay(BlurEffect(8f, 4f, decal)))
    assertEquals(HostBlurEffect(null, 3f), replay(BlurEffect(null, 3f)))
    val moved = HostOffsetEffect(HostBlurEffect(8f, 4f), HostOffset(1f, 2f))
    assertEquals(moved, replay(OffsetEffect(BlurEffect(8f, 4f), Offset(1f, 2f))))
    assertEquals(HostBlurEffect(moved, 3f, 3f, HostTileMode.Decal), replay(BlurEffect(OffsetEffect(BlurEffect(8f, 4f), Offset(1f, 2f)), 3f, edgeTreatment = decal)))
  }

  /** Kotlin's own `0f..1f` crosses as its two ends. */
  @Test fun aProgressRangeIsComposesOwn() {
    assertEquals(HostProgressBarRangeInfo(0.5f, 0f..1f), replay(ProgressBarRangeInfo(0.5f, 0f..1f)))
    assertEquals(HostProgressBarRangeInfo(0.1f, 0.1f..6.3f, 4), replay(ProgressBarRangeInfo(0.1f, 0.1f..6.3f, steps = 4)))
    assertEquals(HostProgressBarRangeInfo.Indeterminate, replay(ProgressBarRangeInfo.Indeterminate))
    // The constant's fields read in the guest as Compose's own do.
    val guest = ProgressBarRangeInfo.Indeterminate
    val host = HostProgressBarRangeInfo.Indeterminate
    assertEquals(Triple(host.current, host.range, host.steps), Triple(guest.current, guest.range, guest.steps))
  }

  /**
   * Floats that are not binary-exact.A target may print a Float shortest-as-float ("0.1") or as the
   * double it widens to ("0.10000000149011612"); the decoder must give the same value for every
   * spelling, and a value encoded on THIS target must read back as the same number. The test runs on
   * every target the module has (jvm, js, wasmJs): each decodes the spellings the others print and
   * reads back its own. One test process cannot run two targets, so the JS-encode to JVM-decode
   * crossing is covered by those two halves, not by one assertion.
   */
  @Test fun nonBinaryExactFloatsCrossTargets() {
    // Kotlin/JS keeps a Float as an unrounded double, so values are compared within one Float ulp.
    fun near(expected: Double, actual: Float, what: String) =
      assertEquals(true, kotlin.math.abs(expected - actual.toDouble()) <= kotlin.math.abs(expected) * 1.2e-7, "$what: expected $expected, got $actual")
    val third = 1.0 / 3.0
    for (text in listOf("[0.1,0.3333333432674408]", "[0.1,0.33333334]", "[0.10000000149011612,0.33333334]")) {
      val o = decodeOffset(Json.parseToJsonElement(text))
      near(0.1, o.x, text)
      near(third, o.y, text)
    }
    val r = decodeRect(Json.parseToJsonElement("[0.10000000149011612,0.3333333432674408,2.2,7.3]"))
    listOf(0.1, third, 2.2, 7.3).zip(listOf(r.left, r.top, r.right, r.bottom)).forEach { (e, a) -> near(e, a, "rect") }
    // This target's own encoding, read back.
    val wire = dev.keliver.calls.compose.ui.geometry.offsetWire(Offset(0.1f, 1f / 3f)).toString()
    val back = decodeOffset(Json.parseToJsonElement(wire))
    near(0.1, back.x, wire)
    near(third, back.y, wire)
    val rectWire = dev.keliver.calls.compose.ui.geometry.rectWire(androidx.compose.ui.geometry.Rect(0.1f, 1f / 3f, 2.2f, 7.3f)).toString()
    val rb = decodeRect(Json.parseToJsonElement(rectWire))
    listOf(0.1, third, 2.2, 7.3).zip(listOf(rb.left, rb.top, rb.right, rb.bottom)).forEach { (e, a) -> near(e, a, rectWire) }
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
