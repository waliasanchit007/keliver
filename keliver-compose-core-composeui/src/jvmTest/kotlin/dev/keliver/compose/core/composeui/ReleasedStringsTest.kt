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
@file:OptIn(
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  dev.keliver.RedwoodCodegenApi::class,
  dev.keliver.calls.runtime.InternalCallApi::class,
  androidx.compose.ui.test.ExperimentalTestApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformSpanStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import dev.keliver.calls.composeui.GeneratedReplay
import dev.keliver.compose.animation.EnterTransitionCodec
import dev.keliver.compose.animation.ExitTransitionCodec
import dev.keliver.compose.animation.core.AnimatedRefCodec
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.foundation.BorderStrokeCodec
import dev.keliver.compose.foundation.ScrollStateWireCodec
import dev.keliver.compose.foundation.layout.InsetsPaddingValues
import dev.keliver.compose.foundation.layout.PaddingValuesCodec
import dev.keliver.compose.foundation.layout.WindowInsetsCodec
import dev.keliver.compose.foundation.lazy.LazyListStateWireCodec
import dev.keliver.compose.material3.SelectableDatesAnswerCodec
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.painter.PainterCodec
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.text.ParagraphStyleCodec
import dev.keliver.compose.ui.text.SpanStyleCodec
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.CallRecordWire
import dev.keliver.compose.wire.DefaultsCall
import dev.keliver.compose.wire.KeyboardActionsWire
import dev.keliver.compose.wire.LazyRuns
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameLayerForm
import dev.keliver.compose.wire.TextFieldValueWire
import dev.keliver.compose.wire.TransformedTextWire
import dev.keliver.compose.wire.WireMismatches
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One line of `released/released-strings.jsonl`: a string a 0.5.0 bundle can write, the value it stands for in our own words
 * (never a library's `toString` of a Compose type), and the reports a host makes while reading it (only an unknown key has any).
 */
@Serializable
internal data class ReleasedString(
  val name: String,
  val form: String,
  val wire: String,
  val value: String,
  val reports: List<String> = emptyList(),
)

internal fun releasedLines(text: String): List<String> = text.lines().filter { it.isNotBlank() }

internal fun releasedResource(name: String): String =
  checkNotNull(ReleasedString::class.java.getResource("/released/$name")) { "released/$name is missing" }.readText()

/**
 * Every released string, DECODED by the host's own reader and compared with the value it stands for. The golden tests of the
 * values module only write the strings; this is what stops a newer host from no longer reading an old one.
 *
 * A form whose example changes gets a NEW line (`released/released-strings.jsonl` is append-only: [ReleasedStringsAppendOnlyTest]).
 * On a failure the values read are in `build/released-strings-read.jsonl`.
 */
class ReleasedStringsTest {
  private val reports = mutableListOf<String>()
  private var oldGenerated: (String) -> Unit = {}
  private var oldWire: (String) -> Unit = {}

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    WireMismatches.reset()
    oldGenerated = GeneratedMismatches.sink
    oldWire = WireMismatches.sink
    GeneratedMismatches.sink = { reports += it }
    WireMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = oldGenerated
    WireMismatches.sink = oldWire
    GeneratedMismatches.reset()
    WireMismatches.reset()
  }

  private val lines = releasedLines(releasedResource("released-strings.jsonl")).map { Json.decodeFromString(ReleasedString.serializer(), it) }

  @Test fun everyReleasedStringIsReadBackAsItsValue() {
    val read = lines.map { line ->
      reports.clear()
      GeneratedMismatches.reset()
      WireMismatches.reset()
      val value = try {
        decode(line.form, line.wire)
      } catch (e: Throwable) {
        "NOT READ: ${e::class.simpleName}: ${e.message}"
      }
      line.copy(value = value, reports = reports.toList())
    }
    File("build/released-strings-read.jsonl").writeText(read.joinToString("") { Json.encodeToString(ReleasedString.serializer(), it) + "\n" })
    assertEquals(lines.joinToString("\n") { "${it.name}: ${it.value} ${it.reports}" }, read.joinToString("\n") { "${it.name}: ${it.value} ${it.reports}" })
  }

  @Test fun namesAreUnique() {
    assertEquals(emptyList(), lines.groupBy { it.name }.filterValues { it.size > 1 }.keys.toList())
  }

  /** A new form, or a new version of one, needs its released line. */
  @Test fun everyFormGoldenIsAReleasedLine() {
    val goldens = Json.parseToJsonElement(File("../keliver-compose-generator/forms.goldens.json").readText()).jsonObject
    val released = lines.map { it.form to it.wire }.toSet()
    val missing = goldens.flatMap { (form, versions) ->
      versions.jsonObject.entries.filter { (_, wire) -> (form to wire.jsonPrimitive.content) !in released }.map { "$form v${it.key}" }
    }
    // The call record's golden is a sample with argument names no factory has (`TextRange(index)` given `"1"`), so no host can
    // replay it; the released `call-record` lines are records a guest writes.
    assertEquals(listOf("call-record v1"), missing.sorted())
  }

  private fun decode(form: String, wire: String): String = when (form) {
    "animated-ref" -> AnimatedRefCodec.fromJson(json(wire)).let { "id=${it.id} spec=${it.spec?.json} threshold=${it.visibilityThreshold} label=${it.label} tr=${transitionOf(wire)}" }
    "animation-spec" -> animation(AnimationSpecWire(json(wire)))
    "annotated-string" -> composed { ParsedAnnotatedString.of(AnnotatedStringWire(json(wire)), mutableStateOf<(Int) -> Unit>({})).toCompose().describe() }
    "call-record" -> replayed(GeneratedReplay.replay(CallRecordWire.Codec.fromJson(json(wire)).json))
    "defaults-call" -> DefaultsCall.fromJson(json(wire)).let { "factory=${it.factory} up=${it.up} args=${it.args}" }
    "enter-exit-transition" -> wire.lines().joinToString(" | ") { transform(it) }
    "image-vector" -> composed {
      val out = ArrayList<String>()
      // A built-in icon is its name (which groups a host links is not a matter of the wire); an app's own icon is drawn.
      for (line in wire.lines()) {
        val vector = ImageVectorCodec.fromJson(json(line))
        out += if (vector.isOwn) vector.toCompose().describe() else "named icon ${vector.name}"
      }
      out.joinToString(" | ")
    }
    "keyboard-actions" -> KeyboardActionsWire.Codec.fromJson(json(wire)).let { "handled=${it.handled} defaultRequests=${it.defaultRequests} action=${it.defaultAction}" }
    "lazy-runs" -> wire.lines().let { (positions, runs) ->
      val read = assertNotNull(LazyRuns.read(runs))
      "positions=${assertNotNull(LazyRuns.readPositions(positions)).toList()} runs=${List(read.size) { read.valueAt(it, -1) }}"
    }
    "per-frame" -> wire.lines().joinToString(" | ") { line ->
      val f = PerFrameForm.Codec.fromJson(json(line)).compile()
      "animated=${f.input != null}/${f.input2 != null} remote=${f.remote != null} components=${f.components} ctor=${f.ctor} fallback=${f.fallback.toList()}"
    }
    "per-frame-layer" -> "setters=${PerFrameLayerForm.names(wire)}"
    "reveal-ack" -> assertNotNull(RevealWireText.ack(wire)).let { "token=${it.token} entries=${it.entries}" }
    "reveal-answers" -> RevealWireText.answers(wire).joinToString { a ->
      "token=${a.token} " + when (val o = a.outcome) {
        is RevealOutcome.Bind -> "bind ${o.entryKey}"
        is RevealOutcome.Decline -> "decline ${o.reason.wire}"
      }
    }
    "selectable-dates" -> SelectableDatesAnswerCodec.fromJson(json(wire)).let { "years=${it.years} firstMonth=${it.firstMonth} months=${it.months}" }
    "semantics-actions" -> parseActions(wire).joinToString { "kind=${it.kind} label=${it.label} null=${it.nullAction} text=${it.text}" }
    "style-wire" -> composed {
      val (span, paragraph) = wire.lines()
      SpanStyleCodec.fromJson(json(span)).toCompose().describe() + " | " + ParagraphStyleCodec.fromJson(json(paragraph)).toCompose().describe()
    }
    "span-style" -> composed { SpanStyleCodec.fromJson(json(wire)).toCompose().describe() }
    "paragraph-style" -> composed { ParagraphStyleCodec.fromJson(json(wire)).toCompose().describe() }
    "text-style" -> composed { TextStyleCodec.fromJson(json(wire)).toCompose().describe() }
    "transformed-text" -> composed {
      val out = ArrayList<String>()
      for (line in wire.lines()) {
        val parsed = ParsedTransformation.of(TransformedTextWire.Codec.fromJson(json(line)), "4242")
        val base = parsed.base.toShown()
        var text = "source=${base.source} text=${base.text.describe()} to=${base.toTransformed.toList()} back=${base.toOriginal.toList()}"
        for (entry in parsed.ahead) {
          val ahead = entry.toAhead().shown
          text += " ahead(${ahead.source} shows ${ahead.text.text})"
        }
        out += "$text visible=${parsed.visible.map { it.holdsFor("42") }}"
      }
      out.joinToString(" | ")
    }
    "window-insets" -> composed {
      val (insets, padding) = wire.lines()
      val read = WindowInsetsCodec.fromJson(json(insets))
      read.toCompose()
      val values = PaddingValuesCodec.fromJson(json(padding))
      "insets=${read.spec} | padding=${(values as InsetsPaddingValues).insets.spec}"
    }
    "color" -> ColorCodec.fromJson(json(wire)).let { c ->
      val ref = c.referenceName
      if (ref != null) "ref=$ref alpha=${c.alpha} up=${c.up}" else composed { c.toCompose().describe() }
    }
    "brush" -> composed { BrushCodec.fromJson(json(wire)).toCompose().describe() }
    "shape" -> composed { ShapeCodec.fromJson(json(wire)).toCompose().describe() }
    "border" -> composed { BorderStrokeCodec.fromJson(json(wire)).toCompose().let { "width=${it.width.value} ${it.brush.describe()}" } }
    "painter" -> composed {
      val o = json(wire).jsonObject
      val painter = PainterCodec.fromJson(o)
      when {
        "res" in o -> "host painter ${(painter as dev.keliver.compose.ui.graphics.painter.HostPainter).name}"
        "null" in o -> "no painter: ${painter::class.simpleName}"
        else -> painter.toCompose().let { p -> if (p is ColorPainter) "colour painter ${p.color.describe()}" else "vector painter ${p.intrinsicSize.width}x${p.intrinsicSize.height}" }
      }
    }
    "text-field-value" -> TextFieldValueWire.Codec.fromJson(json(wire)).toCompose().let {
      "text='${it.text}' selection=${it.selection.start}..${it.selection.end} composition=${it.composition?.let { c -> "${c.start}..${c.end}" }}"
    }
    "scroll-state" -> ScrollStateWireCodec.fromJson(json(wire)).let {
      val value = composed { it.toCompose().value }
      "initial=${it.initial} id=${it.stateId} command=${it.command?.let { c -> "${c.id},${c.value},${c.animated}" }} host=$value"
    }
    "lazy-list-state" -> LazyListStateWireCodec.fromJson(json(wire)).let {
      "initial=${it.initialIndex},${it.initialOffset} id=${it.stateId} command=${it.command?.let { c -> "${c.id},${c.index},${c.offset},${c.animated}" }} " +
        "turn=${it.turn} start=${it.startIndex},${it.startOffset} fields=${it.fields?.let { f -> "${f.id} type=${f.type} observed=${f.observed} restore=${f.restore} commands=${f.commands.map { c -> "${c.seq}:${c.member}" }}" }}"
    }
    else -> error("no reader for the form $form")
  }

  private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

  /** The transition an animated reference belongs to (`tr`, `seg`): read from the text, the reader keeps them private. */
  private fun transitionOf(wire: String): String = (json(wire) as JsonObject).let { "${it["tr"]},${it["seg"]}" }

  private fun <T : Any> composed(block: @Composable () -> T): T {
    var out: T? = null
    runComposeUiTest {
      setContent { MaterialTheme { key(Unit) { out = block() } } }
      waitForIdle()
    }
    return checkNotNull(out)
  }

  private fun animation(wire: AnimationSpecWire): String {
    if (wire.isExplicitNull()) return "explicit null"
    val decoded = wire.decode()
    val host = if ("\"vt\":[" in wire.json.toString()) wire.toAnimationSpec<IntOffset>() else wire.toAnimationSpec<Float>()
    return "${decoded.describe()} host=${host::class.simpleName}"
  }

  private fun DecodedSpec.describe(): String = when (this) {
    is DecodedSpec.Tween -> "tween $durationMillis+$delay easing=$easing"
    is DecodedSpec.Spring -> "spring damping=$dampingRatio stiffness=$stiffness threshold=$threshold"
    is DecodedSpec.Snap -> "snap $delay"
    is DecodedSpec.Keyframes ->
      "keyframes $durationMillis+$delay " +
        entries.joinToString(prefix = "[", postfix = "]") { "at=${it.timestamp} fraction=${it.fraction} value=${it.value} easing=${if (it.easingSet) it.easing.toString() else "-"}" }
    is DecodedSpec.Repeatable -> "repeat $iterations reverse=$reverse offset=$offsetMillis fastForward=$fastForward of (${animation.describe()})"
    is DecodedSpec.Infinite -> "infinite reverse=$reverse offset=$offsetMillis fastForward=$fastForward of (${animation.describe()})"
  }

  private fun replayed(made: Any): String = when (made) {
    is androidx.compose.ui.text.TextRange -> "TextRange ${made.start}..${made.end}"
    is androidx.compose.animation.core.Easing -> "Easing half=${made.transform(0.5f)}"
    else -> error("no description of ${made::class.simpleName}")
  }

  /** One transition object, on the scope only a running `AnimatedContent` hands out. */
  private fun transform(text: String): String {
    var result: ContentTransform? = null
    runComposeUiTest {
      var target by mutableStateOf(0)
      setContent {
        AnimatedContent(targetState = target, transitionSpec = { decodeContentTransform(text, this).also { result = it } }) { }
      }
      waitForIdle()
      target = 1
      waitForIdle()
    }
    val t = assertNotNull(result)
    val o = Json.parseToJsonElement(text).jsonObject
    val enter = EnterTransitionCodec.fromJson(o.getValue("enter"))
    val exit = ExitTransitionCodec.fromJson(o.getValue("exit"))
    val plainFadeIn = t.targetContentEnter == fadeIn(tween(100, easing = LinearEasing), 0f)
    val plainFadeOut = t.initialContentExit == fadeOut(tween(50, easing = LinearEasing), 0f)
    return "z=${t.targetContentZIndex} size=${t.sizeTransform?.clip} enter=${t.targetContentEnter != EnterTransition.None} " +
      "exit=${t.initialContentExit != ExitTransition.None} fade100=$plainFadeIn fade50=$plainFadeOut " +
      "guestEmpty=${enter == dev.keliver.compose.animation.EnterTransition.None},${exit == dev.keliver.compose.animation.ExitTransition.None}"
  }

  private fun Color.describe(): String = if (this == Color.Unspecified) "unspecified" else "#%08x".format(toArgb())

  private fun TextUnit.describe(): String = if (!isSpecified) "-" else "$value${if (type == androidx.compose.ui.unit.TextUnitType.Sp) "sp" else "em"}"

  /** A brush by what it paints: four points of a 64 by 64 square, one hex digit a channel (no `toString` of Compose's). */
  private fun Brush.describe(): String {
    if (this is SolidColor) return "solid ${value.describe()}"
    val bitmap = ImageBitmap(64, 64)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(64f, 64f)) { drawRect(this@describe) }
    val pixels = bitmap.toPixelMap()
    return "paints " + listOf(1 to 1, 32 to 32, 62 to 62, 62 to 1).joinToString(" ") { (x, y) ->
      val argb = pixels[x, y].toArgb()
      listOf(28, 20, 12, 4).joinToString("") { shift -> "%x".format((argb ushr shift) and 0xf) }
    }
  }

  private fun androidx.compose.ui.graphics.Shape.describe(): String {
    if (this === androidx.compose.ui.graphics.RectangleShape) return "rectangle"
    val corners = this as CornerBasedShape
    val size = Size(200f, 100f)
    return "${this::class.simpleName} " + listOf(corners.topStart, corners.topEnd, corners.bottomEnd, corners.bottomStart).map { it.toPx(size, Density(1f)) }
  }

  private fun AnnotatedString.describe(): String = buildString {
    append("'").append(text).append("'")
    for (s in spanStyles) append(" span ${s.start}..${s.end} {${s.item.describe()}}")
    for (p in paragraphStyles) append(" paragraph ${p.start}..${p.end} {${p.item.describe()}}")
    for (l in getLinkAnnotations(0, text.length)) {
      val item = l.item
      append(" link ${l.start}..${l.end} ")
      append(if (item is LinkAnnotation.Url) "url=${item.url}" else "tag=${(item as LinkAnnotation.Clickable).tag}")
      item.styles?.let { s ->
        append(" styles=[${s.style?.describe()}; ${s.focusedStyle?.describe()}; ${s.hoveredStyle?.describe()}; ${s.pressedStyle?.describe()}]")
      }
    }
    for (a in getStringAnnotations(0, text.length)) append(" string ${a.start}..${a.end} ${a.tag}=${a.item}")
  }

  private fun <T> named(value: T, vararg names: Pair<T, String>): String? =
    names.firstOrNull { it.first == value }?.second

  private fun fields(vararg pairs: Pair<String, Any?>): String =
    pairs.filter { it.second != null && it.second != "-" && it.second != "unspecified" }.joinToString { "${it.first}=${it.second}" }

  private fun SpanStyle.describe(): String = fields(
    "color" to if (brush == null) color.describe() else null,
    "brush" to brush?.describe(),
    "alpha" to if (brush == null) null else alpha,
    "size" to fontSize.describe(),
    "weight" to fontWeight?.weight,
    "style" to named(fontStyle, FontStyle.Normal to "normal", FontStyle.Italic to "italic"),
    "synthesis" to named(fontSynthesis, FontSynthesis.None to "none", FontSynthesis.Weight to "weight", FontSynthesis.Style to "style", FontSynthesis.All to "all"),
    "family" to named(fontFamily, FontFamily.Monospace to "mono", FontFamily.Serif to "serif", FontFamily.SansSerif to "sans", FontFamily.Cursive to "cursive"),
    "features" to fontFeatureSettings,
    "spacing" to letterSpacing.describe(),
    "baseline" to baselineShift?.multiplier,
    "transform" to textGeometricTransform?.let { "${it.scaleX},${it.skewX}" },
    "locales" to localeList?.localeList?.joinToString { it.toLanguageTag() },
    "background" to background.describe(),
    "decoration" to named(textDecoration, TextDecoration.None to "none", TextDecoration.Underline to "underline", TextDecoration.LineThrough to "lineThrough"),
    "shadow" to shadow?.let { "${it.color.describe()},${it.offset.x},${it.offset.y},${it.blurRadius}" },
    "platform" to named(platformStyle, PlatformSpanStyle.Default to "default"),
    "draw" to drawStyle?.describe(),
  )

  private fun DrawStyle.describe(): String = if (this !is Stroke) {
    "fill"
  } else {
    "stroke $width,$miter cap=${named(cap, StrokeCap.Butt to "butt", StrokeCap.Round to "round", StrokeCap.Square to "square")} " +
      "join=${named(join, StrokeJoin.Miter to "miter", StrokeJoin.Round to "round", StrokeJoin.Bevel to "bevel")}"
  }

  private fun ParagraphStyle.describe(): String = fields(
    "align" to named(textAlign, TextAlign.Left to "left", TextAlign.Right to "right", TextAlign.Center to "center", TextAlign.Justify to "justify", TextAlign.Start to "start", TextAlign.End to "end"),
    "direction" to named(textDirection, TextDirection.Ltr to "ltr", TextDirection.Rtl to "rtl", TextDirection.Content to "content", TextDirection.ContentOrLtr to "contentOrLtr", TextDirection.ContentOrRtl to "contentOrRtl"),
    "lineHeight" to lineHeight.describe(),
    "indent" to textIndent?.let { "${it.firstLine.describe()},${it.restLine.describe()}" },
    "platform" to named(platformStyle, PlatformParagraphStyle.Default to "default"),
    "lineHeightStyle" to lineHeightStyle?.let {
      named(it.alignment, LineHeightStyle.Alignment.Top to "top", LineHeightStyle.Alignment.Center to "center", LineHeightStyle.Alignment.Proportional to "proportional", LineHeightStyle.Alignment.Bottom to "bottom") +
        "," + named(it.trim, LineHeightStyle.Trim.None to "none", LineHeightStyle.Trim.Both to "both", LineHeightStyle.Trim.FirstLineTop to "first", LineHeightStyle.Trim.LastLineBottom to "last")
    },
    "lineBreak" to named(lineBreak, LineBreak.Simple to "simple", LineBreak.Heading to "heading", LineBreak.Paragraph to "paragraph"),
    "hyphens" to named(hyphens, Hyphens.None to "none", Hyphens.Auto to "auto"),
    "motion" to named(textMotion, TextMotion.Static to "static", TextMotion.Animated to "animated"),
  )

  private fun TextStyle.describe(): String = "span {${toSpanStyle().describe()}} paragraph {${toParagraphStyle().describe()}}"

  private fun ImageVector.describe(): String =
    "name=$name ${defaultWidth.value}x${defaultHeight.value} viewport=${viewportWidth}x$viewportHeight tint=${tintColor.describe()} " +
      "mirror=$autoMirror root=${root.describe()}"

  private fun VectorNode.describe(): String = when (this) {
    is VectorPath -> "path($name ${pathData.map { it::class.simpleName }} fill=${fill?.describe()} fillAlpha=$fillAlpha stroke=${stroke?.describe()} " +
      "strokeAlpha=$strokeAlpha width=$strokeLineWidth miter=$strokeLineMiter trim=$trimPathStart,$trimPathEnd,$trimPathOffset)"
    is VectorGroup ->
      "group($name r=$rotation pivot=$pivotX,$pivotY scale=$scaleX,$scaleY move=$translationX,$translationY " +
        "clip=${clipPathData.map { it::class.simpleName }} ${map { it.describe() }})"
  }
}
