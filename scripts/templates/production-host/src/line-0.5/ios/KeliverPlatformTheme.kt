/*
 * The iOS half of the 0.5 line's theme (KeliverLine.kt's KeliverTheme and KeliverPage): iOS has no dynamic colour, so this answers null
 * and the theme uses Material 3's light or dark scheme; and the status bar's icons go to the screen's own view controller
 * (KeliverSystemBars.kt). iOS draws no icons in its navigation bar. Nothing here names UIKit, so Keliver's own tests compile it on the
 * JVM. Scaffolded by keliver-new-ios-host.sh (MS4-14b); the Android host has its own file of this name.
 */
package @@PACKAGE@@

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color

/** The system bars as one Keliver screen sees them. */
internal interface PlatformBars {
  /** Whether [page], in the window, lies under each bar; null: it is not laid out yet. */
  fun under(page: Rect?): BarsUnder

  /** Null: this screen has no say. */
  fun icons(darkStatusIcons: Boolean?, darkNavigationIcons: Boolean?)
}

/** Null where nothing shows a Keliver screen (a test): then no bar is anybody's. */
internal val LocalPlatformBars = staticCompositionLocalOf<PlatformBars?> { null }

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun platformDynamicColorScheme(dark: Boolean): ColorScheme? = null

private val NO_BARS: (Rect?) -> BarsUnder = { BarsUnder(status = false, navigation = false) }

@Composable
internal fun platformBarsUnder(): (Rect?) -> BarsUnder {
  val bars = LocalPlatformBars.current ?: return NO_BARS
  return bars::under
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun PlatformSystemBars(darkStatusIcons: Boolean?, darkNavigationIcons: Boolean?, background: Color) {
  val bars = LocalPlatformBars.current ?: return
  isSystemInDarkTheme() // read, so that the bars are told again when it changes: what the phone gives by itself changes with it
  SideEffect { bars.icons(darkStatusIcons, darkNavigationIcons) }
  DisposableEffect(bars) { onDispose { bars.icons(null, null) } }
}
