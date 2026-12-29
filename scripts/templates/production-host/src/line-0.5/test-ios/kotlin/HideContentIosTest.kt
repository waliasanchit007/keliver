@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UISceneDidActivateNotification
import platform.UIKit.UISceneDidEnterBackgroundNotification
import platform.UIKit.UISceneWillDeactivateNotification
import platform.UIKit.UIView
import platform.UIKit.UIViewController

/**
 * hideContent's cover ([ContentCover]) on UIKit's own views, on a private notification center: the test posts what UIKit posts. A
 * plain view stands in for each window, and an object for its scene. What the app switcher shows needs a phone.
 */
class HideContentIosTest {
  private val center = NSNotificationCenter()
  private val window = UIView(frame = CGRectMake(0.0, 0.0, 300.0, 600.0))
  private val otherWindow = UIView(frame = CGRectMake(0.0, 0.0, 300.0, 600.0))
  private val scenes = mapOf(window to "scene", otherWindow to "other scene")
  private val onShow = mutableMapOf<UIViewController, UIView?>()
  private var active = true

  private fun cover(hide: Boolean, withScenes: Boolean = true) = ContentCover(
    hide = hide,
    center = center,
    windowOf = { onShow[it] },
    sceneOf = { if (withScenes) scenes[it] else null },
    isActive = { active },
  )

  private fun ContentCover.screenIn(window: UIView?): UIViewController {
    val screen = UIViewController(nibName = null, bundle = null)
    onShow[screen] = window
    screenMade(screen)
    return screen
  }

  private fun post(name: String?, scene: String? = null) = center.postNotificationName(name!!, scene)

  private fun covers() = listOf(window.subviews.size, otherWindow.subviews.size)

  @Test fun offByDefaultNothingIsCovered() {
    cover(hide = false).screenIn(window)
    post(UISceneWillDeactivateNotification, "scene")
    post(UIApplicationWillResignActiveNotification)
    assertEquals(listOf(0, 0), covers())
  }

  @Test fun onlyTheWindowThatStopsBeingActiveIsCoveredUntilItIsBack() {
    val cover = cover(hide = true)
    cover.screenIn(window)
    cover.screenIn(window) // two screens, one window: one cover
    cover.screenIn(otherWindow)
    post(UISceneWillDeactivateNotification, "scene")
    post(UISceneDidEnterBackgroundNotification, "scene")
    assertEquals(listOf(1, 0), covers())
    post(UISceneDidActivateNotification, "other scene")
    assertEquals(listOf(1, 0), covers())
    post(UISceneDidActivateNotification, "scene")
    assertEquals(listOf(0, 0), covers())
  }

  @Test fun theCoverIsOnTopAndAsLargeAsTheWindow() {
    val content = UIView(frame = window.bounds)
    val dialog = UIView(frame = window.bounds)
    window.addSubview(content)
    window.addSubview(dialog)
    cover(hide = true).screenIn(window)
    post(UISceneWillDeactivateNotification, "scene")
    val top = window.subviews.last() as UIView
    assertEquals(3, window.subviews.size)
    assertEquals(false, top == dialog || top == content)
    assertEquals(true, platform.CoreGraphics.CGRectEqualToRect(top.frame, window.bounds))
    assertEquals(true, top.opaque && top.backgroundColor != null)
  }

  @Test fun theCoverComesBackOverContentThatCameAfterIt() {
    cover(hide = true).screenIn(window)
    post(UISceneWillDeactivateNotification, "scene")
    val top = window.subviews.last()
    window.addSubview(UIView(frame = window.bounds))
    post(UISceneDidEnterBackgroundNotification, "scene")
    assertEquals(2, window.subviews.size)
    assertEquals(top, window.subviews.last())
  }

  @Test fun anAppWithoutScenesIsCoveredToo() {
    cover(hide = true, withScenes = false).screenIn(window)
    post(UIApplicationWillResignActiveNotification)
    assertEquals(listOf(1, 0), covers())
    post(UIApplicationDidBecomeActiveNotification)
    assertEquals(listOf(0, 0), covers())
  }

  @Test fun aWindowWithoutAKeliverScreenOnShowIsTheAppsOwn() {
    val cover = cover(hide = true)
    val screen = cover.screenIn(window)
    onShow[screen] = null // another tab, or a screen pushed over it
    post(UISceneWillDeactivateNotification, "scene")
    assertEquals(listOf(0, 0), covers())
  }

  @Test fun aChangeWhileTheAppIsNotActiveCountsAtOnce() {
    val cover = cover(hide = false)
    cover.screenIn(window)
    cover.hide = true
    assertEquals(listOf(0, 0), covers()) // active: nothing to see yet
    active = false
    cover.hide = true
    assertEquals(listOf(1, 0), covers())
    cover.hide = false
    assertEquals(listOf(0, 0), covers())
  }
}
