/*
 * The Android half of the 0.5 line's theme (KeliverLine.kt's KeliverTheme): the dynamic colour scheme, which KeliverTheme asks for
 * only when its DYNAMIC_COLOR switch is on. Android 12 (API 31) and later derive it from the wallpaper; before that there is none
 * and KeliverTheme uses Material 3's light or dark scheme. Scaffolded by keliver-new-production-host.sh (MS4-14b); the iOS host has
 * its own file of this name (answering null: no dynamic colour on iOS).
 */
package @@PACKAGE@@

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun platformDynamicColorScheme(dark: Boolean): ColorScheme? {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
  val context = LocalContext.current
  return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}
