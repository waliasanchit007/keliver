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
@file:Suppress("ktlint:standard:property-naming", "ktlint:standard:function-naming") // Compose's own names.

package dev.keliver.compose.ui.graphics.vector

import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin

/*
 * The defaults and helpers of `androidx.compose.ui.graphics.vector` that an icon file names: Compose's names and values.
 */

public const val DefaultGroupName: String = ""
public const val DefaultRotation: Float = 0.0f
public const val DefaultPivotX: Float = 0.0f
public const val DefaultPivotY: Float = 0.0f
public const val DefaultScaleX: Float = 1.0f
public const val DefaultScaleY: Float = 1.0f
public const val DefaultTranslationX: Float = 0.0f
public const val DefaultTranslationY: Float = 0.0f

public val EmptyPath: List<PathNode> = emptyList()

public const val DefaultPathName: String = ""
public const val DefaultStrokeLineWidth: Float = 0.0f
public const val DefaultStrokeLineMiter: Float = 4.0f
public const val DefaultTrimPathStart: Float = 0.0f
public const val DefaultTrimPathEnd: Float = 1.0f
public const val DefaultTrimPathOffset: Float = 0.0f

public val DefaultStrokeLineCap: StrokeCap get() = StrokeCap.Butt
public val DefaultStrokeLineJoin: StrokeJoin get() = StrokeJoin.Miter
public val DefaultTintBlendMode: BlendMode get() = BlendMode.SrcIn
public val DefaultTintColor: Color get() = Color.Transparent
public val DefaultFillType: PathFillType get() = PathFillType.NonZero

/** As `androidx.compose.ui.graphics.vector.PathData`: the nodes [block] adds. */
public inline fun PathData(block: PathBuilder.() -> Unit): List<PathNode> = PathBuilder().apply(block).nodes

/**
 * As `androidx.compose.ui.graphics.vector.addPathNodes`: the nodes of an SVG path's text (`"M12 2L2 22h20z"`). Null is
 * [EmptyPath]; an unknown command is an [IllegalArgumentException].
 */
public fun addPathNodes(pathStr: String?): List<PathNode> = if (pathStr == null) EmptyPath else PathParser().parsePathString(pathStr).toNodes()
