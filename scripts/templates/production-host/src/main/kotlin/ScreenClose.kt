package @@PACKAGE@@

/**
 * A screen's way to close itself ([close]: the app's onClose, or the host's own way without one). The SAME file is in the
 * Android and the iOS host; keep them identical. Main thread only.
 *
 * Once, each time the screen is on show: `onClose` often says "remove the last one", so a second close of the same screen (a
 * double tap on Save, two replies) would remove the screen beneath. And not after the screen went (a reply that came late: the
 * user tapped Save and went back). A screen that comes back on show ([shown]: a tab selected again) can close itself again.
 */
internal class ScreenClose(private val close: () -> Unit) {
  private var asked = false
  private var gone = false

  /** The guest called `screen.closeScreen()`. */
  fun ask() {
    if (asked || gone) return
    asked = true
    close()
  }

  /** The screen came on show, the first time too. */
  fun shown() {
    asked = false
  }

  /** The screen went, for good. */
  fun gone() {
    gone = true
  }
}
