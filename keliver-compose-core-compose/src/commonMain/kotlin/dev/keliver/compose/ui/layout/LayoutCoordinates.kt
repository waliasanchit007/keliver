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
package dev.keliver.compose.ui.layout

import androidx.compose.runtime.Immutable
import dev.keliver.calls.compose.ui.geometry.Offset
import dev.keliver.calls.compose.ui.geometry.Rect
import dev.keliver.compose.ui.unit.IntSize

private const val SNAPSHOT =
  "Keliver: the guest's LayoutCoordinates is a snapshot the host took when it called back (MS4-46), and the guest " +
    "cannot ask the host's layout for more. Read size, positionInRoot(), positionInWindow(), positionInParent() or " +
    "boundsInRoot(), boundsInWindow(), boundsInParent(), or measure in an app component."

/**
 * The guest's `androidx.compose.ui.layout.LayoutCoordinates` (MS4-46, K11): what `Modifier.onGloballyPositioned`
 * and `Modifier.onPlaced` pass. Compose's is a live view of the host's layout tree, whose methods read the
 * host synchronously, and a guest is a message away. So the host takes a **snapshot** when it calls back,
 * of the size and of the position and bounds in the root, the window and the parent, and sends it with the
 * event. Read it with Compose's own functions (`coordinates.size`, `coordinates.positionInRoot()`,
 * `coordinates.boundsInWindow()`). What a snapshot cannot answer (another point's position, the parent's
 * coordinates, alignment lines) is a compile error with this message.
 *
 * Positions and bounds are pixels, as Compose's are. A value travels as a 31-bit word (`HostWords`), so a
 * fractional position keeps 22 of its float's 23 mantissa bits: within 0.0001 px below 1000 px, and
 * whole pixels and halves exactly.
 */
@Immutable
public class LayoutCoordinates internal constructor(
  /** The size of this layout, in pixels. */
  public val size: IntSize,
  internal val rootPosition: Offset,
  internal val windowPosition: Offset,
  internal val parentPosition: Offset,
  internal val rootBounds: Rect,
  internal val windowBounds: Rect,
  internal val parentBounds: Rect,
) {
  /** True: the host calls back only for a layout that is attached. */
  public val isAttached: Boolean get() = true

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public val parentLayoutCoordinates: Nothing get() = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public val parentCoordinates: Nothing get() = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public val providedAlignmentLines: Nothing get() = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun localToRoot(relativeToLocal: Offset): Nothing = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun localToWindow(relativeToLocal: Offset): Nothing = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun windowToLocal(relativeToWindow: Offset): Nothing = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun localToScreen(relativeToLocal: Offset): Nothing = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun screenToLocal(relativeToScreen: Offset): Nothing = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun localPositionOf(sourceCoordinates: LayoutCoordinates, relativeToSource: Offset = Offset.Zero): Nothing = error("snapshot")

  @Deprecated(SNAPSHOT, level = DeprecationLevel.ERROR)
  public fun localBoundingBoxOf(sourceCoordinates: LayoutCoordinates, clipBounds: Boolean = true): Nothing = error("snapshot")

  override fun equals(other: Any?): Boolean = other is LayoutCoordinates &&
    other.size == size &&
    other.rootPosition == rootPosition &&
    other.windowPosition == windowPosition &&
    other.parentPosition == parentPosition &&
    other.rootBounds.sameAs(rootBounds) &&
    other.windowBounds.sameAs(windowBounds) &&
    other.parentBounds.sameAs(parentBounds)

  override fun hashCode(): Int = (size.hashCode() * 31 + rootPosition.hashCode()) * 31 + windowPosition.hashCode()

  override fun toString(): String =
    "LayoutCoordinates(size=$size, positionInRoot=$rootPosition, positionInWindow=$windowPosition, " +
      "positionInParent=$parentPosition, boundsInRoot=${rootBounds.text()}, boundsInWindow=${windowBounds.text()}, " +
      "boundsInParent=${parentBounds.text()})"
}

private fun Rect.sameAs(other: Rect): Boolean = left == other.left && top == other.top && right == other.right && bottom == other.bottom

private fun Rect.text(): String = "Rect($left, $top, $right, $bottom)"

/** The position of this layout's top left in the root, in pixels (Compose's `positionInRoot()`). */
public fun LayoutCoordinates.positionInRoot(): Offset = rootPosition

/** The position of this layout's top left in the window, in pixels (Compose's `positionInWindow()`). */
public fun LayoutCoordinates.positionInWindow(): Offset = windowPosition

/** The position of this layout's top left in its parent, in pixels (Compose's `positionInParent()`). */
public fun LayoutCoordinates.positionInParent(): Offset = parentPosition

/** This layout's bounds in the root, clipped by its ancestors (Compose's `boundsInRoot()`). */
public fun LayoutCoordinates.boundsInRoot(): Rect = rootBounds

/** This layout's bounds in the window, clipped by its ancestors and the window (Compose's `boundsInWindow()`). */
public fun LayoutCoordinates.boundsInWindow(): Rect = windowBounds

/** This layout's bounds in its parent (Compose's `boundsInParent()`). */
public fun LayoutCoordinates.boundsInParent(): Rect = parentBounds
