/*
 * The Android half of the 0.5 line's theme (KeliverLine.kt's KeliverTheme and KeliverPage): the dynamic colour scheme, which the theme
 * asks for only when its DYNAMIC_COLOR switch is on (Android 12 (API 31) and later derive it from the wallpaper; before that there is
 * none and the theme uses Material 3's light or dark scheme), and the system bars: their icons in both hosts, and the window behind them
 * in the standalone one. Scaffolded by keliver-new-production-host.sh (MS4-14b); the iOS host has its own file of this name.
 */
package @@PACKAGE@@

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Window
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Whether this host owns its activity's window: the standalone host does; an `--embed` host is inside the adopter's own activity. */
private val OWNS_WINDOW: Boolean = @@OWNS_COIL_SINGLETON@@

@Composable
internal fun platformDynamicColorScheme(dark: Boolean): ColorScheme? {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
  val context = LocalContext.current
  return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}

/** Android's `isAppearanceLight…Bars` is true for dark icons: the bar is light. */
private val statusBarIcons = BarIconsLoan<Window>(
  isDark = { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars },
  setDark = { window, dark -> WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = dark },
)
private val navigationBarIcons = BarIconsLoan<Window>(
  isDark = { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightNavigationBars },
  setDark = { window, dark -> WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = dark },
)

/**
 * Whether a page lies under each bar. The standalone host's always does, from its first frame: the bars show its window. An embedded one is
 * asked where it is (null: not laid out yet, so nowhere): it has a say in a bar's icons where it lies under most of that bar, and none in
 * a window of its own (a dialog).
 */
@Composable
internal fun platformBarsUnder(): (Rect?) -> BarsUnder {
  val view = LocalView.current
  // Read so that the answer is made again when the bars change (a rotation, another navigation mode) and the page does not move.
  val density = LocalDensity.current
  val top = WindowInsets.systemBars.getTop(density)
  val bottom = WindowInsets.systemBars.getBottom(density)
  return remember(view, top, bottom) {
    { page ->
      if (OWNS_WINDOW) {
        BarsUnder(status = true, navigation = true)
      } else {
        val root = view.rootView
        val insets = ViewCompat.getRootWindowInsets(view)
        if (page == null || insets == null || root !== view.context.findActivity()?.window?.decorView) {
          BarsUnder(status = false, navigation = false)
        } else {
          barsUnder(
            page, root.width, root.height,
            statusTop = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top,
            navigation = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).let { Rect(it.left.toFloat(), 0f, it.right.toFloat(), it.bottom.toFloat()) },
          )
        }
      }
    }
  }
}

/** The bars' icons as KeliverPage wants them (null: not ours to say) and, in the standalone host, the window behind them. */
@Composable
internal fun PlatformSystemBars(darkStatusIcons: Boolean?, darkNavigationIcons: Boolean?, background: Color) {
  val view = LocalView.current
  if (view.isInEditMode) return
  val window = remember(view) { view.context.findActivity()?.window } ?: return
  val screen = remember { Any() }
  SideEffect {
    // The content may be drawn inside the safe area (keliver.padRoot), so the bars then show the window.
    if (OWNS_WINDOW) window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
    statusBarIcons.say(window, screen, darkStatusIcons)
    navigationBarIcons.say(window, screen, darkNavigationIcons)
  }
  DisposableEffect(window) {
    onDispose {
      statusBarIcons.say(window, screen, null)
      navigationBarIcons.say(window, screen, null)
    }
  }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
