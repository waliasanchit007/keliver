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
@file:OptIn(KeliverGeneratedApi::class)
@file:Suppress("ktlint:standard:property-naming")

package dev.keliver.compose.foundation.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.keliver.compose.KeliverErrorStub
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.toCompact
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/*
 * Window insets as in Compose (design §46). A guest cannot read the window's insets as numbers and stay correct: the
 * keyboard animates them every frame, and what an ancestor consumed (`windowInsetsPadding`, `consumeWindowInsets`) is known only
 * to the host's layout tree. So a guest DESCRIBES an
 * inset (`WindowInsets.statusBars`, `WindowInsets.ime.union(WindowInsets.navigationBars)`, `WindowInsets(top = 8.dp)`)
 * and the host builds the real `androidx.compose.foundation.layout.WindowInsets` from the description, in its own
 * composition: consumption and the keyboard's animation are Compose's, and no message crosses per frame. A `Scaffold`
 * does NOT consume the insets it turns into padding, as in Compose: add `consumeWindowInsets(innerPadding)`.
 */

/** The guest mirror of `androidx.compose.foundation.layout.WindowInsets`: a description the host resolves. Wire: see [WindowInsetsCodec]. */
@Stable
@Serializable(with = WindowInsetsCodec::class)
public abstract class WindowInsets internal constructor() {
  /** What this inset says, for the host to resolve. */
  @KeliverGeneratedApi
  public abstract val spec: InsetsSpec

  /** Compose's `WindowInsets.getLeft(density, layoutDirection)`: the host's number, which a guest cannot read. */
  @Deprecated(READS_AS_NUMBER, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public fun getLeft(density: Any?, layoutDirection: Any?): Nothing = throw UnsupportedOperationException()

  /** Compose's `WindowInsets.getRight(density, layoutDirection)`. */
  @Deprecated(READS_AS_NUMBER, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public fun getRight(density: Any?, layoutDirection: Any?): Nothing = throw UnsupportedOperationException()

  /** Compose's `WindowInsets.getTop(density)`. */
  @Deprecated(READS_AS_NUMBER, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public fun getTop(density: Any?): Nothing = throw UnsupportedOperationException()

  /** Compose's `WindowInsets.getBottom(density)`. */
  @Deprecated(READS_AS_NUMBER, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public fun getBottom(density: Any?): Nothing = throw UnsupportedOperationException()

  override fun equals(other: Any?): Boolean = other is WindowInsets && other.spec == spec
  override fun hashCode(): Int = spec.hashCode()
  override fun toString(): String = "WindowInsets($spec)"

  /** Compose's `WindowInsets.Companion`: the named insets are extension properties of it (`WindowInsets.statusBars`). */
  public companion object
}

internal const val READS_AS_NUMBER: String =
  "Keliver: a window inset is the host's, and it animates (the keyboard changes it every frame) and depends on what the " +
    "layout above consumed, so a guest cannot read it as a number and stay correct. Describe it instead: pass the " +
    "WindowInsets itself to windowInsetsPadding, windowInsetsTopHeight and the like, or to contentWindowInsets / windowInsets " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §46)."

/** What a [WindowInsets] says: the one tree the codec writes and the host resolves. */
@KeliverGeneratedApi
public sealed class InsetsSpec {
  /** One of the window's own insets, by Compose's property name (`statusBars`, `ime`, …). */
  public data class Named(val name: String) : InsetsSpec()

  /** `WindowInsets(left, top, right, bottom)` in pixels, or in dp when [dp]. */
  public data class Fixed(val left: Float, val top: Float, val right: Float, val bottom: Float, val dp: Boolean) : InsetsSpec()

  /** `insets.only(sides)`, [sides] the [WindowInsetsSides] bits. */
  public data class Only(val insets: InsetsSpec, val sides: Int) : InsetsSpec()

  /** `a.union(b)`: the larger of the two on each side. */
  public data class Union(val a: InsetsSpec, val b: InsetsSpec) : InsetsSpec()

  /** `a.add(b)`: the sum on each side. */
  public data class Add(val a: InsetsSpec, val b: InsetsSpec) : InsetsSpec()

  /** `a.exclude(b)`: `a` less what `b` already covers. */
  public data class Exclude(val a: InsetsSpec, val b: InsetsSpec) : InsetsSpec()
}

private class DescribedInsets(override val spec: InsetsSpec) : WindowInsets()

/**
 * The value a widget's `windowInsets` / `contentWindowInsets` parameter has when the screen leaves it out: the host's own default
 * (`ScaffoldDefaults.contentWindowInsets`, `TopAppBarDefaults.windowInsets`, …). Never sent: the stub sends null for it.
 */
@KeliverGeneratedApi
public object HostDefaultWindowInsets : WindowInsets() {
  override val spec: InsetsSpec get() = InsetsSpec.Named("default")
  override fun equals(other: Any?): Boolean = other === this
  override fun hashCode(): Int = 0
  override fun toString(): String = "WindowInsets(the host's default)"
}

/** The default of a sheet's `contentWindowInsets` lambda: it answers [HostDefaultWindowInsets], and the stub sends null for it. */
@KeliverGeneratedApi
@Suppress("ktlint")
public val HostDefaultWindowInsetsLambda: @Composable () -> WindowInsets = { HostDefaultWindowInsets }

/** The guest mirror of `WindowInsetsSides`: which edges of an inset `only` keeps. Bits as Compose's. */
@Stable
@JvmInline
public value class WindowInsetsSides internal constructor(internal val value: Int) {
  /** Compose's `plus`: both sets of edges. */
  public operator fun plus(sides: WindowInsetsSides): WindowInsetsSides = WindowInsetsSides(value or sides.value)

  override fun toString(): String = "WindowInsetsSides($value)"

  public companion object {
    private const val AllowLeftInLtr = 1
    private const val AllowRightInLtr = 2
    private const val AllowLeftInRtl = 4
    private const val AllowRightInRtl = 8
    private const val AllowTop = 16
    private const val AllowBottom = 32

    public val Start: WindowInsetsSides = WindowInsetsSides(AllowLeftInLtr or AllowRightInRtl)
    public val End: WindowInsetsSides = WindowInsetsSides(AllowRightInLtr or AllowLeftInRtl)
    public val Top: WindowInsetsSides = WindowInsetsSides(AllowTop)
    public val Bottom: WindowInsetsSides = WindowInsetsSides(AllowBottom)
    public val Left: WindowInsetsSides = WindowInsetsSides(AllowLeftInLtr or AllowLeftInRtl)
    public val Right: WindowInsetsSides = WindowInsetsSides(AllowRightInLtr or AllowRightInRtl)
    public val Horizontal: WindowInsetsSides = WindowInsetsSides(Left.value or Right.value)
    public val Vertical: WindowInsetsSides = WindowInsetsSides(AllowTop or AllowBottom)
  }
}

/** A `*Defaults` inset by name (`TopAppBarDefaults.windowInsets`): the host reads Compose's own member, so `.only(…)` and `.exclude(…)` work. */
@KeliverGeneratedApi
public fun hostDefaultsInsets(member: String): WindowInsets = DescribedInsets(InsetsSpec.Named(member))

// ---- the window's own insets: composable properties of the companion, as in Compose ----

private fun named(name: String): WindowInsets = DescribedInsets(InsetsSpec.Named(name))

/** The status bar's insets. */
public val WindowInsets.Companion.statusBars: WindowInsets @Composable get() = named("statusBars")

/** The navigation bar's insets. */
public val WindowInsets.Companion.navigationBars: WindowInsets @Composable get() = named("navigationBars")

/** The caption bar's insets. */
public val WindowInsets.Companion.captionBar: WindowInsets @Composable get() = named("captionBar")

/** The status, navigation and caption bars together. */
public val WindowInsets.Companion.systemBars: WindowInsets @Composable get() = named("systemBars")

/** The keyboard's insets, animated by the host. */
public val WindowInsets.Companion.ime: WindowInsets @Composable get() = named("ime")

/** Where a tap is handled by the system, not the app (the navigation bar's tappable part). */
public val WindowInsets.Companion.tappableElement: WindowInsets @Composable get() = named("tappableElement")

/** The system gestures' insets. */
public val WindowInsets.Companion.systemGestures: WindowInsets @Composable get() = named("systemGestures")

/** The mandatory system gestures' insets. */
public val WindowInsets.Companion.mandatorySystemGestures: WindowInsets @Composable get() = named("mandatorySystemGestures")

/** The system gestures' insets, kept clear of by content that cannot use gestures. */
public val WindowInsets.Companion.safeGestures: WindowInsets @Composable get() = named("safeGestures")

/** The display cutout's insets. */
public val WindowInsets.Companion.displayCutout: WindowInsets @Composable get() = named("displayCutout")

/** The waterfall edges' insets. */
public val WindowInsets.Companion.waterfall: WindowInsets @Composable get() = named("waterfall")

/** Where content might be drawn over by the system or the keyboard: system bars, display cutout and keyboard. */
public val WindowInsets.Companion.safeDrawing: WindowInsets @Composable get() = named("safeDrawing")

/** Where content can be touched without a gesture clash: [safeGestures]. */
public val WindowInsets.Companion.safeContent: WindowInsets @Composable get() = named("safeContent")

// ---- constructors and combinators ----

/** Insets of fixed pixel sizes (Compose's `WindowInsets(left, top, right, bottom)`). */
@Stable
public fun WindowInsets(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0): WindowInsets =
  DescribedInsets(InsetsSpec.Fixed(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), dp = false))

/** Insets of fixed dp sizes. */
@Stable
public fun WindowInsets(left: Dp = Dp(0f), top: Dp = Dp(0f), right: Dp = Dp(0f), bottom: Dp = Dp(0f)): WindowInsets =
  DescribedInsets(InsetsSpec.Fixed(left.value, top.value, right.value, bottom.value, dp = true))

/** Compose's `WindowInsets.add`: the sum of the two on each side. */
@Stable
public fun WindowInsets.add(insets: WindowInsets): WindowInsets = DescribedInsets(InsetsSpec.Add(spec, insets.spec))

/** Compose's `WindowInsets.exclude`: this less what [insets] already covers. */
@Stable
public fun WindowInsets.exclude(insets: WindowInsets): WindowInsets = DescribedInsets(InsetsSpec.Exclude(spec, insets.spec))

/** Compose's `WindowInsets.union`: the larger of the two on each side. */
@Stable
public infix fun WindowInsets.union(insets: WindowInsets): WindowInsets = DescribedInsets(InsetsSpec.Union(spec, insets.spec))

/** Compose's `WindowInsets.only`: only [sides] of this. */
@Stable
public infix fun WindowInsets.only(sides: WindowInsetsSides): WindowInsets = DescribedInsets(InsetsSpec.Only(spec, sides.value))

/**
 * Compose's `WindowInsets.asPaddingValues()`: a padding the host resolves, for `contentPadding = …` and `Modifier.padding(…)`. It
 * ignores consumption, as Compose's does, so under a root that already pads (the 0.5 hosts' `padRoot` switch) it pads again. Its
 * numbers cannot be read in a guest (reading one throws with the reason).
 */
@Composable
public fun WindowInsets.asPaddingValues(): PaddingValues = InsetsPaddingValues(this)

/** Compose's `WindowInsets.asPaddingValues(density)`. */
@Deprecated(READS_AS_NUMBER, level = DeprecationLevel.ERROR)
@KeliverErrorStub
public fun WindowInsets.asPaddingValues(density: Any?): Nothing = throw UnsupportedOperationException()

/**
 * The wire: a name (`"ime"`, or a `*Defaults` member such as `"TopAppBarDefaults.windowInsets"`), `[l,t,r,b]` (pixels),
 * `{"dp":[l,t,r,b]}`, `{"only":[x,bits]}`, `{"union":[a,b]}`, `{"add":[a,b]}`, `{"exclude":[a,b]}`; a `PaddingValues` of an inset
 * is `{"ins":<this>}`. A new name or form is a new version (a host that does not know it draws zero insets and says so).
 *
 * @form window-insets v1
 */
@KeliverGeneratedApi
public object WindowInsetsCodec : JsonCodec<WindowInsets>("dev.keliver.compose.WindowInsets") {
  /** Zero insets (a form [read] cannot read is already a name no host knows). */
  override fun harmless(): WindowInsets = DescribedInsets(InsetsSpec.Named("?"))

  override fun toJson(value: WindowInsets): JsonElement = write(value.spec)

  override fun fromJson(json: JsonElement): WindowInsets {
    // The editor's marker for an argument kept as source code (never on a guest's wire): unreadable, so the canvas says so.
    require(!(json is JsonObject && "code" in json)) { "Keliver: a WindowInsets kept as code" }
    return DescribedInsets(read(json))
  }

  private fun write(spec: InsetsSpec): JsonElement = when (spec) {
    is InsetsSpec.Named -> JsonPrimitive(spec.name)
    is InsetsSpec.Fixed -> {
      val a = JsonArray(listOf(spec.left, spec.top, spec.right, spec.bottom).map { JsonPrimitive(it.toCompact()) })
      if (spec.dp) JsonObject(mapOf("dp" to a)) else a
    }
    is InsetsSpec.Only -> JsonObject(mapOf("only" to JsonArray(listOf(write(spec.insets), JsonPrimitive(spec.sides)))))
    is InsetsSpec.Union -> JsonObject(mapOf("union" to JsonArray(listOf(write(spec.a), write(spec.b)))))
    is InsetsSpec.Add -> JsonObject(mapOf("add" to JsonArray(listOf(write(spec.a), write(spec.b)))))
    is InsetsSpec.Exclude -> JsonObject(mapOf("exclude" to JsonArray(listOf(write(spec.a), write(spec.b)))))
  }

  /** A form this side cannot read is a [InsetsSpec.Named] with a name no host knows (`?…`): reported once, zero, never thrown. */
  private fun read(json: JsonElement): InsetsSpec = try {
    readKnown(json)
  } catch (e: IllegalArgumentException) {
    unread(json)
  } catch (e: IndexOutOfBoundsException) {
    unread(json)
  } catch (e: NoSuchElementException) {
    unread(json)
  }

  private fun unread(json: JsonElement): InsetsSpec = InsetsSpec.Named("?" + ((json as? JsonObject)?.keys?.firstOrNull() ?: "").take(16))

  /** A fixed inset that is not finite (a NaN dp is rounded while the host lays out) throws [IllegalArgumentException]: [read]'s unread form. */
  @OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
  private fun inset(json: JsonElement): Float = dev.keliver.compose.wire.WireNumbers.finiteFloat(json, "a fixed inset")

  private fun readKnown(json: JsonElement): InsetsSpec = when (json) {
    is JsonArray -> json.map(::inset).let { InsetsSpec.Fixed(it[0], it[1], it[2], it[3], dp = false) }
    is JsonObject -> {
      val (key, value) = json.entries.single()
      val parts = value.jsonArray
      when (key) {
        "dp" -> parts.map(::inset).let { InsetsSpec.Fixed(it[0], it[1], it[2], it[3], dp = true) }
        "only" -> InsetsSpec.Only(read(parts[0]), parts[1].jsonPrimitive.int)
        "union" -> InsetsSpec.Union(read(parts[0]), read(parts[1]))
        "add" -> InsetsSpec.Add(read(parts[0]), read(parts[1]))
        "exclude" -> InsetsSpec.Exclude(read(parts[0]), read(parts[1]))
        else -> InsetsSpec.Named("?" + key.take(16))
      }
    }
    else -> InsetsSpec.Named(json.jsonPrimitive.content)
  }
}
