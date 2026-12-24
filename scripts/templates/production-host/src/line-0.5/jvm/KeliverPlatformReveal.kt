/*
 * The JVM tests' stand-in for the platform half of the reveal (KeliverReveal.kt's KeliverRevealHost): the Android file needs the
 * Android SDK and the iOS file UIKit, neither of which compiles on the desktop JVM where Keliver's own tests build the 0.5 line's
 * KeliverLine.kt. It gives the container no back dispatcher, posts nothing and writes no timing mark. NOT scaffolded into a host:
 * the scaffolders copy only line-0.5/android and line-0.5/ios.
 */
package @@PACKAGE@@

import androidx.compose.runtime.Composable

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PlatformRevealBack(enabled: Boolean, content: @Composable () -> Unit) = content()

/** The app's lifecycle is the only background signal here (as on Android): nothing is watched. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PlatformAppBackground(onBackground: () -> Unit, onForeground: () -> Unit = {}) = Unit

/** How often a screen reader was told the screen changed: the tests count it (a real host posts UIKit's notification). */
internal var screenChangedPosts: Int = 0

internal fun platformScreenChanged() {
  screenChangedPosts++
}

/** Android's half: the pane title of content that replaced another at an update swap. */
internal const val SWAP_PANE_TITLE = "The app"

/** How often the title was looked up: a screen that replaced nothing needs none. */
internal var swapPaneTitleReads: Int = 0

@Composable
internal fun platformSwapPaneTitle(): String? {
  swapPaneTitleReads++
  return SWAP_PANE_TITLE
}

/** What the app's translation of `keliver_loading` gives (KeliverPlatformFrames.kt on a device); not English, so a test sees it was passed on. */
internal const val LOADING_LABEL = "Chargement…"

@Composable
internal fun platformLoadingLabel(): String = LOADING_LABEL

internal const val PLATFORM_REVEAL_MARKS: Boolean = false

internal const val PLATFORM_MEASURES_SHIFT: Boolean = false

@Suppress("UNUSED_PARAMETER")
internal fun platformRevealMark(name: String, kind: String, detail: String?) = Unit

@Suppress("UNUSED_PARAMETER")
internal fun platformRevealLog(line: String) = Unit
