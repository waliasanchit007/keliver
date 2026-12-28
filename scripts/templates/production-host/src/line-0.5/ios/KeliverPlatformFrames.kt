/*
 * The iOS half of the 0.5 line's cached first frame (KeliverLine.kt; NF5 A5, docs/SHOW_BEFORE_COMPUTE.md 5.1 and I5): the frame store
 * (Library/Caches, excluded from backup) and the device's configuration as the key's one string. The Android host has its own file of this
 * name. Scaffolded by keliver-new-ios-host.sh; scripts/keliver-ios-template-compile.sh compiles it.
 */
@file:OptIn(KeliverFrameFoldApi::class, ExperimentalForeignApi::class)

package @@PACKAGE@@

import androidx.compose.runtime.Composable
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.iosFrameStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSBundle
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUserDomainMask
import platform.Foundation.currentLocale
import platform.Foundation.localTimeZone
import platform.Foundation.localeIdentifier
import platform.Foundation.preferredLanguages
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIApplication
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceLayoutDirection
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIWindow

/**
 * What VoiceOver says while a saved frame is up: `keliver_loading` in the app's own `Localizable.strings` (or string catalogue), and
 * "Loading…" where the app has none.
 */
@Composable
internal fun platformLoadingLabel(): String = NSBundle.mainBundle.localizedStringForKey("keliver_loading", "Loading…", null)

/** The frame store for this app (`Library/Caches/keliver-frames`, excluded from backup); null when it cannot be made. */
internal fun platformFrameStore(): FrameStore? = runCatching { iosFrameStore().also { protectFrames() } }.getOrNull()

/** The class of [protectFiles] for the saved frames, the ones already there too. */
private fun protectFrames() {
  val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
  protectFiles("$caches/keliver-frames")
}

/** The class of [protectFiles] for the folder of the guests' images, made first if need be: what is saved in it later takes its class. */
internal fun protectGuestImages(folder: String) {
  NSFileManager.defaultManager.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)
  protectFiles(folder)
}

/**
 * The device's configuration as the key's one string (5.1): the screen in points, its scale, the text size, layout direction, locale and
 * languages, Reduce Motion, **the appearance (dark mode: the host's theme follows it, MS4-14b)**, how the hour is written (the
 * 12/24-hour setting) and the time zone. A frame for another configuration is another file, never a wrong one. Main thread, once a
 * screen is up.
 */
internal fun platformFrameConfiguration(): String {
  val screen = UIScreen.mainScreen
  val app = UIApplication.sharedApplication
  val (w, h) = screen.bounds.useContents { size.width to size.height }
  // The window's, which an app may force (overrideUserInterfaceStyle, SwiftUI's preferredColorScheme): what the host's theme follows. The
  // screen's is the phone's own setting, and stands in only before there is a window.
  val window = app.keyWindow ?: app.windows.firstOrNull() as? UIWindow
  val style = (window?.rootViewController?.traitCollection ?: window?.traitCollection ?: screen.traitCollection).userInterfaceStyle
  val rightToLeft = app.userInterfaceLayoutDirection == UIUserInterfaceLayoutDirection.UIUserInterfaceLayoutDirectionRightToLeft
  return listOf(
    "w" to w.toInt().toString(),
    "h" to h.toInt().toString(),
    "scale" to screen.scale.toString(),
    "text" to app.preferredContentSizeCategory.toString(),
    "dir" to if (rightToLeft) "rtl" else "ltr",
    "locale" to NSLocale.currentLocale.localeIdentifier,
    "languages" to NSLocale.preferredLanguages.joinToString(","),
    "reduceMotion" to UIAccessibilityIsReduceMotionEnabled().toString(),
    "night" to if (style == UIUserInterfaceStyle.UIUserInterfaceStyleDark) "yes" else "no",
    // The pattern the phone writes an hour with: "HH", or "h a" on a 12-hour phone, whatever the locale's own habit.
    "hour" to NSDateFormatter.dateFormatFromTemplate("j", options = 0u, locale = NSLocale.currentLocale).orEmpty(),
    "timeZone" to NSTimeZone.localTimeZone.name,
  ).joinToString(";") { (k, v) -> "$k=$v" }
}
