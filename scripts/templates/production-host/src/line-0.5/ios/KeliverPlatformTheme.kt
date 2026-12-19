/*
 * The iOS half of the 0.5 line's theme (KeliverLine.kt's KeliverTheme): iOS has no dynamic colour, so this answers null and
 * KeliverTheme uses Material 3's light or dark scheme by the system's appearance. Scaffolded by keliver-new-ios-host.sh
 * (MS4-14b); the Android host has its own file of this name.
 */
package @@PACKAGE@@

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun platformDynamicColorScheme(dark: Boolean): ColorScheme? = null
