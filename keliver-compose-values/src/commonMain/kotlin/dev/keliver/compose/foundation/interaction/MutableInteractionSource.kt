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

package dev.keliver.compose.foundation.interaction

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.KeliverErrorStub
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * The guest's `androidx.compose.foundation.interaction.InteractionSource` (docs/COMPOSE_GENERATOR_DESIGN.md §46b).
 *
 * The host owns the real source of each widget and modifier that takes a guest source. A guest **reads** it
 * ([collectIsPressedAsState], [collectIsFocusedAsState], [collectIsHoveredAsState], [collectIsDraggedAsState]): the host
 * reports the state's bits, only for what is being read, and only the latest one once the guest has taken the last. A guest
 * **cannot** emit or collect interactions (`interactions`, `emit`, `tryEmit` are compile errors).
 *
 * One source given to several elements joins their states **in the guest**: it is pressed while any of them is, as in Compose.
 * On the host each element has its own source, so they do not draw each other's interactions as Compose's would: a `Switch`
 * that shares its row's source does not grow its thumb while the row is pressed. Draw such a change from the state read here.
 */
public sealed interface InteractionSource

/**
 * Compose's `MutableInteractionSource`: one a widget or a modifier takes (see [InteractionSource]).
 *
 * One source given to several elements joins their states **in the guest**: it is pressed while any of them is, as in Compose.
 * On the host each element has its own source, so they do not draw each other's interactions as Compose's would: a `Switch`
 * that shares its row's source does not grow its thumb while the row is pressed. Draw such a change from the state read here.
 */
public sealed interface MutableInteractionSource : InteractionSource

/** The bits of a reported state: the same numbers the host sends. */
@KeliverGeneratedApi
public object InteractionBits {
  public const val PRESSED: Int = 1
  public const val FOCUSED: Int = 2
  public const val HOVERED: Int = 4
  public const val DRAGGED: Int = 8
}

private class HostSource : MutableInteractionSource {
  /** Readers per bit, so a bit nothing reads any more is no longer asked for. */
  private val readers = IntArray(4)

  /** Per bit, how many of the source's elements report it. */
  private val elements = IntArray(4)

  /** The bits some composition reads now. Set while the reader composes, so the widgets composed after it send it at once. */
  var mask by mutableIntStateOf(0)

  /** The bits at least one of the source's elements reports: what the readers see. */
  var bits by mutableIntStateOf(0)
    private set

  fun read(bit: Int, delta: Int) {
    val i = bit.countTrailingZeroBits()
    readers[i] += delta
    val old = Snapshot.withoutReadObservation { mask }
    val now = if (readers[i] > 0) old or bit else old and bit.inv()
    if (now != old) mask = now
  }

  /** One element's reported bits went from [old] to [new]. */
  fun move(old: Int, new: Int) {
    var joined = 0
    for (i in elements.indices) {
      elements[i] += ((new shr i) and 1) - ((old shr i) and 1)
      if (elements[i] > 0) joined = joined or (1 shl i)
    }
    bits = joined
  }
}

/**
 * One widget's or modifier's place at a [source][MutableInteractionSource], kept while it is composed. Its [reportCount] is its
 * own state, so a report recomposes the widget it is for and not the others that share the source.
 */
@KeliverGeneratedApi
public class InteractionSlot(source: MutableInteractionSource) {
  private val source = source as HostSource
  private var bits = 0

  /** How many reports this element has taken: sent back to the host, which then sends the next one. */
  public var reportCount: Int by mutableIntStateOf(0)
    private set

  /** The host's report for this element: [bits] as [InteractionBits]. */
  public fun report(bits: Int) {
    source.move(this.bits, bits)
    this.bits = bits
    reportCount++
  }

  /** The element left, or nobody reads its state: whatever it had reported is over. */
  public fun release() {
    source.move(bits, 0)
    bits = 0
    reportCount = 0
  }
}

/** One composition reading one bit: counted from the moment it composes until it leaves (or is abandoned). */
private class Reader(private val source: HostSource, private val bit: Int) : RememberObserver {
  init {
    source.read(bit, 1)
  }

  override fun onRemembered() = Unit
  override fun onForgotten() = source.read(bit, -1)
  override fun onAbandoned() = source.read(bit, -1)
}

/** Compose's `MutableInteractionSource()`: a new source (see [MutableInteractionSource]). */
public fun MutableInteractionSource(): MutableInteractionSource = HostSource()

/** The bits a guest reads now: 0 when nothing reads the source. */
@KeliverGeneratedApi
public val MutableInteractionSource.readMask: Int get() = (this as HostSource).mask

@Composable
private fun InteractionSource.collect(bit: Int): State<Boolean> {
  val source = this as HostSource
  remember(source, bit) { Reader(source, bit) }
  return remember(source, bit) { derivedStateOf { source.bits and bit != 0 } }
}

/**
 * Compose's `collectIsPressedAsState()`: true while a widget or click that takes this source is pressed, as Compose itself
 * sees it on the host. The state follows the host by one round trip (a frame or two), so a press shorter than that shows nothing.
 */
@Composable
public fun InteractionSource.collectIsPressedAsState(): State<Boolean> = collect(InteractionBits.PRESSED)

/** Compose's `collectIsFocusedAsState()`: as [collectIsPressedAsState], for focus. */
@Composable
public fun InteractionSource.collectIsFocusedAsState(): State<Boolean> = collect(InteractionBits.FOCUSED)

/** Compose's `collectIsHoveredAsState()`: as [collectIsPressedAsState], for a pointer over the element. */
@Composable
public fun InteractionSource.collectIsHoveredAsState(): State<Boolean> = collect(InteractionBits.HOVERED)

/** Compose's `collectIsDraggedAsState()`: as [collectIsPressedAsState], for a drag. */
@Composable
public fun InteractionSource.collectIsDraggedAsState(): State<Boolean> = collect(InteractionBits.DRAGGED)

private const val FLOW_MESSAGE: String =
  "Keliver: the guest cannot collect or emit interactions: the source lives on the host, which reports only its state " +
    "(collectIsPressedAsState, collectIsFocusedAsState, collectIsHoveredAsState, collectIsDraggedAsState)."

@KeliverErrorStub
@Deprecated(FLOW_MESSAGE, level = DeprecationLevel.ERROR)
public val InteractionSource.interactions: Nothing get() = error(FLOW_MESSAGE)

@KeliverErrorStub
@Deprecated(FLOW_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.emit(interaction: Any): Nothing = error(FLOW_MESSAGE)

@KeliverErrorStub
@Deprecated(FLOW_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.tryEmit(interaction: Any): Nothing = error(FLOW_MESSAGE)
