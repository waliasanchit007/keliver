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
package dev.keliver.compose.ui.graphics.vector

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import dev.keliver.compose.KeliverErrorStub
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.painter.VectorPainter
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The guest mirror of `androidx.compose.ui.graphics.vector.ImageVector` (docs/COMPOSE_GENERATOR_DESIGN.md §50). Two kinds:
 *
 * - an icon of a group the host includes (`Icons.Filled.ChevronRight`), which is its **name**: the host has the paths;
 * - an app's **own icon**, made with [Builder] as in Compose, whose paths cross to the host as text ([ImageVectorCodec]).
 */
@Immutable
@Serializable(with = ImageVectorCodec::class)
public class ImageVector private constructor(
  public val name: String,
  public val defaultWidth: Dp,
  public val defaultHeight: Dp,
  public val viewportWidth: Float,
  public val viewportHeight: Float,
  /** Null: an icon of a host's group. */
  private val ownRoot: VectorGroup?,
  public val tintColor: Color,
  public val tintBlendMode: BlendMode,
  public val autoMirror: Boolean,
  private var written: JsonObject?,
) {
  /** The icon a host's icon group has under [name] (`"Filled.ChevronRight"`): what `Icons.Filled.ChevronRight` is. */
  public constructor(name: String) : this(
    name = name,
    // Every Material icon has these.
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    ownRoot = null,
    tintColor = Color.Unspecified,
    tintBlendMode = BlendMode.SrcIn,
    autoMirror = name.startsWith("AutoMirrored."),
    written = null,
  )

  /** The icon's paths and groups. Only an app's own icon has them here. */
  public val root: VectorGroup
    get() = ownRoot ?: throw UnsupportedOperationException(
      "Keliver: the paths of `$name` are in the host, which has this icon by name; a guest can only read the root of an icon it built with ImageVector.Builder",
    )

  /** Whether the app built this icon, so its paths are in [root]; false for an icon of a host's group. */
  @KeliverGeneratedApi
  public val isOwn: Boolean get() = ownRoot != null

  /** An own icon's wire, written once however often the icon is sent. */
  internal val description: JsonObject get() = written ?: writeOwnIcon(this).also { written = it }

  private var hash = 0

  // An own icon's wire is its content, so the comparison is Compose's (by content), without walking the paths twice.
  override fun equals(other: Any?): Boolean = this === other ||
    other is ImageVector &&
    other.name == name &&
    (other.ownRoot == null) == (ownRoot == null) &&
    (ownRoot == null || other.hashCode() == hashCode() && other.description == description)

  override fun hashCode(): Int {
    if (ownRoot == null) return name.hashCode()
    if (hash == 0) hash = description.hashCode()
    return hash
  }

  override fun toString(): String = "ImageVector($name)"

  /**
   * As `androidx.compose.ui.graphics.vector.ImageVector.Builder`: builds an app's own icon. An icon file exported from a design
   * tool or from Android Studio compiles with its imports changed.
   */
  public class Builder(
    private val name: String = DefaultGroupName,
    private val defaultWidth: Dp,
    private val defaultHeight: Dp,
    private val viewportWidth: Float,
    private val viewportHeight: Float,
    private val tintColor: Color = Color.Unspecified,
    private val tintBlendMode: BlendMode = BlendMode.SrcIn,
    private val autoMirror: Boolean = false,
  ) {
    /** The open groups, the root first. */
    private val open = ArrayList<OpenGroup>().apply { add(OpenGroup()) }
    private var consumed = false

    /** Opens a group: what is added until the matching [clearGroup] is in it. */
    public fun addGroup(
      name: String = DefaultGroupName,
      rotate: Float = DefaultRotation,
      pivotX: Float = DefaultPivotX,
      pivotY: Float = DefaultPivotY,
      scaleX: Float = DefaultScaleX,
      scaleY: Float = DefaultScaleY,
      translationX: Float = DefaultTranslationX,
      translationY: Float = DefaultTranslationY,
      clipPathData: List<PathNode> = EmptyPath,
    ): Builder {
      ensureNotConsumed()
      open += OpenGroup(name, rotate, pivotX, pivotY, scaleX, scaleY, translationX, translationY, clipPathData)
      return this
    }

    /** Closes the group [addGroup] opened last. */
    public fun clearGroup(): Builder {
      ensureNotConsumed()
      check(open.size > 1) { "clearGroup without an addGroup" }
      val closed = open.removeAt(open.size - 1).toGroup()
      // `add`, not `+=`: a group is a list of its nodes, which `+=` would add in its place.
      open.last().children.add(closed)
      return this
    }

    public fun addPath(
      pathData: List<PathNode>,
      pathFillType: PathFillType = DefaultFillType,
      name: String = DefaultPathName,
      fill: Brush? = null,
      fillAlpha: Float = 1.0f,
      stroke: Brush? = null,
      strokeAlpha: Float = 1.0f,
      strokeLineWidth: Float = DefaultStrokeLineWidth,
      strokeLineCap: StrokeCap = DefaultStrokeLineCap,
      strokeLineJoin: StrokeJoin = DefaultStrokeLineJoin,
      strokeLineMiter: Float = DefaultStrokeLineMiter,
      trimPathStart: Float = DefaultTrimPathStart,
      trimPathEnd: Float = DefaultTrimPathEnd,
      trimPathOffset: Float = DefaultTrimPathOffset,
    ): Builder {
      ensureNotConsumed()
      open.last().children.add(
        VectorPath(
          name,
          pathData,
          pathFillType,
          fill,
          fillAlpha,
          stroke,
          strokeAlpha,
          strokeLineWidth,
          strokeLineCap,
          strokeLineJoin,
          strokeLineMiter,
          trimPathStart,
          trimPathEnd,
          trimPathOffset,
        ),
      )
      return this
    }

    /** The icon. A builder is used once, as in Compose. */
    public fun build(): ImageVector {
      ensureNotConsumed()
      while (open.size > 1) clearGroup()
      consumed = true
      return own(name, defaultWidth, defaultHeight, viewportWidth, viewportHeight, open.single().toGroup(), tintColor, tintBlendMode, autoMirror)
    }

    private fun ensureNotConsumed() {
      check(!consumed) { "ImageVector.Builder is single use, create a new instance to create a new ImageVector" }
    }
  }

  private class OpenGroup(
    val name: String = DefaultGroupName,
    val rotation: Float = DefaultRotation,
    val pivotX: Float = DefaultPivotX,
    val pivotY: Float = DefaultPivotY,
    val scaleX: Float = DefaultScaleX,
    val scaleY: Float = DefaultScaleY,
    val translationX: Float = DefaultTranslationX,
    val translationY: Float = DefaultTranslationY,
    val clipPathData: List<PathNode> = EmptyPath,
  ) {
    val children = ArrayList<VectorNode>()

    fun toGroup() = VectorGroup(name, rotation, pivotX, pivotY, scaleX, scaleY, translationX, translationY, clipPathData, children)
  }

  public companion object {
    /** An own icon; [read] is the wire it was read from, null for one an app built. */
    internal fun own(
      name: String,
      defaultWidth: Dp,
      defaultHeight: Dp,
      viewportWidth: Float,
      viewportHeight: Float,
      root: VectorGroup,
      tintColor: Color,
      tintBlendMode: BlendMode,
      autoMirror: Boolean,
      read: JsonObject? = null,
    ): ImageVector = ImageVector(name, defaultWidth, defaultHeight, viewportWidth, viewportHeight, root, tintColor, tintBlendMode, autoMirror, read)
  }
}

/** As `androidx.compose.ui.graphics.vector.VectorNode`: a [VectorGroup] or a [VectorPath] of an own icon. */
public sealed class VectorNode

/** As `androidx.compose.ui.graphics.vector.VectorGroup`: paths and groups drawn under one transform and clip. */
@Immutable
public class VectorGroup internal constructor(
  public val name: String = DefaultGroupName,
  public val rotation: Float = DefaultRotation,
  public val pivotX: Float = DefaultPivotX,
  public val pivotY: Float = DefaultPivotY,
  public val scaleX: Float = DefaultScaleX,
  public val scaleY: Float = DefaultScaleY,
  public val translationX: Float = DefaultTranslationX,
  public val translationY: Float = DefaultTranslationY,
  public val clipPathData: List<PathNode> = EmptyPath,
  private val children: List<VectorNode> = emptyList(),
) : VectorNode(),
  Iterable<VectorNode> {
  public val size: Int get() = children.size

  public operator fun get(index: Int): VectorNode = children[index]

  override fun iterator(): Iterator<VectorNode> = children.iterator()

  override fun equals(other: Any?): Boolean = this === other ||
    other is VectorGroup &&
    other.name == name &&
    other.rotation == rotation &&
    other.pivotX == pivotX &&
    other.pivotY == pivotY &&
    other.scaleX == scaleX &&
    other.scaleY == scaleY &&
    other.translationX == translationX &&
    other.translationY == translationY &&
    other.clipPathData == clipPathData &&
    other.children == children

  override fun hashCode(): Int = (name.hashCode() * 31 + rotation.hashCode()) * 31 + children.hashCode()
}

/** As `androidx.compose.ui.graphics.vector.VectorPath`: one path of an own icon and how it is painted. */
@Immutable
public class VectorPath internal constructor(
  public val name: String,
  public val pathData: List<PathNode>,
  public val pathFillType: PathFillType,
  public val fill: Brush?,
  public val fillAlpha: Float,
  public val stroke: Brush?,
  public val strokeAlpha: Float,
  public val strokeLineWidth: Float,
  public val strokeLineCap: StrokeCap,
  public val strokeLineJoin: StrokeJoin,
  public val strokeLineMiter: Float,
  public val trimPathStart: Float,
  public val trimPathEnd: Float,
  public val trimPathOffset: Float,
) : VectorNode() {
  override fun equals(other: Any?): Boolean = this === other ||
    other is VectorPath &&
    other.name == name &&
    other.pathFillType == pathFillType &&
    other.fill == fill &&
    other.fillAlpha == fillAlpha &&
    other.stroke == stroke &&
    other.strokeAlpha == strokeAlpha &&
    other.strokeLineWidth == strokeLineWidth &&
    other.strokeLineCap == strokeLineCap &&
    other.strokeLineJoin == strokeLineJoin &&
    other.strokeLineMiter == strokeLineMiter &&
    other.trimPathStart == trimPathStart &&
    other.trimPathEnd == trimPathEnd &&
    other.trimPathOffset == trimPathOffset &&
    other.pathData == pathData

  override fun hashCode(): Int = (name.hashCode() * 31 + pathData.hashCode()) * 31 + (fill?.hashCode() ?: 0)
}

/** As `androidx.compose.ui.graphics.vector.path`: adds a path whose commands [pathBuilder] writes. */
public inline fun ImageVector.Builder.path(
  name: String = DefaultPathName,
  fill: Brush? = null,
  fillAlpha: Float = 1.0f,
  stroke: Brush? = null,
  strokeAlpha: Float = 1.0f,
  strokeLineWidth: Float = DefaultStrokeLineWidth,
  strokeLineCap: StrokeCap = DefaultStrokeLineCap,
  strokeLineJoin: StrokeJoin = DefaultStrokeLineJoin,
  strokeLineMiter: Float = DefaultStrokeLineMiter,
  pathFillType: PathFillType = DefaultFillType,
  pathBuilder: PathBuilder.() -> Unit,
): ImageVector.Builder = addPath(
  PathData(pathBuilder),
  pathFillType,
  name,
  fill,
  fillAlpha,
  stroke,
  strokeAlpha,
  strokeLineWidth,
  strokeLineCap,
  strokeLineJoin,
  strokeLineMiter,
)

/** As `androidx.compose.ui.graphics.vector.group`: what [block] adds is in one group. */
public inline fun ImageVector.Builder.group(
  name: String = DefaultGroupName,
  rotate: Float = DefaultRotation,
  pivotX: Float = DefaultPivotX,
  pivotY: Float = DefaultPivotY,
  scaleX: Float = DefaultScaleX,
  scaleY: Float = DefaultScaleY,
  translationX: Float = DefaultTranslationX,
  translationY: Float = DefaultTranslationY,
  clipPathData: List<PathNode> = EmptyPath,
  block: ImageVector.Builder.() -> Unit,
): ImageVector.Builder = apply {
  addGroup(name, rotate, pivotX, pivotY, scaleX, scaleY, translationX, translationY, clipPathData)
  block()
  clearGroup()
}

/** As `androidx.compose.ui.graphics.vector.rememberVectorPainter(image)`: the host paints the icon. */
@Composable
public fun rememberVectorPainter(image: ImageVector): VectorPainter = remember(image) { VectorPainter.of(image) }

/** Compose's form whose content is composables (`Path`, `Group`), which may change on every frame: not in a guest. */
@KeliverErrorStub
@Deprecated(
  "Keliver: `rememberVectorPainter` with a composable content is not available: its paths are composed in the app and may change on every frame, and a guest only describes an icon. Build the icon with `ImageVector.Builder` and pass it to `rememberVectorPainter(image)`; animate the element that shows it.",
  level = DeprecationLevel.ERROR,
)
@Suppress("UNUSED_PARAMETER")
@Composable
public fun rememberVectorPainter(
  defaultWidth: Dp,
  defaultHeight: Dp,
  viewportWidth: Float = Float.NaN,
  viewportHeight: Float = Float.NaN,
  name: String = "VectorRootGroup",
  tintColor: Color = Color.Unspecified,
  tintBlendMode: BlendMode = BlendMode.SrcIn,
  autoMirror: Boolean = false,
  content: @Composable (viewportWidth: Float, viewportHeight: Float) -> Unit,
): Nothing = error("rememberVectorPainter with a content is not available")
