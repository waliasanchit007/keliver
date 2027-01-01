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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, ExperimentalCoroutinesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.ui.draw

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.animateColorAsState
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.core.compose.ExtraDrawBehindImpl
import dev.keliver.compose.core.compose.ExtraDrawWithContentImpl
import dev.keliver.compose.internal.rememberModifierEvents
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.compose.ui.graphics.drawscope.Fill
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.graphics.drawscope.translate
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.intl.LocaleList
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull

/**
 * docs/MOVING_DRAWINGS.md, "The message": a drawing recorded for a host that cannot move it says so in a debug build, once, with
 * the place, the value and what to do. What is sent does not change. For a host that can, the form follows the same drawing.
 */
class MovingDrawingMessageTest {
  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private val reports = mutableListOf<String>()
  private val sink = AnimationMismatches.sink

  @BeforeTest fun listen() {
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    AnimationMismatches.sink = sink
    AnimationMismatches.reset()
  }

  private var sent = ""

  /** Composes one widget with [modifier] on a host with [features], then again after [change]. */
  private fun TestScope.guest(features: Set<String>, change: () -> Unit = {}, modifier: @Composable () -> Modifier) {
    val clock = BroadcastFrameClock()
    val recomposer = Recomposer(coroutineContext + clock)
    val composition = Composition(NoNodes(), recomposer)
    var frame = 0L
    backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }

    // How a drawing follows is found over some frames (DrawingBudget).
    fun settle() = repeat(60) {
      Snapshot.sendApplyNotifications()
      runCurrent()
      frame += 16_000_000L
      clock.sendFrame(frame)
      runCurrent()
    }
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides features) {
        rememberModifierEvents(modifier()).modifier.forEach {
          if (it is ExtraDrawBehindImpl) sent = it.block
          if (it is ExtraDrawWithContentImpl) sent = it.block
        }
      }
    }
    settle()
    change()
    settle()
    composition.dispose()
    recomposer.cancel()
  }

  private val release = setOf(KeliverHostFeatures.RECORDED_DRAW_1)
  private val debug = release + KeliverHostFeatures.ANIMATION_AUDIT_1

  @Composable
  private fun gauge(target: Float): Modifier {
    val sweep by animateFloatAsState(target, label = "sweep")
    return Modifier.drawBehindAt("Canvas { … }") { drawArc(Color.Red, 0f, sweep, false) }
  }

  @Test fun aMovingValueReadInADrawingIsReportedOnceWithThePlaceAndWhatToDo() = runTest {
    val target = mutableStateOf(90f)
    guest(debug, change = { target.value = 180f }) { gauge(target.value) }
    assertEquals(1, reports.size, "$reports")
    val said = reports.single()
    assertTrue("`Canvas { … }` reads the animated value 'sweep' (animateFloatAsState)" in said, said)
    assertTrue("jumps to the target" in said && "graphicsLayer" in said && "Animatable" in said, said)
    assertTrue("180" in sent, "the drawing is at its target, as before: $sent")
  }

  @Test fun eachValueIsNamedAndAnInfiniteOneByItsCall() = runTest {
    guest(debug) {
      val width by animateDpAsState(4.dp)
      val turn by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "turn")
      Modifier.drawWithContent {
        drawContent()
        drawArc(Color.Red, turn, width.value, false)
      }
    }
    assertEquals(2, reports.size, "$reports")
    assertTrue(reports.all { "`Modifier.drawWithContent { … }`" in it }, "$reports")
    assertTrue(reports.any { "'turn' (rememberInfiniteTransition().animateFloat)" in it }, "$reports")
    assertTrue(reports.any { "animateDpAsState" in it && "give it a `label`" in it }, "$reports")
  }

  private val following = debug + KeliverHostFeatures.RECORDED_DRAW_2

  /** What was sent without the form, and the form or null. */
  private fun split(block: String): Pair<JsonArray, JsonObject?> {
    val all = Json.parseToJsonElement(block) as JsonArray
    val form = RecordedDrawForm.formOf(all) ?: return all to null
    return JsonArray(all.dropLast(1)) to form as JsonObject
  }

  @Test fun aHostThatFollowsGetsTheSameDrawingAndTheFormAfterIt() = runTest {
    val target = mutableStateOf(90f)
    guest(debug, change = { target.value = 180f }) { gauge(target.value) }
    val still = sent
    assertEquals(null, split(still).second, "0.5.0's host is sent 0.5.0's bytes")
    reports.clear()
    target.value = 90f
    guest(following, change = { target.value = 180f }) { gauge(target.value) }
    val (commands, form) = split(sent)
    assertEquals(still, commands.toString(), "the still drawing is byte for byte the one without the form")
    assertTrue(form != null && "parts" in form, sent)
    assertEquals(emptyList(), reports.toList())
    // Halfway: what the block draws there.
    val half = RecordedDrawForm.compile(form, commands).at(floatArrayOf(135f, 0f, 0f, 0f)).toString()
    assertTrue("\"sweepAngle\":135" in half, half)
  }

  /** What a release build leaves out of a text it leaves out of the trial runs too: the rest of the drawing still moves. */
  @OptIn(KeliverExperimentalApi::class)
  @Test
  fun aTextWithAStyleAHostCannotHaveStillMovesInARelease() = runTest {
    val target = mutableStateOf(0f)
    guest(release + KeliverHostFeatures.RECORDED_DRAW_2, change = { target.value = 1f }) {
      val x by animateFloatAsState(target.value, label = "x")
      Modifier.drawBehind {
        drawText("Jul", topLeft = Offset(10f * x, 0f), style = TextStyle(localeList = LocaleList("tr")))
        drawRect(Color.Red, size = Size(40f * x, 4f))
      }
    }
    val (commands, form) = split(sent)
    assertTrue("Jul" in commands.toString() && "\"tr\"" !in commands.toString(), "$commands")
    assertTrue(form != null && "parts" in form, sent)
    val half = RecordedDrawForm.compile(form, commands).at(floatArrayOf(0.5f, 0f, 0f, 0f)).toString()
    assertTrue("Jul" in half && "\"tr\"" !in half, half)
    assertEquals(1, reports.size, "what is left out is said once, not for each run: $reports")
  }

  @Test fun aValueWithOneTargetSoFarIsNamedAndNothingMoves() = runTest {
    guest(following) { gauge(90f) }
    val form = split(sent).second!!
    assertTrue("in" in form && "parts" !in form, sent)
  }

  @Test fun aColourFollowsItsAnimation() = runTest {
    val moved = mutableStateOf(false)
    guest(following, change = { moved.value = true }) {
      val tint by animateColorAsState(if (moved.value) Color(0xFF1E88E5) else Color(0xFFE53935), label = "tint")
      Modifier.drawBehind {
        drawRoundRect(tint, size = Size(70f, 30f), cornerRadius = CornerRadius(4f))
        drawRect(tint.copy(alpha = 0.5f), size = Size(70f, 30f))
      }
    }
    assertEquals(emptyList(), reports.toList())
    val (commands, form) = split(sent)
    assertTrue(form != null && "parts" in form, sent)
    // Grey.
    val at = RecordedDrawForm.compile(form, commands).at(floatArrayOf(1f, 0.2f, 0.2f, 0.2f)).toString()
    assertTrue("${0xFF333333}" in at && "${0x80333333}" in at, at)
  }

  @Test fun aCornerFollowsItsAnimation() = runTest {
    val moved = mutableStateOf(false)
    guest(following, change = { moved.value = true }) {
      val p by animateFloatAsState(if (moved.value) 1f else 0f, tween(400), label = "p")
      Modifier.drawBehind { drawRoundRect(Color.Red, size = Size(70f, 30f), cornerRadius = CornerRadius(4f + 10f * p)) }
    }
    assertEquals(emptyList(), reports.toList())
    val (commands, form) = split(sent)
    assertTrue(form != null && "parts" in form, sent)
    // A quarter of the way.
    val at = RecordedDrawForm.compile(form, commands).at(floatArrayOf(0.25f, 0f, 0f, 0f)).toString()
    assertTrue("${(6.5f.toRawBits().toLong() shl 32) or 6.5f.toRawBits().toLong()}" in at, at)
  }

  @Test fun aCapThatChangesIsAnotherDrawingAndNotANumber() = runTest {
    val target = mutableStateOf(0f)
    guest(following, change = { target.value = 1f }) {
      val p by animateFloatAsState(target.value, tween(400), label = "p")
      Modifier.drawBehind { drawLine(Color.Red, Offset.Zero, Offset(100f * p, 0f), strokeWidth = 4f, cap = if (p < 0.5f) StrokeCap.Butt else StrokeCap.Round) }
    }
    assertEquals(emptyList(), reports.toList())
    val (_, form) = split(sent)
    val parts = form!!.getValue("parts") as JsonArray
    assertEquals(listOf("[[0,null,0.5]]", "[[0,0.5,null]]"), parts.map { (it as JsonObject)["when"].toString() }.sortedDescending())
  }

  /**
   * Trial runs write a drawing's calls down as numbers (`FlatDrawScope`), not as the JSON that is sent. An argument left out there would
   * change on the way without a word: each argument of each such call moves or switches here, and the form must say what the call itself does.
   */
  @Test fun everyArgumentOfEveryCallThatIsWrittenAsNumbersFollows() = runTest {
    val red = Color(0xFFE53935)
    val blue = Color(0xFF1E88E5)
    val calls = mapOf<String, DrawScope.(Float) -> Unit>(
      "line" to { p -> drawLine(if (p < .5f) red else blue, Offset(p, 2f * p), Offset(3f * p, 4f * p), strokeWidth = 1f + p, alpha = p) },
      "line, cap" to { p -> drawLine(red, Offset(p, 0f), Offset.Zero, cap = if (p < .5f) StrokeCap.Round else StrokeCap.Square) },
      "line, no cap" to { p -> drawLine(red, Offset(p, 0f), Offset.Zero, cap = if (p < .5f) null else StrokeCap.Butt) },
      "line, no width" to { p -> if (p < .5f) drawLine(red, Offset(p, 0f), Offset.Zero, strokeWidth = 5f) else drawLine(red, Offset(p, 0f), Offset.Zero, alpha = .5f) },
      "rect" to { p -> drawRect(red, Offset(p, 2f * p), Size(3f * p, 4f * p), alpha = p, style = Stroke(5f * p, miter = 6f * p)) },
      "rect, filled or not" to { p -> drawRect(red, Offset(p, 0f), style = if (p < .5f) Fill else Stroke(2f)) },
      "rect, one argument or another" to { p -> if (p < .5f) drawRect(red, topLeft = Offset(5f, 6f)) else drawRect(red, size = Size(5f, 6f)) },
      "rect, join" to { p -> drawRect(red, Offset(p, 0f), style = Stroke(2f, join = if (p < .5f) StrokeJoin.Round else StrokeJoin.Bevel)) },
      "rect, stroke cap" to { p -> drawRect(red, Offset(p, 0f), style = Stroke(2f, cap = if (p < .5f) StrokeCap.Round else StrokeCap.Square)) },
      "rect, dashes" to { p -> drawRect(red, Offset(p, 0f), style = Stroke(2f, pathEffect = if (p < .5f) null else PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))) },
      "rect, blend mode" to { p -> drawRect(red, Offset(p, 0f), blendMode = if (p < .5f) null else BlendMode.Multiply) },
      "rect or oval" to { p -> if (p < .5f) drawRect(red, Offset(p, 0f)) else drawOval(red, Offset(p, 0f)) },
      "round rect" to { p -> drawRoundRect(red, Offset(p, 2f * p), Size(3f * p, 4f * p), CornerRadius(5f * p, 6f * p), Stroke(7f * p), alpha = p) },
      "circle" to { p -> drawCircle(red, 10f * p, Offset(p, 2f * p), alpha = p, style = Stroke(3f * p)) },
      "arc" to { p -> drawArc(red, 10f * p, 20f * p, true, Offset(p, 2f * p), Size(3f * p, 4f * p), alpha = p, style = Stroke(5f * p)) },
      "arc, to the centre" to { p -> drawArc(red, 10f * p, 20f, p < .5f) },
      "calls of both kinds, in order" to { p ->
        translate(4f * p, 0f) { drawRect(red, Offset(p, 0f)) }
        drawCircle(blue, 10f * p)
        translate(4f, 0f) { drawCircle(red, 3f) }
      },
    )
    for ((name, call) in calls) {
      sent = ""
      val target = mutableStateOf(0f)
      guest(following, change = { target.value = 1f }) {
        val p by animateFloatAsState(target.value, tween(400), label = "p")
        Modifier.drawBehind { call(p) }
      }
      assertEquals(emptyList(), reports.toList(), name)
      val (commands, form) = split(sent)
      assertTrue(form != null && "parts" in form, "$name: $sent")
      val compiled = RecordedDrawForm.compile(form, commands)
      for (p in listOf(0.125f, 0.25f, 0.4375f, 0.5625f, 0.75f, 0.9375f)) {
        guest(following) { Modifier.drawBehind { call(p) } }
        val moved = compiled.at(floatArrayOf(p, 0f, 0f, 0f)) ?: commands
        assertTrue(close(Json.parseToJsonElement(sent), moved), "$name at $p: expected $sent, was $moved")
      }
    }
  }

  /** The same JSON, with numbers off by less than a pixel shows. */
  private fun close(a: JsonElement, b: JsonElement, name: String = ""): Boolean = when (a) {
    is JsonObject -> b is JsonObject && a.keys == b.keys && a.all { (k, v) -> close(v, b.getValue(k), k) }
    is JsonArray -> b is JsonArray && a.size == b.size && a.indices.all { close(a[it], b[it], name) }
    is JsonPrimitive ->
      a == b ||
        if (name == "packedValue") {
          val (x, y) = listOf(a, b).map { (it as JsonPrimitive).content.toLong() }
          listOf(32, 0).all { abs(Float.fromBits((x ushr it).toInt()) - Float.fromBits((y ushr it).toInt())) < 0.01f }
        } else {
          name != "color" && b is JsonPrimitive && !a.isString && !b.isString && a.doubleOrNull != null && b.doubleOrNull != null && abs(a.double - b.double) < 0.01
        }
  }

  @Test fun aDrawingThatCannotFollowSaysWhyOnceAndStaysAsItWas() = runTest {
    val target = mutableStateOf(0f)
    guest(following - KeliverHostFeatures.ANIMATION_AUDIT_1, change = { target.value = 40f }) {
      val p by animateFloatAsState(target.value, tween(400), label = "p")
      Modifier.drawBehind { repeat(p.toInt()) { drawCircle(Color.Red, radius = 2f, center = Offset(it * 5f, 0f)) } }
    }
    assertEquals(1, reports.size, "$reports")
    assertTrue("`Modifier.drawBehind { … }` reads the animated value 'p' (animateFloatAsState), but cannot follow it" in reports[0], reports[0])
    assertEquals(null, split(sent).second)
  }

  /** Compose draws after layout only: what fails at the size zero, at rest or only on the way, waits for the size and is no refusal. */
  @Test fun aMovingDrawingThatOnlyWorksAtARealSizeWaitsForIt() = runTest {
    for (onlyOnTheWay in listOf(false, true)) {
      val target = mutableStateOf(0f)
      sent = "nothing"
      guest(following, change = { target.value = 1f }) {
        val p by animateFloatAsState(target.value, tween(400), label = "p")
        Modifier.drawBehind {
          if (!onlyOnTheWay || p in 0.3f..0.7f) drawCircle(Color.Red, radius = 4f, center = Offset((90f * p).coerceIn(10f, size.width - 40f), 0f))
          drawCircle(Color.Red, radius = 2f + p, center = Offset.Zero)
        }
      }
      assertEquals("", sent, "nothing is drawn before the size (only on the way: $onlyOnTheWay)")
      assertEquals(emptyList(), reports.toList())
    }
  }

  /** `FloatArray(-1)` on the way: on Kotlin/JS the engine's own `RangeError`, which must not end the screen either. */
  @Test fun aDrawingThatFailsOnTheWayStaysAsItWasWhateverItThrows() = runTest {
    val target = mutableStateOf(0f)
    guest(following, change = { target.value = 1f }) {
      val p by animateFloatAsState(target.value, tween(400), label = "p")
      Modifier.drawBehind {
        val bars = FloatArray(if (p in 0.3f..0.7f) (-p * 10f).toInt() else 1)
        drawCircle(Color.Red, radius = bars.size + p, center = Offset.Zero)
      }
    }
    assertEquals(1, reports.size, "$reports")
    assertTrue("it throws on the way" in reports[0], reports[0])
    assertEquals(null, split(sent).second)
  }

  /** The same drawings that do speak and move elsewhere: a release host's is silent, and one that reads plain state is as it always was. */
  @Test fun aReleaseHostAndAStillDrawingSayNothing() = runTest {
    guest(debug) { gauge(90f) }
    assertEquals(1, reports.size, "a debug host is told: $reports")
    AnimationMismatches.reset()
    reports.clear()
    guest(release) { gauge(90f) }
    assertTrue("90" in sent && split(sent).second == null, sent)
    for (features in listOf(debug, following)) {
      val still = mutableStateOf(90f)
      // Not a local `var`: a lambda that captures one is another lambda each time it is composed.
      val runs = IntArray(1)
      guest(features, change = { still.value = 10f }) {
        Modifier.drawBehind {
          runs[0]++
          drawArc(Color.Red, 0f, still.value, false)
        }
      }
      assertEquals(null, split(sent).second, "no form: $sent")
      assertTrue("10" in sent, sent)
      assertEquals(2, runs[0], "the block runs once for each value of the state it reads")
    }
    assertEquals(emptyList(), reports.toList())
  }
}
