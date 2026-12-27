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

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeGestures
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.waterfall
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.foundation.layout.InsetsSpec
import dev.keliver.compose.foundation.layout.WindowInsets as K_WindowInsets

/**
 * A guest's window inset, resolved by THIS host's own Compose (design §46). The window's insets are Compose's own properties, read in
 * the composition that applies the modifier or renders the widget, so what Compose does with them is what happens: the keyboard's
 * animation runs on the host with no message per frame, and `windowInsetsPadding` or `consumeWindowInsets` above consumes what it
 * covers for the content below it (a `Scaffold`'s padding does not, as in Compose).
 */
@Composable
@RedwoodCodegenApi
public fun K_WindowInsets.toCompose(): WindowInsets = resolveInsets(spec).let { if (spec.isTheSystems()) it else LimitedInsets(it) }

/** Whether [this] is made of the system's insets alone, none added to another: those are Compose's own object, always. */
private fun InsetsSpec.isTheSystems(): Boolean = when (this) {
  is InsetsSpec.Named -> true
  is InsetsSpec.Fixed, is InsetsSpec.Add -> false
  is InsetsSpec.Only -> insets.isTheSystems()
  is InsetsSpec.Union -> a.isTheSystems() && b.isTheSystems()
  is InsetsSpec.Exclude -> a.isTheSystems() && b.isTheSystems()
}

/** The most pixels `Constraints` holds of one axis whatever the other has: more than any screen's. */
private const val MAX_INSET = 0x1FFE

/**
 * Insets a guest gave numbers for, or added up: each side of the result within what any layout can hold, read as late as Compose reads
 * the insets themselves. Compose throws while it lays out on a larger one, and on one below zero wherever it does not take it for zero.
 */
private class LimitedInsets(private val insets: WindowInsets) : WindowInsets {
  override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int = insets.getLeft(density, layoutDirection).limited()

  override fun getTop(density: Density): Int = insets.getTop(density).limited()

  override fun getRight(density: Density, layoutDirection: LayoutDirection): Int = insets.getRight(density, layoutDirection).limited()

  override fun getBottom(density: Density): Int = insets.getBottom(density).limited()

  private fun Int.limited(): Int {
    val kept = coerceIn(0, MAX_INSET)
    if (kept != this) reportMismatchOnce("a window inset below zero or of more than $MAX_INSET pixels is limited to that")
    return kept
  }

  override fun equals(other: Any?): Boolean = other is LimitedInsets && insets == other.insets

  override fun hashCode(): Int = insets.hashCode()

  override fun toString(): String = insets.toString()
}

/** A sheet's `contentWindowInsets`: the lambda Compose evaluates where it needs the insets, resolving the guest's description. */
@RedwoodCodegenApi
public fun K_WindowInsets.toInsetsLambda(): @Composable () -> WindowInsets = { toCompose() }

/** Types Compose's own default lambda (`{ BottomSheetDefaults.windowInsets }`) as the composable one [toInsetsLambda] returns. */
@RedwoodCodegenApi
public fun insetsDefault(default: @Composable () -> WindowInsets): @Composable () -> WindowInsets = default

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun resolveInsets(spec: InsetsSpec): WindowInsets = when (spec) {
  is InsetsSpec.Named -> when (spec.name) {
    "statusBars" -> WindowInsets.statusBars
    "navigationBars" -> WindowInsets.navigationBars
    "captionBar" -> WindowInsets.captionBar
    "systemBars" -> WindowInsets.systemBars
    "ime" -> WindowInsets.ime
    "tappableElement" -> WindowInsets.tappableElement
    "systemGestures" -> WindowInsets.systemGestures
    "mandatorySystemGestures" -> WindowInsets.mandatorySystemGestures
    "safeGestures" -> WindowInsets.safeGestures
    "displayCutout" -> WindowInsets.displayCutout
    "waterfall" -> WindowInsets.waterfall
    "safeDrawing" -> WindowInsets.safeDrawing
    "safeContent" -> WindowInsets.safeContent
    // A `*Defaults` member a screen names (`TopAppBarDefaults.windowInsets`): Compose's own, so `.only(…)` and `.exclude(…)` work.
    "ScaffoldDefaults.contentWindowInsets" -> ScaffoldDefaults.contentWindowInsets
    "TopAppBarDefaults.windowInsets" -> TopAppBarDefaults.windowInsets
    "BottomAppBarDefaults.windowInsets" -> BottomAppBarDefaults.windowInsets
    "NavigationBarDefaults.windowInsets" -> NavigationBarDefaults.windowInsets
    "NavigationRailDefaults.windowInsets" -> NavigationRailDefaults.windowInsets
    "WideNavigationRailDefaults.windowInsets" -> WideNavigationRailDefaults.windowInsets
    "DrawerDefaults.windowInsets" -> DrawerDefaults.windowInsets
    "BottomSheetDefaults.windowInsets" -> BottomSheetDefaults.windowInsets
    "SearchBarDefaults.windowInsets" -> SearchBarDefaults.windowInsets
    // Never thrown: no lock level sees a name inside a value, and a released host cannot be patched.
    else -> {
      reportMismatchOnce("window inset `${dev.keliver.compose.wire.wireName(spec.name)}` is not known to this host (a newer guest's); zero insets instead")
      WindowInsets(0, 0, 0, 0)
    }
  }
  is InsetsSpec.Fixed ->
    if (spec.dp) {
      WindowInsets(spec.left.dp, spec.top.dp, spec.right.dp, spec.bottom.dp)
    } else {
      WindowInsets(spec.left.toInt(), spec.top.toInt(), spec.right.toInt(), spec.bottom.toInt())
    }
  is InsetsSpec.Only -> resolveInsets(spec.insets).let { base -> sidesOf(spec.sides)?.let { base.only(it) } ?: WindowInsets(0, 0, 0, 0) }
  is InsetsSpec.Union -> resolveInsets(spec.a).union(resolveInsets(spec.b))
  is InsetsSpec.Add -> resolveInsets(spec.a).add(resolveInsets(spec.b))
  is InsetsSpec.Exclude -> resolveInsets(spec.a).exclude(resolveInsets(spec.b))
}

/**
 * The guest's [dev.keliver.compose.foundation.layout.WindowInsetsSides] bits as Compose's own constants (its constructor is
 * internal): each constant whose bits are all set, added together. The guest builds sides only from the constants and `plus`, so the
 * union of the ones included is the value.
 */
private fun sidesOf(bits: Int): WindowInsetsSides? {
  var result: WindowInsetsSides? = null
  for ((mask, sides) in SIDES) {
    if (bits and mask == mask) result = result?.plus(sides) ?: sides
  }
  return result
}

private val SIDES: List<Pair<Int, WindowInsetsSides>> = listOf(
  5 to WindowInsetsSides.Left,
  10 to WindowInsetsSides.Right,
  9 to WindowInsetsSides.Start,
  6 to WindowInsetsSides.End,
  16 to WindowInsetsSides.Top,
  32 to WindowInsetsSides.Bottom,
)
