/*
 * The Android half of the 0.5 line's cached first frame (KeliverLine.kt; NF5 A5, docs/SHOW_BEFORE_COMPUTE.md 5.1 and I5): the frame
 * store (no-backup storage) and the device's configuration as the key's one string. The iOS host has its own file of this name.
 * Scaffolded by keliver-new-production-host.sh.
 */
@file:OptIn(KeliverFrameFoldApi::class)

package @@PACKAGE@@

import android.content.Context
import android.content.res.Configuration
import android.text.format.DateFormat
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.androidFrameStore

/** The frame store for this app (`noBackupFilesDir/keliver-frames`, excluded from backup and device transfer); null when it cannot be made. */
internal fun platformFrameStore(context: Context): FrameStore? = runCatching { androidFrameStore(context) }.getOrNull()

/**
 * The device's configuration as the key's one string (5.1): what changes how a frame lays out or what it shows. A frame for another
 * configuration is another file, never a wrong one: **the dark-mode setting is in it** (the host's theme follows it, MS4-14b), the
 * font scale, density, size, layout direction, language and the 12/24-hour setting.
 */
@Suppress("DEPRECATION")
internal fun platformFrameConfiguration(context: Context): String {
  val c = context.resources.configuration
  return "android;night=${c.uiMode and Configuration.UI_MODE_NIGHT_MASK};font=${c.fontScale};dpi=${c.densityDpi};" +
    "w=${c.screenWidthDp};h=${c.screenHeightDp};dir=${c.layoutDirection};locale=${c.locale.toLanguageTag()};" +
    "h24=${DateFormat.is24HourFormat(context)}"
}
