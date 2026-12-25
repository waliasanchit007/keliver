/*
 * The Android half of the 0.5 line's cached first frame (KeliverLine.kt; NF5 A5, docs/SHOW_BEFORE_COMPUTE.md 5.1 and I5): the frame
 * store (no-backup storage) and the device's configuration as the key's one string. The iOS host has its own file of this name.
 * Scaffolded by keliver-new-production-host.sh.
 */
@file:OptIn(KeliverFrameFoldApi::class)

package @@PACKAGE@@

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.util.Locale
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.androidFrameStore

/** The frame store for this app (`noBackupFilesDir/keliver-frames`, excluded from backup and device transfer); null when it cannot be made. */
internal fun platformFrameStore(context: Context): FrameStore? = runCatching { androidFrameStore(context) }.getOrNull()

/**
 * The device's configuration as the key's one string (5.1): what changes how a frame lays out or what it shows. A frame for another
 * configuration is another file, never a wrong one: **the dark-mode setting is in it** (the host's theme follows it, MS4-14b), the
 * font scale, density, size, layout direction, languages, the 12/24-hour setting and the animation duration scale (with these, every
 * setting that `UiConfiguration` tells a guest), the contrast level (Android 14) and bold text (Android 12).
 */
@Suppress("DEPRECATION")
internal fun platformFrameConfiguration(context: Context): String {
  val c = context.resources.configuration
  // The configuration's whole locale list (API 24+; the single `locale` before it), AND the process default: AppCompat's per-app language
  // (Android before 13) changes the activity's locales and the process default, but not the application context's configuration.
  val configured = if (Build.VERSION.SDK_INT >= 24) c.locales.toLanguageTags() else c.locale.toLanguageTag()
  val process = if (Build.VERSION.SDK_INT >= 24) LocaleList.getDefault().toLanguageTags() else Locale.getDefault().toLanguageTag()
  val contrast = if (Build.VERSION.SDK_INT >= 34) (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.contrast ?: 0f else 0f
  val bold = if (Build.VERSION.SDK_INT >= 31) c.fontWeightAdjustment else 0
  return "android;night=${c.uiMode and Configuration.UI_MODE_NIGHT_MASK};font=${c.fontScale};dpi=${c.densityDpi};" +
    "w=${c.screenWidthDp};h=${c.screenHeightDp};dir=${c.layoutDirection};locale=${frameLocaleKey(configured, process)};" +
    "h24=${DateFormat.is24HourFormat(context)};${frameAccessibilityKey(contrast, bold)};" +
    "motion=${Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)}"
}

/**
 * What a screen reader hears while a saved frame is up, and what the loading screen shows: `keliver_loading`
 * (res/values/keliver_strings.xml, in English). The app words it otherwise by editing that file, and translates it by adding
 * the name in `values-<language>`; no edit of this file.
 */
@Composable
internal fun platformLoadingLabel(): String = stringResource(R.string.keliver_loading)
