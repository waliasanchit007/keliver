/*
 * The Android half of the 0.5 line's theme (KeliverLine.kt's KeliverTheme): the dynamic colour scheme, which KeliverTheme asks for
 * only when its DYNAMIC_COLOR switch is on (Android 12 (API 31) and later derive it from the wallpaper; before that there is none
 * and KeliverTheme uses Material 3's light or dark scheme), and the system bars, which follow the theme in the standalone host.
 * Scaffolded by keliver-new-production-host.sh (MS4-14b); the iOS host has its own file of this name (no dynamic colour, no bars).
 */
package @@PACKAGE@@

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Whether this host owns its activity's window: the standalone host does; an `--embed` host is inside the adopter's own activity and leaves its window alone. */
private val OWNS_WINDOW: Boolean = @@OWNS_COIL_SINGLETON@@

@Composable
internal fun platformDynamicColorScheme(dark: Boolean): ColorScheme? {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
  val context = LocalContext.current
  return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}

/**
 * The system bars follow the theme (standalone host only): the window behind the status and navigation bars is the scheme's
 * [background] (the content is drawn inside the safe area, so the bars show the window), and their icons are dark on a light
 * theme and light on a dark one. Without it the bars stay light in dark mode.
 */
@Composable
internal fun PlatformSystemBars(dark: Boolean, background: Color) {
  if (!OWNS_WINDOW) return
  val view = LocalView.current
  if (view.isInEditMode) return
  SideEffect {
    val window = view.context.findActivity()?.window ?: return@SideEffect
    window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
    WindowCompat.getInsetsController(window, view).apply {
      isAppearanceLightStatusBars = !dark
      isAppearanceLightNavigationBars = !dark
    }
  }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}
