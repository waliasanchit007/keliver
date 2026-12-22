/*
 * The iOS half of the 0.5 line's reveal (KeliverReveal.kt's KeliverRevealHost; NF5 B4f, docs/nf5-b4/DESIGN.md 4e and 4f): iOS has
 * no system back button for the guest to hold, so the container gets no back dispatcher here (`LocalHostBackDispatcher` stays
 * null) and the reveal's back is the shell's own back button (`KeliverNavBackButton`) and VoiceOver's escape gesture (the
 * container's one node answers `dismiss`). When a reveal goes live, VoiceOver is told the screen changed, once the bound screen
 * has been DRAWN (the container's `ProvideRevealReports` calls this in the frame after): sooner, it may read the old tree.
 * Scaffolded by keliver-new-ios-host.sh; the Android host has its own file of this name.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable
import platform.Foundation.NSLog
import platform.UIKit.UIAccessibilityPostNotification
import platform.UIKit.UIAccessibilityScreenChangedNotification

/** No back dispatcher on iOS: [content] is composed as it is. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PlatformRevealBack(enabled: Boolean, content: @Composable () -> Unit) = content()

/** Posts `.screenChanged` with no argument: VoiceOver moves to the first element of the new screen. */
internal fun platformScreenChanged() = UIAccessibilityPostNotification(UIAccessibilityScreenChangedNotification, null)

/** A debug or benchmark build writes the count's line into the host's timing log (`KeliverTiming.mark`); a release build writes nothing (the call is empty there). */
internal fun platformRevealMark(line: String) = KeliverTiming.mark(line)

/** The counts' one line, at the app's going to the background: the system log, `KeliverReveal: reveal: ...` (a device row reads it). */
internal fun platformRevealLog(line: String) {
  NSLog("KeliverReveal: %s", line)
}
