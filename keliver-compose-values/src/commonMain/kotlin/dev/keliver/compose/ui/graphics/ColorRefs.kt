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
package dev.keliver.compose.ui.graphics

/**
 * The theme values a [Color] can refer to; the index is part of the guest's packing only (the wire
 * carries the name). The fixed names come first; a generated `*Defaults` colour (`Xxx.yyy` where
 * `Xxx` ends in `Defaults`) is added the first time it is referenced.
 */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object ColorRefs {
  /** The index of `LocalContentColor`; the colour scheme's roles follow it, in the order of `ColorScheme`'s constructor. */
  internal const val CONTENT_COLOR: Int = 0
  internal const val FIRST_ROLE: Int = 1

  /** Compose's `ColorScheme` roles, in its constructor's order. */
  internal val roles: List<String> = listOf(
    "primary", "onPrimary", "primaryContainer", "onPrimaryContainer", "inversePrimary",
    "secondary", "onSecondary", "secondaryContainer", "onSecondaryContainer",
    "tertiary", "onTertiary", "tertiaryContainer", "onTertiaryContainer",
    "background", "onBackground", "surface", "onSurface", "surfaceVariant", "onSurfaceVariant", "surfaceTint",
    "inverseSurface", "inverseOnSurface", "error", "onError", "errorContainer", "onErrorContainer",
    "outline", "outlineVariant", "scrim", "surfaceBright", "surfaceDim", "surfaceContainer", "surfaceContainerHigh",
    "surfaceContainerHighest", "surfaceContainerLow", "surfaceContainerLowest",
    "primaryFixed", "primaryFixedDim", "onPrimaryFixed", "onPrimaryFixedVariant",
    "secondaryFixed", "secondaryFixedDim", "onSecondaryFixed", "onSecondaryFixedVariant",
    "tertiaryFixed", "tertiaryFixedDim", "onTertiaryFixed", "onTertiaryFixedVariant",
  )

  /** The last colour scheme role's index; the `*Defaults` colours follow it. */
  internal val LAST_ROLE: Int = roles.size

  private val all: MutableList<String> = (listOf("LocalContentColor") + roles.map { "colorScheme.$it" }).toMutableList()

  public val names: List<String> get() = all

  public fun indexOf(name: String): Int {
    val i = all.indexOf(name)
    if (i >= 0) return i
    require(name.substringBefore('.').endsWith("Defaults")) { "unknown colour reference $name" }
    require(all.size < 0xFFFF) { "too many colour references" }
    all += name
    return all.size - 1
  }
}
