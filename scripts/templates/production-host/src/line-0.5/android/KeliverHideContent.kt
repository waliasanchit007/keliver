/*
 * Keeping the Keliver screens out of screenshots, screen recordings and the recents list (KeliverConfig.hideContent,
 * KeliverHost.hideContent): Android's FLAG_SECURE on the window of the activity that shows them. The 0.5 line's; the iOS host has
 * its own file of this name, with a cover for the app switcher. Scaffolded by keliver-new-production-host.sh.
 */
package @@PACKAGE@@

import android.app.Activity
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Which windows show Keliver screens, and whether they are secure ones. A window is secure while [hide] is on and at least one
 * screen is in it; a window your app made secure itself stays so. Main thread only. [W] is a [Window] (a test has its own).
 */
internal class ContentHiding<W : Any>(
  hide: Boolean,
  private val isSecure: (W) -> Boolean,
  private val setSecure: (W, Boolean) -> Unit,
) {
  private class Shown(var screens: Int = 0, var madeSecure: Boolean = false)

  private val windows = LinkedHashMap<W, Shown>()

  /**
   * Takes effect at once in every activity's window that shows a screen. A Compose dialog, sheet or menu that is already open takes
   * the change only when it is next updated: Compose copies the flag to it when it opens or updates.
   */
  var hide: Boolean = hide
    set(value) {
      field = value
      windows.forEach { (window, shown) -> apply(window, shown) }
    }

  /** A screen is in [window] now; the result, called once, says it left. */
  fun enter(window: W): () -> Unit {
    val shown = windows.getOrPut(window) { Shown() }
    shown.screens++
    apply(window, shown)
    var left = false
    return {
      if (!left) {
        left = true
        shown.screens--
        apply(window, shown)
        if (shown.screens == 0) windows.remove(window)
      }
    }
  }

  private fun apply(window: W, shown: Shown) {
    val wanted = hide && shown.screens > 0
    if (wanted && !shown.madeSecure && !isSecure(window)) {
      shown.madeSecure = true
      setSecure(window, true)
    } else if (!wanted && shown.madeSecure) {
      shown.madeSecure = false
      setSecure(window, false)
    }
  }
}

/** [ContentHiding] on real windows. Compose's dialogs, sheets and menus take the flag over from the window they open in. */
internal fun windowContentHiding(hide: Boolean): ContentHiding<Window> = ContentHiding(
  hide = hide,
  isSecure = { it.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 },
  setSecure = { window, secure ->
    if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
  },
)

/** [activity]'s window shows a Keliver screen while this is composed. */
@Composable
internal fun ContentHidingEffect(hiding: ContentHiding<Window>, activity: Activity?) {
  DisposableEffect(hiding, activity) {
    val left = activity?.window?.let(hiding::enter)
    onDispose { left?.invoke() }
  }
}
