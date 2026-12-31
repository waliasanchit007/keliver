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

package dev.keliver.compose.formgoldens

import dev.keliver.compose.animation.AnimatedContentTransitionScope
import dev.keliver.compose.animation.animatedContentTransitionScope
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimatedRefCodec
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.animation.fadeIn
import dev.keliver.compose.animation.fadeOut
import dev.keliver.compose.animation.slideIn
import dev.keliver.compose.animation.togetherWith
import dev.keliver.compose.foundation.layout.InsetsPaddingValues
import dev.keliver.compose.foundation.layout.PaddingValuesCodec
import dev.keliver.compose.foundation.layout.WindowInsets
import dev.keliver.compose.foundation.layout.WindowInsetsCodec
import dev.keliver.compose.foundation.layout.WindowInsetsSides
import dev.keliver.compose.foundation.layout.add
import dev.keliver.compose.foundation.layout.exclude
import dev.keliver.compose.foundation.layout.hostDefaultsInsets
import dev.keliver.compose.foundation.layout.only
import dev.keliver.compose.foundation.layout.union
import dev.keliver.compose.material3.SelectableDatesAnswer
import dev.keliver.compose.material3.SelectableDatesAnswerCodec
import dev.keliver.compose.perframe.DrawingRun
import dev.keliver.compose.perframe.MovingDrawing
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.graphics.vector.addPathNodes
import dev.keliver.compose.ui.graphics.vector.group
import dev.keliver.compose.ui.graphics.vector.path
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.ParagraphStyle
import dev.keliver.compose.ui.text.ParagraphStyleCodec
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.SpanStyleCodec
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.input.OffsetMapping
import dev.keliver.compose.ui.text.input.TransformedText
import dev.keliver.compose.ui.text.input.TransformedTextQuestions
import dev.keliver.compose.ui.text.input.VisualTransformation
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.DefaultsCall
import dev.keliver.compose.wire.ImeActionCode
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.KeyboardActionsWire
import dev.keliver.compose.wire.LazyRuns
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameInput
import dev.keliver.compose.wire.PerFrameLayerForm
import dev.keliver.compose.wire.RecordedDrawForm
import dev.keliver.compose.wire.TransformedTextWire
import dev.keliver.compose.wire.perFrameFormJson
import dev.keliver.compose.wire.toCompact
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Design §45.3: one checked-in golden per text form, at the version `values.lock.json` records. Each golden is a constant the
 * generator writes from `forms.goldens.json` (its hash is in the lock), so a grammar changed WITHOUT a new `@form` version
 * fails here, and editing the golden to match is refused by the generator. A new version needs its own golden.
 */
class FormGoldensTest {
  @Test fun animationSpec() {
    assertEquals(FormGoldens.ANIMATION_SPEC, tween<Float>(400, easing = LinearEasing).wire.toString())
  }

  @Test fun enterExitTransition() {
    val t = (fadeIn(tween(100, easing = LinearEasing)) togetherWith fadeOut(tween(50, easing = LinearEasing))).using(null)
    // Version 2: the parts whose offsets are lines of the size.
    val leaves = animatedContentTransitionScope(0, 1)
      .slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(50, easing = LinearEasing)) { it / 4 }
    val slides = (slideIn(tween(100, easing = LinearEasing)) { IntOffset(-it.width / 2, 40) } togetherWith leaves).using(null)
    assertEquals(FormGoldens.ENTER_EXIT_TRANSITION, t.toWire().toString() + "\n" + slides.toWire().toString())
  }

  @Test fun windowInsets() {
    val insets = hostDefaultsInsets("ScaffoldDefaults.contentWindowInsets").only(WindowInsetsSides.Top)
      .union(WindowInsets(left = 1.dp))
      .add(WindowInsets(1, 2, 3, 4))
      .exclude(hostDefaultsInsets("ime"))
    val padding = InsetsPaddingValues(hostDefaultsInsets("ime"))
    assertEquals(
      FormGoldens.WINDOW_INSETS,
      listOf(WindowInsetsCodec.toJson(insets), PaddingValuesCodec.toJson(padding)).joinToString("\n"),
    )
  }

  @Test fun selectableDates() {
    val answer = SelectableDatesAnswer(listOf(2025..2026), firstMonth = 2025 * 12 + 11, months = listOf(5, 0, 5))
    assertEquals(FormGoldens.SELECTABLE_DATES, SelectableDatesAnswerCodec.toJson(answer).toString())
  }

  @Test fun animatedRef() {
    assertEquals(FormGoldens.ANIMATED_REF, Json.encodeToString(AnimatedRefCodec, AnimatedRef(2, null, transition = 5, segment = 3)))
  }

  @Test fun perFrame() {
    val constant = perFrameFormJson(null, listOf(PerFrameComponent.Constant(0.5f)), null, floatArrayOf(0.5f))
    val two = perFrameFormJson(
      PerFrameInput(AnimatedRef(1, null), PerFrameForm.INPUT_FLOAT, 0.5f),
      null,
      PerFrameInput(AnimatedRef(2, null), PerFrameForm.INPUT_DP, 2f),
      null,
      listOf(PerFrameComponent.PassThrough),
      null,
      floatArrayOf(0.5f),
    )
    assertEquals(FormGoldens.PER_FRAME, Json.encodeToString(PerFrameForm.Codec, constant) + "\n" + Json.encodeToString(PerFrameForm.Codec, two))
  }

  @Test fun perFrameLayer() {
    assertEquals(FormGoldens.PER_FRAME_LAYER, PerFrameLayerForm.ctor(listOf("alpha", "scaleX")))
  }

  /** The drawing's first target, and its next: one command below 0.5, and two whose numbers are lines from there on. */
  @Test fun recordedDraw() {
    val handle = FloatReadHandle().also { it.ref = AnimatedRef(1, tween<Float>(400, easing = LinearEasing).wire) }
    val moving = MovingDrawing("Canvas { … }")
    fun command(x: Float) = JsonObject(mapOf("c" to JsonPrimitive(1), "a" to JsonObject(mapOf("1" to JsonPrimitive(x.toCompact())))))
    val state = LoggedState(0f, handle)
    val run = object : DrawingRun {
      override fun still(): JsonArray = state.value.let { p -> JsonArray(if (p >= 0.5f) listOf(command(64f * p), command(8f - p)) else listOf(command(8f))) }
      override fun trial() = still()
    }
    val forms = listOf(0f, 1f).map { target ->
      state.set(target)
      moving.record("the block", run) {}
      var frame = 0L
      while (moving.frame(++frame)) Unit
      RecordedDrawForm.formOf(moving.record("the block", run) {}).toString()
    }
    assertEquals(FormGoldens.RECORDED_DRAW, forms.joinToString("\n"))
  }

  @Test fun styleWire() {
    val span = SpanStyleCodec.toJson(SpanStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)).toString()
    val paragraph = ParagraphStyleCodec.toJson(ParagraphStyle(textAlign = TextAlign.Center)).toString()
    assertEquals(FormGoldens.STYLE_WIRE, span + "\n" + paragraph)
  }

  @Test fun annotatedString() {
    val span = SpanStyleCodec.toJson(SpanStyle(fontSize = 14.sp))
    val wire = AnnotatedStringWire.of(
      "Hi there",
      listOf(
        AnnotatedStringWire.styled(AnnotatedStringWire.SPAN, 0, 2, span),
        AnnotatedStringWire.link(AnnotatedStringWire.URL, 3, 8, "https://example.com", null, -1),
        AnnotatedStringWire.link(AnnotatedStringWire.CLICKABLE, 3, 8, "tag", null, 4),
        AnnotatedStringWire.string(0, 2, "t", "a"),
      ),
    )
    assertEquals(FormGoldens.ANNOTATED_STRING, wire.json.toString())
  }

  /** A card number's groups with the next texts ahead; and what no guest of today sends: a text of its own, a span, a mask entry. */
  @Test fun transformedText() {
    val groups = VisualTransformation { text ->
      val shown = text.text.chunked(4).joinToString("") { if (it.length == 4) "$it " else it }
      TransformedText(
        AnnotatedString(shown),
        object : OffsetMapping {
          override fun originalToTransformed(offset: Int) = offset + offset / 4
          override fun transformedToOriginal(offset: Int) = offset - offset / 5
        },
      )
    }
    val card = TransformedTextQuestions().wire(AnnotatedString("4242"), 4, 4, groups, ahead = true, place = null) { error(it) }
    val span = AnnotatedStringWire.styled(AnnotatedStringWire.SPAN, 0, 1, SpanStyleCodec.toJson(SpanStyle(fontSize = 14.sp)))
    val same = intArrayOf(0, 1, 2)
    val hidden = TransformedTextWire.of(
      TransformedTextWire.result(AnnotatedStringWire.of("ab", listOf(span)).json, same, same),
      listOf(TransformedTextWire.entry(2, 0, "a", TransformedTextWire.result(JsonPrimitive("***"), same + 3, same + 3), holes = emptyList())),
      source = "xy",
    )
    assertEquals(FormGoldens.TRANSFORMED_TEXT, listOf(card, hidden).joinToString("\n") { TransformedTextWire.Codec.toJson(it).toString() })
  }

  @Test fun imageVector() {
    val own = ImageVector.Builder("Bell", 24.dp, 20.dp, 48f, 40f, Color.Red, BlendMode.SrcAtop, autoMirror = true).apply {
      path(fill = SolidColor(Color.Black)) { moveTo(1f, 2f).lineToRelative(-3.5f, 0.25f).close() }
      group("turned", 45f, 1f, 2f, 0.5f, 2f, -3f, 4.25f, addPathNodes("M0 0H8v8z")) {
        path(
          name = "ring",
          stroke = SolidColor(Color.White),
          strokeAlpha = 0.5f,
          strokeLineWidth = 2f,
          strokeLineCap = StrokeCap.Round,
          strokeLineJoin = StrokeJoin.Bevel,
          strokeLineMiter = 1f,
        ) { moveTo(1f, 1f).arcToRelative(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = false, dx1 = 3f, dy1 = 4f) }
      }
      addPath(
        pathData = addPathNodes("M0 0L9 9"),
        pathFillType = PathFillType.EvenOdd,
        fill = Brush.sweepGradient(listOf(Color.Red, Color.Blue)),
        fillAlpha = 0.5f,
        trimPathStart = 0.25f,
        trimPathEnd = 0.75f,
        trimPathOffset = 0.125f,
      )
    }.build()
    val text = listOf(ImageVector("Filled.Info"), own).joinToString("\n") { ImageVectorCodec.toJson(it).toString() }
    assertEquals(FormGoldens.IMAGE_VECTOR, text)
  }

  @Test fun keyboardActions() {
    assertEquals(FormGoldens.KEYBOARD_ACTIONS, KeyboardActionsWire.Codec.toJson(KeyboardActionsWire(3, 1, ImeActionCode.NEXT)).toString())
  }

  @OptIn(KeliverGeneratedApi::class)
  @Test
  fun lazyRuns() {
    val spans = LazyRuns.Writer().apply {
      add(LazyRuns.FULL_LINE)
      add(1, 2)
      add(2)
      add(1, 9)
    }
    assertEquals(FormGoldens.LAZY_RUNS, LazyRuns.positionsText(intArrayOf(3, 13, 23, 30)) + "\n" + spans.build(implied = 1))
  }

  @Test fun defaultsCall() {
    assertEquals(FormGoldens.DEFAULTS_CALL, DefaultsCall(3, mapOf(1 to JsonPrimitive(4279983648L), 2 to JsonPrimitive(2))).toJson().toString())
  }
}
