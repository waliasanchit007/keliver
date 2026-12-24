package @@PACKAGE@@

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * A screen's way to close itself ([close]: the app's onClose, or the host's own way without one). The SAME file is in the
 * Android and the iOS host; keep them identical. Main thread only.
 *
 * One close at a time: `onClose` often says "remove the last one", so a second close of the same screen (a double tap on
 * Save, two replies) would remove the screen beneath. After a close, further ones are ignored until a second after `onClose`
 * returned or threw, and for as long as the screen is stopped. The second covers a screen still composed while it animates
 * out; after it, a screen that stayed (`onClose` asked "Discard?") can close again. A screen back on show ([shown]: a tab
 * selected again) can at once. None after the screen went (a reply that came late: the user tapped Save and went back).
 */
internal class ScreenClose(private val time: TimeSource, private val close: () -> Unit) {
  private var closing = false

  /** When the last `onClose` returned or threw; null when nothing holds back the next close. */
  private var closed: TimeMark? = null
  private var stopped = false
  private var gone = false

  /** The guest called `screen.closeScreen()`. */
  fun ask() {
    if (closing || gone) return
    closed?.let { if (stopped || it.elapsedNow() < 1.seconds) return }
    closing = true
    try {
      close()
    } finally {
      closing = false
      closed = time.markNow()
    }
  }

  /** The screen came on show, the first time too. */
  fun shown() {
    stopped = false
    closed = null
  }

  /** The screen stopped: covered, or the app in the background. */
  fun hidden() {
    stopped = true
  }

  /** The screen went, for good. */
  fun gone() {
    gone = true
  }
}
