/*
 * The iOS half of the 0.5 line's cached first frame (KeliverLine.kt; NF5 A5, docs/SHOW_BEFORE_COMPUTE.md 5.1 and I5): the frame store
 * (Library/Caches, excluded from backup) and the device's configuration as the key's one string. Its configuration is the one the A6
 * iOS sample measured with (A6CachedFrameIos.configurationOf), which CI compiles. The Android host has its own file of this name.
 * Scaffolded by keliver-new-ios-host.sh. Only CI compiles it (there is no local Gradle module for the shared host files on iOS).
 */
@file:OptIn(KeliverFrameFoldApi::class, ExperimentalForeignApi::class)

package @@PACKAGE@@

import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.iosFrameStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.localTimeZone
import platform.Foundation.localeIdentifier
import platform.Foundation.preferredLanguages
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIApplication
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceStyle

/** The frame store for this app (`Library/Caches/keliver-frames`, excluded from backup); null when it cannot be made. */
internal fun platformFrameStore(): FrameStore? = runCatching { iosFrameStore() }.getOrNull()

/**
 * The device's configuration as the key's one string (5.1): the screen in points, its scale, the text size, locale and languages, the
 * layout direction, the 12/24-hour setting, Reduce Motion, **the appearance (dark mode: the host's theme follows it, MS4-14b)** and the
 * time zone. A frame for another configuration is another file, never a wrong one.
 */
internal fun platformFrameConfiguration(): String {
  val screen = UIScreen.mainScreen
  val (w, h) = screen.bounds.useContents { size.width to size.height }
  val dark = screen.traitCollection.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark
  return listOf(
    "w" to w.toInt().toString(),
    "h" to h.toInt().toString(),
    "scale" to screen.scale.toString(),
    "text" to UIApplication.sharedApplication.preferredContentSizeCategory.toString(),
    "locale" to NSLocale.currentLocale.localeIdentifier,
    "languages" to NSLocale.preferredLanguages.joinToString(","),
    "dir" to UIApplication.sharedApplication.userInterfaceLayoutDirection.toString(),
    // The locale's own hour format; an "a" in it is the AM/PM mark.
    "hour" to NSDateFormatter.dateFormatFromTemplate("j", 0uL, NSLocale.currentLocale).toString(),
    "reduceMotion" to UIAccessibilityIsReduceMotionEnabled().toString(),
    "night" to if (dark) "yes" else "no",
    "timeZone" to NSTimeZone.localTimeZone.name,
  ).joinToString(";") { (k, v) -> "$k=$v" }
}
