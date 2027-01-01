/*
 * A Keliver screen's view controller, and its status bar: dark icons or light ones, as KeliverPage (KeliverLine.kt) says. The 0.5 line's;
 * the Android host sets its window's. Scaffolded by keliver-new-ios-host.sh.
 */
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package @@PACKAGE@@

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.uikit.ComposeUIViewControllerDelegate
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSBundle
import platform.UIKit.UIColor
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleDefault
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowLevelNormal
import platform.UIKit.childViewControllerForStatusBarHidden
import platform.UIKit.childViewControllerForStatusBarStyle
import platform.UIKit.supportedInterfaceOrientations

/** One Keliver screen: [content] in a [KeliverPage] of [look]. [barIcons] false: the status bar is the app's. */
internal fun keliverScreenController(look: KeliverLook, barIcons: () -> Boolean, content: @Composable () -> Unit): UIViewController {
  val bars = ScreenBars()
  return ComposeUIViewController(configure = { delegate = bars }) {
    LifecycleStartEffect(bars) {
      bars.onShow(true)
      onStopOrDispose { bars.onShow(false) }
    }
    // A container of the app's can move the view under a bar or away from it, and Compose's own layout stays as it was.
    val safeTop = WindowInsets.safeDrawing.getTop(LocalDensity.current)
    LaunchedEffect(bars, safeTop) { bars.lookAgain() }
    CompositionLocalProvider(LocalPlatformBars provides bars) { KeliverPage(look, barIcons(), Modifier.fillMaxSize(), content) }
  }.also { bars.screen = WeakReference(it) }
}

/**
 * The status bar of one Keliver screen. UIKit asks the view controller on show, and a container (a tab bar, a navigation controller) passes
 * the question on to its child: there this screen's controller answers, and the app's own answer comes back when the screen goes. SwiftUI's
 * hosting controller, and a container that does not pass it on, never ask. For them this opens a clear window over the app's that takes no
 * touches and answers in their place, only while the screen is on show under the status bar and wants other icons than the phone's light or
 * dark setting gives. Main thread only.
 */
internal class ScreenBars : PlatformBars, ComposeUIViewControllerDelegate {
  var screen: WeakReference<UIViewController>? = null
  private var dark: Boolean? = null
  private var shown = false
  private var own: UIWindow? = null

  override val preferredStatusBarStyle: UIStatusBarStyle get() = styleOf(dark)

  /** UIKit's own places are not snapshot state: [under] reads this, and is asked again after [lookAgain]. */
  private val looks = mutableIntStateOf(0)

  /** The view came into its window, or moved in it. */
  fun lookAgain() {
    looks.intValue++
    update()
  }

  /** In its window for certain: at the first layout it may have none. */
  override fun viewDidAppear(animated: Boolean) = lookAgain()

  override fun under(page: Rect?): BarsUnder {
    looks.intValue // read, see there
    val view = screen?.get()?.viewIfLoaded
    val window = view?.window ?: return BarsUnder(status = false, navigation = false)
    val place = view.convertRect(view.bounds, toView = window).useContents {
      Rect(origin.x.toFloat(), origin.y.toFloat(), (origin.x + size.width).toFloat(), (origin.y + size.height).toFloat())
    }
    val (width, height) = window.bounds.useContents { size.width.toInt() to size.height.toInt() }
    return barsUnder(place, width, height, statusTop = window.safeAreaInsets.useContents { top.toInt() }, navigation = Rect.Zero)
  }

  override fun icons(darkStatusIcons: Boolean?, darkNavigationIcons: Boolean?) {
    dark = darkStatusIcons
    update()
  }

  fun onShow(shown: Boolean) {
    this.shown = shown
    lookAgain()
  }

  private fun update() {
    if (!controllersDecide()) return
    val screen = screen?.get()
    screen?.setNeedsStatusBarAppearanceUpdate()
    val window = screen?.viewIfLoaded?.window
    val phoneIsDark = window?.traitCollection?.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark
    if (window == null || !needsOwnWindow(dark.takeIf { shown }, phoneIsDark) { statusBarDecider(window.rootViewController) == screen }) {
      own?.hidden = true
      own = null
      return
    }
    val scene = window.windowScene ?: return
    val answers = StatusBarOnly(WeakReference(window))
    // UIKit asks the front window which ways the phone may turn. An app whose controller limits that keeps its limit, and its icons.
    if (own == null && window.rootViewController?.supportedInterfaceOrientations() != answers.supportedInterfaceOrientations()) return
    val bar = own ?: UIWindow(windowScene = scene).also {
      it.windowLevel = UIWindowLevelNormal + 1
      it.userInteractionEnabled = false
      it.backgroundColor = UIColor.clearColor
      it.rootViewController = answers
      it.hidden = false // shown, and not the key window: the keyboard stays the app's
      own = it
    }
    (bar.rootViewController as? StatusBarOnly)?.show(styleOf(dark))
  }
}

private fun styleOf(dark: Boolean?): UIStatusBarStyle = when (dark) {
  null -> UIStatusBarStyleDefault
  true -> UIStatusBarStyleDarkContent
  false -> UIStatusBarStyleLightContent
}

/** An app may take the question from its view controllers altogether (Info.plist); then nothing here may answer it. */
private fun controllersDecide(): Boolean =
  NSBundle.mainBundle.objectForInfoDictionaryKey("UIViewControllerBasedStatusBarAppearance") as? Boolean ?: true

/** Whether [dark] icons (null: no say) need a window of the screen's own: the phone gives others, and UIKit does not [ask] the screen. */
internal fun needsOwnWindow(dark: Boolean?, phoneIsDark: Boolean, ask: () -> Boolean): Boolean =
  dark != null && dark == phoneIsDark && !ask()

/** The view controller whose status bar style UIKit takes, from the window's [root] down. */
internal fun statusBarDecider(root: UIViewController?): UIViewController? {
  var at = root ?: return null
  while (true) {
    at = at.presentedViewController?.takeIf { !it.beingDismissed && it.coversTheBar() } ?: at.childViewControllerForStatusBarStyle() ?: return at
  }
}

/** UIKit asks a presented view controller only when it covers the screen, or says that it wants to be asked. */
private fun UIViewController.coversTheBar(): Boolean =
  modalPresentationStyle == platform.UIKit.UIModalPresentationFullScreen || modalPresentationCapturesStatusBarAppearance

/** The clear window's controller: the icons' style, and whether the bar is hidden as the app says. Which way the phone may turn it cannot say. */
private class StatusBarOnly(private val app: WeakReference<UIWindow>) : UIViewController(nibName = null, bundle = null) {
  private var style: UIStatusBarStyle = UIStatusBarStyleDefault

  fun show(style: UIStatusBarStyle) {
    this.style = style
    setNeedsStatusBarAppearanceUpdate()
  }

  private fun root(): UIViewController? = app.get()?.rootViewController

  override fun preferredStatusBarStyle(): UIStatusBarStyle = style

  override fun prefersStatusBarHidden(): Boolean {
    var at = root() ?: return false
    while (true) at = at.childViewControllerForStatusBarHidden() ?: return at.prefersStatusBarHidden()
  }
}
