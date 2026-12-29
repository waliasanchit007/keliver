/*
 * Keeping the Keliver screens out of the app switcher (Keliver.shared.hideContent): a plain view over their window while the app is
 * not active. iOS has no switch against screenshots or screen recordings. The 0.5 line's; the Android host has its own file of this
 * name (FLAG_SECURE). Scaffolded by keliver-new-ios-host.sh.
 */
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package @@PACKAGE@@

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIColor
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UISceneDidActivateNotification
import platform.UIKit.UISceneDidEnterBackgroundNotification
import platform.UIKit.UISceneWillDeactivateNotification
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.systemBackgroundColor
import platform.darwin.NSObjectProtocol

/**
 * The cover. iOS draws the app switcher's picture of a window that is no longer active, so the cover goes over the window as it stops
 * being active (above Compose's own dialogs and sheets, which are in the same window) and goes when it is active again. Only a
 * window with a Keliver screen on show is covered. Main thread only: UIKit posts these notifications on it.
 */
internal class ContentCover(
  hide: Boolean = false,
  private val center: NSNotificationCenter = NSNotificationCenter.defaultCenter,
  /** The window [UIViewController]'s view is in; null while the screen is not on show (a tab not selected, a screen pushed over it). */
  private val windowOf: (UIViewController) -> UIView? = { it.viewIfLoaded?.window },
  /** The scene of a window, to tell an iPad's windows apart. */
  private val sceneOf: (UIView) -> Any? = { (it as? UIWindow)?.windowScene },
  private val isActive: (UIView) -> Boolean = { (it as? UIWindow)?.windowScene?.activationState == UISceneActivationStateForegroundActive },
) {
  private class Cover(val window: UIView, val view: UIView)

  private var screens: List<WeakReference<UIViewController>> = emptyList()
  private var covers: List<Cover> = emptyList()
  private var observers: List<NSObjectProtocol> = emptyList()

  /** On: a window that is not active now is covered at once. Off: every cover goes. */
  var hide: Boolean = hide
    set(value) {
      field = value
      if (value) windows().filterNot(isActive).forEach(::cover) else uncover { true }
    }

  /** [screen] was made; it counts for as long as it lives, whenever it is in a window. */
  fun screenMade(screen: UIViewController) {
    screens = screens.filter { it.get() != null } + WeakReference(screen)
    if (observers.isNotEmpty()) return
    // A null queue: the block runs where the notification is posted, so the cover is there before iOS takes its picture.
    fun on(name: String?, then: (Any?) -> Unit) = center.addObserverForName(name, null, null) { then(it?.`object`) }
    observers = listOf(
      on(UISceneWillDeactivateNotification) { scene -> resigned { sceneOf(it) == scene } },
      // Again, for a screen that came on show after that.
      on(UISceneDidEnterBackgroundNotification) { scene -> resigned { sceneOf(it) == scene } },
      on(UISceneDidActivateNotification) { scene -> uncover { sceneOf(it) == scene } },
      // The whole app's, for an app without scenes.
      on(UIApplicationWillResignActiveNotification) { resigned { true } },
      on(UIApplicationDidEnterBackgroundNotification) { resigned { true } },
      on(UIApplicationDidBecomeActiveNotification) { uncover { sceneOf(it) == null || isActive(it) } },
    )
  }

  private fun windows(): List<UIView> = screens.mapNotNull { it.get()?.let(windowOf) }.distinct()

  private fun resigned(which: (UIView) -> Boolean) {
    if (hide) windows().filter(which).forEach(::cover)
  }

  private fun cover(window: UIView) {
    // Over a view that came after it too: a dialog that opened while the app was going.
    covers.firstOrNull { it.window == window }?.let { return window.bringSubviewToFront(it.view) }
    val view = UIView(frame = window.bounds)
    view.backgroundColor = UIColor.systemBackgroundColor
    view.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
    window.addSubview(view)
    covers = covers + Cover(window, view)
  }

  private fun uncover(which: (UIView) -> Boolean) {
    val (going, staying) = covers.partition { which(it.window) }
    covers = staying
    going.forEach { it.view.removeFromSuperview() }
  }
}
