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
@file:Suppress("ktlint:standard:property-naming", "ktlint:standard:backing-property-naming", "ObjectPropertyName")

package dev.keliver.compose.core.composeui.ownicons.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.Image
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material.icons.materialIcon
import dev.keliver.compose.material.icons.materialPath
import dev.keliver.compose.material3.Icon
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.PathFillType.Companion.NonZero
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeCap.Companion.Butt
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.StrokeJoin.Companion.Miter
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.PathData
import dev.keliver.compose.ui.graphics.vector.VectorPath
import dev.keliver.compose.ui.graphics.vector.addPathNodes
import dev.keliver.compose.ui.graphics.vector.group
import dev.keliver.compose.ui.graphics.vector.path
import dev.keliver.compose.ui.graphics.vector.rememberVectorPainter
import dev.keliver.compose.ui.unit.dp

/*
 * An app's own icons as tools export them (docs/COMPOSE_GENERATOR_DESIGN.md §54). `guest/ExportedIcons.kt` differs from
 * `native/ExportedIcons.kt` in its package and imports only (`OwnIconsTest`).
 */

/** A plain fill, as the SVG to Compose converters write it. */
val Bookmark: ImageVector
  get() {
    if (_bookmark != null) {
      return _bookmark!!
    }
    _bookmark = ImageVector.Builder(
      name = "Bookmark",
      defaultWidth = 24.0.dp,
      defaultHeight = 24.0.dp,
      viewportWidth = 24.0f,
      viewportHeight = 24.0f,
    ).apply {
      path(
        fill = SolidColor(Color(0xFF000000)),
        stroke = null,
        strokeLineWidth = 0.0f,
        strokeLineCap = Butt,
        strokeLineJoin = Miter,
        strokeLineMiter = 4.0f,
        pathFillType = NonZero,
      ) {
        moveTo(17.0f, 3.0f)
        horizontalLineTo(7.0f)
        curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
        lineTo(5.0f, 21.0f)
        lineToRelative(7.0f, -3.0f)
        lineToRelative(7.0f, 3.0f)
        verticalLineTo(5.0f)
        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
        close()
      }
    }.build()
    return _bookmark!!
  }

private var _bookmark: ImageVector? = null

/** Strokes with a cap and a join (Feather's check-circle). */
val CheckCircle: ImageVector
  get() {
    if (_checkCircle != null) {
      return _checkCircle!!
    }
    _checkCircle = ImageVector.Builder(
      name = "CheckCircle",
      defaultWidth = 24.dp,
      defaultHeight = 24.dp,
      viewportWidth = 24f,
      viewportHeight = 24f,
    ).apply {
      path(
        stroke = SolidColor(Color(0xFF2E7D32)),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
      ) {
        moveTo(22f, 11.08f)
        verticalLineTo(12f)
        arcToRelative(10f, 10f, 0f, isMoreThanHalf = true, isPositiveArc = true, -5.93f, -9.14f)
      }
      path(
        stroke = SolidColor(Color(0xFF2E7D32)),
        strokeAlpha = 0.8f,
        strokeLineWidth = 2.5f,
        strokeLineCap = StrokeCap.Square,
        strokeLineJoin = StrokeJoin.Bevel,
      ) {
        moveTo(22f, 4f)
        lineTo(12f, 14.01f)
        lineToRelative(-3f, -3f)
      }
    }.build()
    return _checkCircle!!
  }

private var _checkCircle: ImageVector? = null

/** Two paths with alpha, in Material's own two-tone style, and an even-odd hole. */
val Wallet: ImageVector
  get() {
    if (_wallet != null) {
      return _wallet!!
    }
    _wallet = materialIcon(name = "TwoTone.Wallet") {
      materialPath(fillAlpha = 0.3f, strokeAlpha = 0.3f) {
        moveTo(5.0f, 19.0f)
        horizontalLineToRelative(14.0f)
        verticalLineTo(5.0f)
        horizontalLineTo(5.0f)
        verticalLineToRelative(14.0f)
        close()
      }
      materialPath(fillAlpha = 0.85f, pathFillType = PathFillType.EvenOdd) {
        moveTo(3.0f, 3.0f)
        horizontalLineTo(21.0f)
        verticalLineTo(21.0f)
        horizontalLineTo(3.0f)
        close()
        moveTo(6.5f, 12.0f)
        quadToRelative(0.0f, -5.5f, 5.5f, -5.5f)
        reflectiveQuadToRelative(5.5f, 5.5f)
        reflectiveQuadTo(12.0f, 17.5f)
        reflectiveQuadTo(6.5f, 12.0f)
        close()
      }
    }
    return _wallet!!
  }

private var _wallet: ImageVector? = null

/** Groups with a rotation, a pivot, a scale and a clip, one in the other. */
val Ticket: ImageVector by lazy(LazyThreadSafetyMode.NONE) {
  ImageVector.Builder(
    name = "Ticket",
    defaultWidth = 40.dp,
    defaultHeight = 24.dp,
    viewportWidth = 80f,
    viewportHeight = 48f,
  ).apply {
    group(
      name = "card",
      rotate = -12f,
      pivotX = 40f,
      pivotY = 24f,
      clipPathData = PathData {
        moveTo(8f, 8f)
        horizontalLineTo(72f)
        verticalLineTo(40f)
        horizontalLineTo(8f)
        close()
      },
    ) {
      path(fill = SolidColor(Color(0xFFEF6C00))) {
        moveTo(0f, 0f)
        lineTo(80f, 0f)
        lineTo(80f, 48f)
        lineTo(0f, 48f)
        close()
      }
      group(scaleX = 0.5f, scaleY = 0.75f, translationX = 12f, translationY = 6f) {
        path(name = "hole", fill = SolidColor(Color.White)) {
          moveTo(40f, 24f)
          moveToRelative(-14f, 0f)
          arcToRelative(14f, 14f, 0f, true, false, 28f, 0f)
          arcToRelative(14f, 14f, 0f, true, false, -28f, 0f)
        }
      }
    }
    path(stroke = SolidColor(Color(0x99000000)), strokeLineWidth = 1.5f) {
      moveTo(56f, 2f)
      curveTo(60f, 14f, 50f, 20f, 56f, 30f)
      reflectiveCurveTo(52f, 40f, 56f, 46f)
      reflectiveCurveToRelative(6f, -2f, 8f, 0f)
    }
  }.build()
}

/** A gradient fill, mirrored in a right-to-left layout; its path is SVG text. */
val SendArrow: ImageVector = ImageVector.Builder(
  name = "SendArrow",
  defaultWidth = 24.dp,
  defaultHeight = 24.dp,
  viewportWidth = 960f,
  viewportHeight = 960f,
  autoMirror = true,
).addGroup(translationY = 960f)
  .addPath(
    pathData = addPathNodes("M120-160v-640l760,320L120-160Zm80-120l474-200-474-200v140l240 60-240 60v140Zm0 0v-400Z"),
    fill = Brush.linearGradient(
      0f to Color(0xFF6750A4),
      0.4f to Color(0xFFE91E63),
      1f to Color(0xFFFFC107),
      start = Offset(120f, -800f),
      end = Offset(880f, -160f),
    ),
  )
  .addPath(
    pathData = addPathNodes("M480-900L560-900"),
    stroke = Brush.radialGradient(listOf(Color.Red, Color.Blue), center = Offset(520f, -900f), radius = 60f),
    strokeLineWidth = 40f,
    trimPathStart = 0.25f,
    trimPathEnd = 0.9f,
    trimPathOffset = 0.1f,
  )
  .clearGroup()
  .build()

/** An icon with a tint of its own, of another icon's path. */
val TintedBookmark: ImageVector = ImageVector.Builder(
  defaultWidth = 24.dp,
  defaultHeight = 24.dp,
  viewportWidth = 24f,
  viewportHeight = 24f,
  tintColor = Color(0xFF00695C),
  tintBlendMode = BlendMode.SrcIn,
).addPath(pathData = (Bookmark.root[0] as VectorPath).pathData, fill = SolidColor(Color.Black)).build()

/** An icon drawn in the theme's colours. */
@Composable
private fun themedIcon(): ImageVector {
  val primary = MaterialTheme.colorScheme.primary
  val tertiary = MaterialTheme.colorScheme.tertiary
  return remember(primary, tertiary) {
    ImageVector.Builder("Themed", 24.dp, 24.dp, 24f, 24f).apply {
      path(fill = SolidColor(primary)) {
        moveTo(2f, 2f)
        horizontalLineToRelative(9f)
        verticalLineToRelative(20f)
        horizontalLineToRelative(-9f)
        close()
      }
      path(fill = Brush.verticalGradient(listOf(primary, tertiary)), stroke = SolidColor(tertiary.copy(alpha = 0.5f)), strokeLineWidth = 1f) {
        moveTo(13f, 2f)
        horizontalLineTo(22f)
        verticalLineTo(22f)
        horizontalLineTo(13f)
        close()
      }
    }.build()
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun OwnIconsPanel() {
  val icons = listOf(Bookmark, CheckCircle, Wallet, Ticket, SendArrow)
  Column {
    // As drawn, large.
    Row { for (icon in icons) Icon(icon, contentDescription = null, modifier = Modifier.size(56.dp), tint = Color.Unspecified) }
    // Their own size, tinted by the content colour, a colour, and a colour of the theme.
    Row {
      for (icon in icons) Icon(icon, contentDescription = null)
      Icon(TintedBookmark, contentDescription = null, tint = Color.Unspecified)
    }
    Row { for (icon in icons) Icon(icon, contentDescription = null, tint = Color(0xFFD32F2F)) }
    Row {
      for (icon in icons) Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.secondary))
      Image(themedIcon(), contentDescription = null, modifier = Modifier.size(48.dp))
    }
    Row { for (icon in icons) Image(icon, contentDescription = null, modifier = Modifier.size(40.dp, 32.dp), alpha = 0.6f) }
    // Through a painter.
    Row {
      for (icon in icons) Icon(rememberVectorPainter(icon), contentDescription = null, modifier = Modifier.size(32.dp), tint = Color.Unspecified)
      Image(rememberVectorPainter(SendArrow), contentDescription = null)
    }
  }
}
