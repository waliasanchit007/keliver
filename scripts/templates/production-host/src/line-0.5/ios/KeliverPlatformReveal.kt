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
import platform.UIKit.UIAccessibilityPostNotification
import platform.UIKit.UIAccessibilityScreenChangedNotification

/** No back dispatcher on iOS: [content] is composed as it is. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PlatformRevealBack(enabled: Boolean, content: @Composable () -> Unit) = content()

/** Posts `.screenChanged` with no argument: VoiceOver moves to the first element of the new screen. */
internal fun platformScreenChanged() = UIAccessibilityPostNotification(UIAccessibilityScreenChangedNotification, null)

/** Whether this build has timing marks at all (a debug or benchmark build); in a release build a report builds no mark text. */
internal const val PLATFORM_REVEAL_MARKS: Boolean = KeliverTiming.MARKS

/** A debug or benchmark build writes the count into the host's timing log (`KeliverTiming.mark`); only called where [PLATFORM_REVEAL_MARKS]. */
internal fun platformRevealMark(name: String, kind: String, detail: String?) = KeliverTiming.mark(revealMarkName(name, kind, detail))

/**
 * The counts' one line, at the app's going to the background: the host's console (stdout; `xcrun simctl launch --console-pty`
 * and Xcode show it), `KeliverReveal: reveal: ...`, through the template's [consoleLine]. Never `NSLog` with a Kotlin string:
 * Kotlin/Native's varargs bridge crashes on it (a test over the sources holds that, IosNoNsLogTest).
 */
internal fun platformRevealLog(line: String) {
  consoleLine("KeliverReveal: $line")
}
