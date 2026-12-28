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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.KeyframesSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.RepeatableSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.compose.foundation.layout.InsetsSpec
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameInput
import dev.keliver.compose.wire.PerFrameRemoteInput
import kotlin.math.roundToLong

// What the host's OBJECTS hold, in our own words: never a class name, a `toString` or a pixel of a library's, which a
// library update could change while every released string still reads the same. Where Compose keeps a value private, it
// is read by the field's name: a rename in Compose fails this test, and the released value stays.

/** A float to three decimals, so that a library's last digit is not a promise. */
internal fun Float.r(): String = if (!isFinite()) toString() else ((this * 1000.0).roundToLong() / 1000.0).toString()

internal fun Any.field(name: String): Any? {
  var type: Class<*>? = javaClass
  while (type != null) {
    val field = type.declaredFields.firstOrNull { it.name == name }
    if (field != null) {
      field.isAccessible = true
      return field.get(this)
    }
    type = type.superclass
  }
  error("no field $name in ${javaClass.name}")
}

internal fun Color.describe(): String = if (this == Color.Unspecified) "unspecified" else "#%08x".format(toArgb())

/** A packed `Offset`. */
private fun point(packed: Any?): String {
  val bits = packed as Long
  val x = Float.fromBits((bits shr 32).toInt())
  val y = Float.fromBits(bits.toInt())
  return if (x.isNaN() && y.isNaN()) "unspecified" else "${x.r()},${y.r()}"
}

internal fun Brush.describe(): String {
  if (this is SolidColor) return "solid ${value.describe()}"
  val colors = (field("colors") as List<*>).map { (it as Color).describe() }
  val stops = (field("stops") as List<*>?)?.map { (it as Float).r() }
  fun tile() = listOf("clamp", "repeated", "mirror", "decal")[field("tileMode") as Int]
  val shape = when (javaClass.simpleName) {
    "LinearGradient" -> "linear from=${point(field("start"))} to=${point(field("end"))} tile=${tile()}"
    "RadialGradient" -> "radial center=${point(field("center"))} radius=${(field("radius") as Float).r()} tile=${tile()}"
    "SweepGradient" -> "sweep center=${point(field("center"))}"
    else -> "unknown brush"
  }
  return "$shape colors=$colors stops=$stops"
}

private fun Easing.describe(): String = "[${listOf(0.25f, 0.5f, 0.75f).joinToString { transform(it).r() }}]"

private fun RepeatMode.describe(): String = if (this == RepeatMode.Reverse) "reverse" else "restart"

private fun StartOffset.describe(): String = "$offsetMillis ${if (offsetType == StartOffsetType.FastForward) "fastForward" else "delay"}"

private fun threshold(value: Any?): String = when (value) {
  null -> "-"
  is Float -> value.r()
  is IntOffset -> "${value.x},${value.y}"
  else -> "unexpected"
}

/** The parameters of a real `AnimationSpec`, as the host made it. */
@Suppress("UNCHECKED_CAST")
internal fun AnimationSpec<*>.describe(): String = when (this) {
  // An animated size's spec, each frame kept within what a layout holds: the same frames for any size that fits.
  is FittedSizeSpec -> inner.describe()
  is TweenSpec<*> -> "tween $durationMillis+$delay easing=${easing.describe()}"
  is SpringSpec<*> -> "spring damping=${dampingRatio.r()} stiffness=${stiffness.r()} threshold=${threshold(visibilityThreshold)}"
  is SnapSpec<*> -> "snap $delay"
  is KeyframesSpec<*> -> {
    // What it plays from 0 to 10, since its frames are its own.
    val played = (this as KeyframesSpec<Float>).vectorize(Float.VectorConverter)
    val values = listOf(0, 75, 150, 225, 300).map { millis ->
      val at = (config.delayMillis + millis) * 1_000_000L
      played.getValueFromNanos(at, AnimationVector1D(0f), AnimationVector1D(10f), AnimationVector1D(0f)).value.r()
    }
    "keyframes ${config.durationMillis}+${config.delayMillis} plays=$values"
  }
  is RepeatableSpec<*> -> "repeat $iterations ${repeatMode.describe()} offset=${initialStartOffset.describe()} of (${animation.describe()})"
  is InfiniteRepeatableSpec<*> -> "infinite ${repeatMode.describe()} offset=${initialStartOffset.describe()} of (${animation.describe()})"
  else -> "unexpected spec"
}

// Transitions.

private val Probe = IntSize(100, 200)

@Suppress("UNCHECKED_CAST")
private fun Any.probeOffset(): String = (this as (IntSize) -> IntOffset)(Probe).let { "${it.x},${it.y}" }

private fun Any.spec(): String = (field("animationSpec") as AnimationSpec<*>).describe()

@Suppress("UNCHECKED_CAST")
private fun transitionParts(data: Any, clipped: String): List<String> {
  val out = ArrayList<String>()
  data.field("fade")?.let { out += "fade alpha=${(it.field("alpha") as Float).r()} ${it.spec()}" }
  data.field("scale")?.let { out += "scale ${(it.field("scale") as Float).r()} ${it.spec()}" }
  data.field("slide")?.let { out += "slide ${it.field("slideOffset")!!.probeOffset()} ${it.spec()}" }
  data.field("changeSize")?.let {
    val from = (it.field("alignment") as Alignment).align(IntSize.Zero, Probe, LayoutDirection.Ltr)
    val size = (it.field("size") as (IntSize) -> IntSize)(Probe)
    out += "$clipped size=${size.width}x${size.height} at=${from.x},${from.y} clip=${it.field("clip")} ${it.spec()}"
  }
  return out
}

internal fun ContentTransform.describe(): String {
  val enter: EnterTransition = targetContentEnter
  val exit: ExitTransition = initialContentExit
  val size = sizeTransform?.let { "clip=${it.clip} ${it.createAnimationSpec(IntSize(1, 1), IntSize(2, 2)).describe()}" }
  return "z=${targetContentZIndex.r()} size=$size enter=${transitionParts(enter.field("data")!!, "expand")} " +
    "exit=${transitionParts(exit.field("data")!!, "shrink")}"
}

// Icons.

private fun floats(vararg values: Float): String = values.joinToString(",") { it.r() }

private fun flags(large: Boolean, positive: Boolean): String = "${if (large) 1 else 0},${if (positive) 1 else 0}"

private fun PathNode.describe(): String = when (this) {
  PathNode.Close -> "z"
  is PathNode.MoveTo -> "M ${floats(x, y)}"
  is PathNode.RelativeMoveTo -> "m ${floats(dx, dy)}"
  is PathNode.LineTo -> "L ${floats(x, y)}"
  is PathNode.RelativeLineTo -> "l ${floats(dx, dy)}"
  is PathNode.HorizontalTo -> "H ${floats(x)}"
  is PathNode.RelativeHorizontalTo -> "h ${floats(dx)}"
  is PathNode.VerticalTo -> "V ${floats(y)}"
  is PathNode.RelativeVerticalTo -> "v ${floats(dy)}"
  is PathNode.CurveTo -> "C ${floats(x1, y1, x2, y2, x3, y3)}"
  is PathNode.RelativeCurveTo -> "c ${floats(dx1, dy1, dx2, dy2, dx3, dy3)}"
  is PathNode.ReflectiveCurveTo -> "S ${floats(x1, y1, x2, y2)}"
  is PathNode.RelativeReflectiveCurveTo -> "s ${floats(dx1, dy1, dx2, dy2)}"
  is PathNode.QuadTo -> "Q ${floats(x1, y1, x2, y2)}"
  is PathNode.RelativeQuadTo -> "q ${floats(dx1, dy1, dx2, dy2)}"
  is PathNode.ReflectiveQuadTo -> "T ${floats(x, y)}"
  is PathNode.RelativeReflectiveQuadTo -> "t ${floats(dx, dy)}"
  is PathNode.ArcTo -> "A ${floats(horizontalEllipseRadius, verticalEllipseRadius, theta)},${flags(isMoreThanHalf, isPositiveArc)},${floats(arcStartX, arcStartY)}"
  is PathNode.RelativeArcTo -> "a ${floats(horizontalEllipseRadius, verticalEllipseRadius, theta)},${flags(isMoreThanHalf, isPositiveArc)},${floats(arcStartDx, arcStartDy)}"
}

private fun blend(mode: BlendMode): String = listOf(
  BlendMode.SrcIn to "srcIn",
  BlendMode.SrcAtop to "srcAtop",
  BlendMode.SrcOver to "srcOver",
  BlendMode.Modulate to "modulate",
  BlendMode.Screen to "screen",
  BlendMode.Multiply to "multiply",
).firstOrNull { it.first == mode }?.second ?: "unexpected"

internal fun ImageVector.describe(): String =
  "name=$name ${defaultWidth.value}x${defaultHeight.value} viewport=${viewportWidth}x$viewportHeight tint=${tintColor.describe()} " +
    "blend=${blend(tintBlendMode)} mirror=$autoMirror root=${root.describe()}"

private fun VectorNode.describe(): String = when (this) {
  is VectorPath -> "path($name ${pathData.map { it.describe() }} " +
    "type=${if (pathFillType == PathFillType.EvenOdd) "evenOdd" else "nonZero"} fill=${fill?.describe()} fillAlpha=$fillAlpha " +
    "stroke=${stroke?.describe()} strokeAlpha=$strokeAlpha width=$strokeLineWidth " +
    "cap=${if (strokeLineCap == StrokeCap.Round) {
      "round"
    } else if (strokeLineCap == StrokeCap.Square) {
      "square"
    } else {
      "butt"
    }} " +
    "join=${if (strokeLineJoin == StrokeJoin.Round) {
      "round"
    } else if (strokeLineJoin == StrokeJoin.Bevel) {
      "bevel"
    } else {
      "miter"
    }} " +
    "miter=$strokeLineMiter trim=$trimPathStart,$trimPathEnd,$trimPathOffset)"
  is VectorGroup ->
    "group($name r=$rotation pivot=$pivotX,$pivotY scale=$scaleX,$scaleY move=$translationX,$translationY " +
      "clip=${clipPathData.map { it.describe() }} ${map { it.describe() }})"
}

// Window insets.

internal fun InsetsSpec.describe(): String = when (this) {
  is InsetsSpec.Named -> name
  is InsetsSpec.Fixed -> "${if (dp) "dp" else "px"}(${floats(left, top, right, bottom)})"
  is InsetsSpec.Only -> "(${insets.describe()}).only($sides)"
  is InsetsSpec.Union -> "(${a.describe()}).union(${b.describe()})"
  is InsetsSpec.Add -> "(${a.describe()}).add(${b.describe()})"
  is InsetsSpec.Exclude -> "(${a.describe()}).exclude(${b.describe()})"
}

// Per-frame forms.

private fun PerFrameRemoteInput.describe(): String = "remote obj=$obj cls=$cls member=$member"

private fun PerFrameInput.describe(): String = "anim id=${ref.id} tr=${ref.transition} seg=${ref.segment} type=$type target=${target.r()}"

private fun PerFrameComponent.describe(): String = when (this) {
  is PerFrameComponent.Constant -> "k ${value.r()}"
  PerFrameComponent.PassThrough -> "pass"
  is PerFrameComponent.Lines -> "lines cuts=${cuts.map { it.r() }} " +
    "pieces=${slopes.indices.map { if (constant[it]) intercepts[it].r() else "${slopes[it].r()}x+${intercepts[it].r()}" }} rounded=$rounded"
  is PerFrameComponent.OfSecond -> "second(${inner.describe()})"
  is PerFrameComponent.OfThird -> "third(${inner.describe()})"
  is PerFrameComponent.On -> "over $i,$j (${inner.describe()})"
  is PerFrameComponent.Rounded -> "rounded(${inner.describe()})"
  is PerFrameComponent.Sum -> "sum(${a.describe()}; ${b.describe()})"
  is PerFrameComponent.Prod -> "product(${a.describe()}; ${b.describe()})"
  is PerFrameComponent.ShiftedProd -> "${k.r()} + ${m.r()} * product(${a.describe()}; ${b.describe()})"
}

internal fun CompiledPerFrameForm.describe(): String {
  val inputs = listOfNotNull(
    input?.describe() ?: remote?.describe(),
    input2?.describe() ?: remote2?.describe(),
    input3?.describe() ?: remote3?.describe(),
  )
  return "inputs=$inputs out=${components.map { it.describe() }} ctor=$ctor fallback=${fallback.map { it.r() }}"
}
