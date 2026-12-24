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
package dev.keliver.compose.foundation.layout

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.LayoutDirection
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.toCompact
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/** The guest mirror of `androidx.compose.foundation.layout.PaddingValues`. Wire: `[s,t,e,b]`. */
@Immutable
@OptIn(KeliverGeneratedApi::class)
@Serializable(with = PaddingValuesCodec::class)
public abstract class PaddingValues internal constructor() {
  public abstract val start: Dp
  public abstract val top: Dp
  public abstract val end: Dp
  public abstract val bottom: Dp

  /** Compose's `calculateTopPadding()`. */
  public fun calculateTopPadding(): Dp = top

  /** Compose's `calculateBottomPadding()`. */
  public fun calculateBottomPadding(): Dp = bottom

  /** The padding at the start edge: [start] whatever the direction (the mirror keeps start and end, as Compose's `PaddingValues(start, …)` does). */
  public fun calculateStartPadding(layoutDirection: LayoutDirection): Dp = start

  /** The padding at the end edge. */
  public fun calculateEndPadding(layoutDirection: LayoutDirection): Dp = end

  /** The padding at the left edge: the start edge in a left-to-right layout, the end edge in a right-to-left one. */
  public fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = if (layoutDirection == LayoutDirection.Ltr) start else end

  /** The padding at the right edge. */
  public fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = if (layoutDirection == LayoutDirection.Ltr) end else start

  override fun equals(other: Any?): Boolean =
    other is PaddingValues && other !is HostPaddingValues && other !is InsetsPaddingValues &&
      other.start == start && other.top == top && other.end == end && other.bottom == bottom
  override fun hashCode(): Int = listOf(start, top, end, bottom).hashCode()
}

private class PaddingValuesImpl(
  override val start: Dp,
  override val top: Dp,
  override val end: Dp,
  override val bottom: Dp,
) : PaddingValues()

@Stable public fun PaddingValues(all: Dp): PaddingValues = PaddingValuesImpl(all, all, all, all)

@Stable public fun PaddingValues(horizontal: Dp = 0.dp, vertical: Dp = 0.dp): PaddingValues = PaddingValuesImpl(horizontal, vertical, horizontal, vertical)

@Stable
public fun PaddingValues(start: Dp = 0.dp, top: Dp = 0.dp, end: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues =
  PaddingValuesImpl(start, top, end, bottom)

@OptIn(KeliverGeneratedApi::class)
public object PaddingValuesCodec : JsonCodec<PaddingValues>("dev.keliver.compose.PaddingValues") {
  override fun harmless(): PaddingValues = PaddingValuesImpl(0.dp, 0.dp, 0.dp, 0.dp)

  // A host-resolved handle is a number (the guest's handle); values are `[s,t,e,b]`; a window inset's padding is `{"ins":insets}`.
  override fun toJson(value: PaddingValues): JsonElement = when (value) {
    is HostPaddingValues -> JsonPrimitive(value.handle)
    is InsetsPaddingValues -> JsonObject(mapOf("ins" to WindowInsetsCodec.toJson(value.insets)))
    else -> JsonArray(listOf(value.start, value.top, value.end, value.bottom).map { JsonPrimitive(it.value.toCompact()) })
  }
  override fun fromJson(json: JsonElement): PaddingValues = when (json) {
    is JsonArray -> json.map { Dp(it.jsonPrimitive.float) }.let { PaddingValuesImpl(it[0], it[1], it[2], it[3]) }
    is JsonObject -> json["ins"]?.let { InsetsPaddingValues(WindowInsetsCodec.fromJson(it)) }
      ?: unknownForm("a PaddingValues form `${json.keys.firstOrNull().orEmpty().take(16)}`", PaddingValuesImpl(0.dp, 0.dp, 0.dp, 0.dp))
    else -> HostPaddingValues(json.jsonPrimitive.int)
  }
}

private const val INSETS_PADDING_READ: String =
  "Keliver: the numbers of `WindowInsets.asPaddingValues()` are the host's (and the keyboard animates them), so a guest cannot read them. " +
    "Pass the PaddingValues on (`contentPadding = …`, `Modifier.padding(…)`, `consumeWindowInsets(…)`). To add to one side " +
    "(`calculateBottomPadding() + 16.dp`), add to the insets instead: `insets.add(WindowInsets(bottom = 16.dp)).asPaddingValues()`."

/**
 * `WindowInsets.asPaddingValues()` (design §46): a padding the guest only passes on. The host resolves [insets] with Compose's own
 * `asPaddingValues()` where it applies it. Reading a number of it in the guest throws with the reason: a silent zero would draw
 * a different screen.
 */
@Stable
@KeliverGeneratedApi
public class InsetsPaddingValues(public val insets: WindowInsets) : PaddingValues() {
  override val start: Dp get() = error(INSETS_PADDING_READ)
  override val top: Dp get() = error(INSETS_PADDING_READ)
  override val end: Dp get() = error(INSETS_PADDING_READ)
  override val bottom: Dp get() = error(INSETS_PADDING_READ)

  override fun equals(other: Any?): Boolean = other is InsetsPaddingValues && other.insets == insets
  override fun hashCode(): Int = insets.hashCode()
  override fun toString(): String = "InsetsPaddingValues($insets)"
}

/**
 * A `PaddingValues` the host measures and resolves (MS4-09, U3): `Scaffold`'s `innerPadding`. The guest
 * names it with a [handle] and the host's renderer resolves the handle to the real value inside the
 * slot it was passed to, so `Modifier.padding(innerPadding)` and `contentPadding = innerPadding` take
 * effect on the host's first frame, with no prediction and no round trip.
 *
 * Its numbers are the host's, and a guest that does arithmetic on them (`innerPadding.calculateTopPadding()`)
 * gets them through the host's report: the first read makes the `Scaffold` stub ask for it ([reporter]), and
 * the host sends the padding after layout. **Until the report arrives the values are predicted as zero**, and
 * the composition that read them runs again with the real ones (one round trip, only for a guest that reads
 * them). A handle that is used where the host has no padding for it (outside the slot it came from) is
 * reported to the mismatch channel once and draws zero padding on the host; it never crashes the host.
 *
 * `@Stable`, not `@Immutable`: it holds snapshot state (the measured values), and equality is the handle.
 */
@Stable
@KeliverGeneratedApi
public class HostPaddingValues(public val handle: Int) : PaddingValues() {
  private var measured: List<Dp>? by mutableStateOf(null)

  // A value has been read (plain: the first read can be in the composition that made this object).
  private var observed: Boolean = false

  // The stub's first composition has been applied ([settle]). A state written in the snapshot that created
  // it is written in place and invalidates nobody, so [asked] is written only after that.
  private var settled: Boolean = false
  private var asked: Boolean by mutableStateOf(false)

  /**
   * Called by the `Scaffold` stub after each composition is applied. If a value was read while the stub was
   * still composing for the first time, this is where the host's report is asked for (a write that readers of
   * [reporter] see).
   */
  @KeliverGeneratedApi
  public fun settle() {
    settled = true
    if (observed) asked = true
  }

  private val report: (Float, Float, Float, Float) -> Unit = { start, top, end, bottom ->
    measured = listOf(Dp(start), Dp(top), Dp(end), Dp(bottom))
  }

  /** The event the `Scaffold` stub gives the host: null until a value has been read, so a guest that never reads one costs no message. */
  @KeliverGeneratedApi
  public fun reporter(): ((Float, Float, Float, Float) -> Unit)? = if (asked) report else null

  override val start: Dp get() = read(0)
  override val top: Dp get() = read(1)
  override val end: Dp get() = read(2)
  override val bottom: Dp get() = read(3)

  private fun read(side: Int): Dp {
    if (!observed) {
      observed = true
      if (settled) asked = true
    }
    return measured?.get(side) ?: Dp(0f)
  }

  override fun equals(other: Any?): Boolean = other is HostPaddingValues && other.handle == handle
  override fun hashCode(): Int = handle
  override fun toString(): String = "HostPaddingValues($handle)"

  public companion object {
    private var next = 1

    /** A handle no other slot of this guest has. */
    @KeliverGeneratedApi
    public fun newHandle(): Int = next++
  }
}
