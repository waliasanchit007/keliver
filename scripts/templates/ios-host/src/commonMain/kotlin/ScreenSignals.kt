package @@PACKAGE@@

/**
 * Whether one Keliver screen is on show, from two signals that say the same thing: the lifecycle of the view controller that hosts
 * it ([started], [stopped]) and UIKit's own word that the app went to the background and came back ([appInBackground],
 * [appInForeground]: AppBackgroundWatch, UiStart.kt). What hangs on it, crash rollback's "started, not yet healthy" marker above
 * all, must not depend on the first alone: with the marker still set, a visit that ended in the background counts as a crash of
 * the bundle, and two such visits set a good release aside. Whichever signal comes first counts; [onShown] and [onHidden] are
 * called once per change. Main thread only.
 */
internal class ScreenOnShow(private val onShown: () -> Unit, private val onHidden: () -> Unit) {
  private var shown = false

  /** The app's background hid the screen, and the lifecycle has said nothing since: only then does the app's return show it. */
  private var hiddenByTheApp = false

  /** The lifecycle's ON_START: the view is on screen (a tab selected, a screen popped back to), in an app that is in front. */
  fun started() {
    hiddenByTheApp = false
    set(true)
  }

  /** The lifecycle's ON_STOP, and the screen's end. */
  fun stopped() {
    hiddenByTheApp = false
    set(false)
  }

  fun appInBackground() {
    if (!shown) return
    hiddenByTheApp = true
    set(false)
  }

  fun appInForeground() {
    if (!hiddenByTheApp) return
    hiddenByTheApp = false
    set(true)
  }

  private fun set(now: Boolean) {
    if (shown == now) return
    shown = now
    if (now) onShown() else onHidden()
  }
}

/**
 * A screen's way to close itself ([close]: the app's onClose), for as long as the screen is there. A close the guest asked for that
 * comes after its screen went (a reply that arrived late: the user tapped Save and swiped back) closes nothing, as on Android:
 * `onClose` often says "remove the last one", which by then is the screen beneath. Main thread only.
 */
internal class ScreenClose(private val close: () -> Unit) {
  private var here = true

  fun ask() {
    if (here) close()
  }

  /** The screen went. */
  fun gone() {
    here = false
  }
}
