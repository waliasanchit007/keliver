/*
 * Copyright (C) 2022 Square, Inc.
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
package dev.keliver.layout

import dev.keliver.layout.api.CrossAxisAlignment
import dev.keliver.schema.DrawingLayers
import dev.keliver.schema.Modifier
import dev.keliver.ui.Dp

/**
 * Configure how much of the remaining space in the layout should be assigned to this item.
 *
 * [Grow] increases the amount of remaining space to assign to this item. [value] must be non-negative (i.e. >= 0).
 *
 * https://developer.mozilla.org/en-US/docs/Web/CSS/flex-grow
 */
@DrawingLayers(0)
@Modifier(1, RowScope::class, ColumnScope::class)
public data class Grow(
  val value: Double,
)

/**
 * Configure how much of the remaining space in the layout should be assigned to this item.
 *
 * [Shrink] decreases the amount of remaining space to assign to this item. [value] must be non-negative (i.e. >= 0).
 *
 * https://developer.mozilla.org/en-US/docs/Web/CSS/flex-shrink
 */
@DrawingLayers(0)
@Modifier(2, RowScope::class, ColumnScope::class)
public data class Shrink(
  val value: Double,
)

/**
 * Add additional space around the item.
 */
@DrawingLayers(0)
@Modifier(3, RowScope::class, ColumnScope::class, BoxScope::class)
public data class Margin(
  val margin: dev.keliver.ui.Margin,
)

/**
 * Set the alignment for an item along the horizontal axis.
 */
@DrawingLayers(0)
@Modifier(4, ColumnScope::class, BoxScope::class)
public data class HorizontalAlignment(
  val alignment: CrossAxisAlignment,
)

/**
 * Set the alignment for an item along the vertical axis.
 */
@DrawingLayers(0)
@Modifier(5, RowScope::class, BoxScope::class)
public data class VerticalAlignment(
  val alignment: CrossAxisAlignment,
)

/**
 * Set a required width for an item.
 */
@DrawingLayers(0)
@Modifier(6, RowScope::class, ColumnScope::class, BoxScope::class)
public data class Width(
  val width: Dp,
)

/**
 * Set a required height for an item.
 */
@DrawingLayers(0)
@Modifier(7, RowScope::class, ColumnScope::class, BoxScope::class)
public data class Height(
  val height: Dp,
)

/**
 * Set a required width and height for an item.
 */
@DrawingLayers(0)
@Modifier(8, RowScope::class, ColumnScope::class, BoxScope::class)
public data class Size(
  val width: Dp,
  val height: Dp,
)

/**
 * This value acts as a weight for the width/height of a widget along the main axis.
 *
 * For instance, setting `flex(1.0)` on each widget in a layout will create equally sized widgets.
 *
 * https://developer.mozilla.org/en-US/docs/Web/CSS/flex
 */
@DrawingLayers(0)
@Modifier(9, RowScope::class, ColumnScope::class)
public data class Flex(
  val value: Double,
)
