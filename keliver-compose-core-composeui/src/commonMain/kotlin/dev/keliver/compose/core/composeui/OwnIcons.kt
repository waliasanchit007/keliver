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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalAtomicApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import dev.keliver.compose.ui.graphics.Brush as K_Brush
import dev.keliver.compose.ui.graphics.PathFillType as K_PathFillType
import dev.keliver.compose.ui.graphics.vector.ImageVector as K_ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.graphics.vector.VectorGroup as K_VectorGroup
import dev.keliver.compose.ui.graphics.vector.VectorPath as K_VectorPath
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * An app's own icons on the host (docs/COMPOSE_GENERATOR_DESIGN.md §47): Compose's own [ImageVector], built once per icon and
 * colours and kept, so a list of rows with one icon has one vector. The newest [MAX_ICONS] are kept, within [MAX_PATH_TEXT].
 *
 * An icon Compose refuses (a path that is no path) is the placeholder and one report, and is kept as such: nothing is thrown in
 * a frame and nothing is tried again in the next one.
 */
internal object OwnIcons {
  internal const val MAX_ICONS = 128

  /** The characters of the paths of all icons kept. */
  internal const val MAX_PATH_TEXT = 500_000

  private data class Key(val icon: K_ImageVector, val paints: List<Brush>, val tint: Color)

  private class Built(val icon: ImageVector, val pathText: Int)

  // Copied on each new icon: a frame reads it without a lock.
  private val kept = AtomicReference<Map<Key, Built>>(emptyMap())

  internal val size: Int get() = kept.load().size

  /** For tests. */
  internal fun reset() = kept.store(emptyMap())

  /** The brushes of [icon] in the order [icon] is built, for the composition to resolve (a theme colour follows the theme). */
  fun brushes(icon: K_ImageVector): List<K_Brush> = buildList { addBrushes(icon.root) }

  private fun MutableList<K_Brush>.addBrushes(group: K_VectorGroup) {
    for (node in group) {
      when (node) {
        is K_VectorGroup -> addBrushes(node)
        is K_VectorPath -> {
          node.fill?.let(::add)
          node.stroke?.let(::add)
        }
      }
    }
  }

  /** [icon] as Compose's, drawn with [paints] (what [brushes] became) and [tint]. */
  fun get(icon: K_ImageVector, paints: List<Brush>, tint: Color): ImageVector {
    val key = Key(icon, paints, tint)
    kept.load()[key]?.let { return it.icon }
    val built = build(key)
    while (true) {
      val current = kept.load()
      val next = LinkedHashMap(current)
      next[key] = built
      var text = next.values.sumOf { it.pathText }
      val oldest = next.entries.iterator()
      while (oldest.hasNext() && (next.size > MAX_ICONS || text > MAX_PATH_TEXT)) {
        text -= oldest.next().value.pathText
        oldest.remove()
      }
      if (kept.compareAndSet(current, next)) return built.icon
    }
  }

  private fun build(key: Key): Built {
    val builder = Builder(key.paints.iterator())
    val icon = try {
      builder.build(key.icon, key.tint)
    } catch (e: RuntimeException) {
      // As the decoder names it: an icon with no name by its size and the start of its first path.
      val name = key.icon.name.take(40)
      val which = if (name.isEmpty()) "with no name (${ImageVectorCodec.toJson(key.icon).toString().take(60)})" else "'$name'"
      reportMismatchOnce("the app's own icon $which has a path that could not be read; a placeholder instead")
      Icons.Filled.Info
    }
    return Built(icon, builder.pathText)
  }

  private class Builder(private val paints: Iterator<Brush>) {
    var pathText = 0

    fun build(icon: K_ImageVector, tint: Color): ImageVector = ImageVector.Builder(
      name = icon.name,
      defaultWidth = Dp(icon.defaultWidth.value),
      defaultHeight = Dp(icon.defaultHeight.value),
      viewportWidth = icon.viewportWidth,
      viewportHeight = icon.viewportHeight,
      tintColor = tint,
      tintBlendMode = icon.tintBlendMode.toCompose(),
      autoMirror = icon.autoMirror,
    ).apply { add(icon.root) }.build()

    private fun ImageVector.Builder.add(group: K_VectorGroup) {
      for (node in group) {
        when (node) {
          is K_VectorGroup -> {
            addGroup(
              name = node.name,
              rotate = node.rotation,
              pivotX = node.pivotX,
              pivotY = node.pivotY,
              scaleX = node.scaleX,
              scaleY = node.scaleY,
              translationX = node.translationX,
              translationY = node.translationY,
              clipPathData = nodes(node.clipPathData),
            )
            add(node)
            clearGroup()
          }
          is K_VectorPath -> addPath(
            pathData = nodes(node.pathData),
            pathFillType = if (node.pathFillType == K_PathFillType.EvenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            name = node.name,
            fill = node.fill?.let { paints.next() },
            fillAlpha = node.fillAlpha,
            stroke = node.stroke?.let { paints.next() },
            strokeAlpha = node.strokeAlpha,
            strokeLineWidth = node.strokeLineWidth,
            strokeLineCap = node.strokeLineCap.toCompose(),
            strokeLineJoin = node.strokeLineJoin.toCompose(),
            strokeLineMiter = node.strokeLineMiter,
            trimPathStart = node.trimPathStart,
            trimPathEnd = node.trimPathEnd,
            trimPathOffset = node.trimPathOffset,
          )
        }
      }
    }

    private fun nodes(path: List<dev.keliver.compose.ui.graphics.vector.PathNode>): List<PathNode> {
      val text = ImageVectorCodec.pathText(path)
      pathText += text.length
      return addPathNodes(text)
    }
  }
}
