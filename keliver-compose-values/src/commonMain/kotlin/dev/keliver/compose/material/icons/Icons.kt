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
package dev.keliver.compose.material.icons

import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.vector.DefaultFillType
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.PathBuilder
import dev.keliver.compose.ui.graphics.vector.path
import dev.keliver.compose.ui.unit.dp

/**
 * The guest mirror of `androidx.compose.material.icons.Icons`. Each icon is an extension property
 * in its theme's package (`dev.keliver.compose.material.icons.filled.ChevronRight`), generated
 * from the icon group's allowlist. An icon of material-icons-core that is not on the list (`Icons.Outlined.Home`) is a compile
 * error that says what to use.
 */
public object Icons {
  public object Filled
  public object Outlined
  public object Rounded
  public object Sharp
  public object TwoTone
  public object AutoMirrored {
    public object Filled
    public object Outlined
    public object Rounded
    public object Sharp
    public object TwoTone
    public val Default: Filled = Filled
  }
  public val Default: Filled = Filled
}

/** As `androidx.compose.material.icons.materialIcon`: an own icon with the size of a Material one. */
public inline fun materialIcon(
  name: String,
  autoMirror: Boolean = false,
  block: ImageVector.Builder.() -> ImageVector.Builder,
): ImageVector = ImageVector.Builder(
  name = name,
  defaultWidth = 24.dp,
  defaultHeight = 24.dp,
  viewportWidth = 24f,
  viewportHeight = 24f,
  autoMirror = autoMirror,
).block().build()

/** As `androidx.compose.material.icons.materialPath`: a path filled with black, which the icon's tint colours. */
public inline fun ImageVector.Builder.materialPath(
  fillAlpha: Float = 1f,
  strokeAlpha: Float = 1f,
  pathFillType: PathFillType = DefaultFillType,
  pathBuilder: PathBuilder.() -> Unit,
): ImageVector.Builder = path(
  fill = SolidColor(Color.Black),
  fillAlpha = fillAlpha,
  stroke = null,
  strokeAlpha = strokeAlpha,
  strokeLineWidth = 1f,
  strokeLineCap = StrokeCap.Butt,
  strokeLineJoin = StrokeJoin.Bevel,
  strokeLineMiter = 1f,
  pathFillType = pathFillType,
  pathBuilder = pathBuilder,
)
