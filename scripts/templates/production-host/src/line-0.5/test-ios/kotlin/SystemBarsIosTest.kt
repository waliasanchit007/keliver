@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import androidx.compose.runtime.derivedStateOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UINavigationController
import platform.UIKit.UIStatusBarStyleDarkContent
import platform.UIKit.UIStatusBarStyleDefault
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UITabBarController
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController

/** Who answers UIKit's question for the status bar's style ([ScreenBars]), on UIKit's own containers. What the bar shows needs a phone.
 * `==`, not `===`: an object that comes back from UIKit has a new Kotlin wrapper. */
class SystemBarsIosTest {
  private val screen = UIViewController(nibName = null, bundle = null)

  @Test fun theScreenItselfIsAskedWhenItIsTheRootOrATabBarShowsIt() {
    assertEquals<UIViewController?>(screen, statusBarDecider(screen))
    val tabs = UITabBarController(nibName = null, bundle = null)
    tabs.setViewControllers(listOf(UIViewController(nibName = null, bundle = null), screen), animated = false)
    tabs.selectedIndex = 1u
    assertEquals<UIViewController?>(screen, statusBarDecider(tabs))
    tabs.selectedIndex = 0u
    assertNotEquals<UIViewController?>(screen, statusBarDecider(tabs), "another tab answers for itself")
  }

  @Test fun aNavigationControllerPassesTheQuestionOnWhenItsOwnBarIsHidden() {
    val stack = UINavigationController(rootViewController = screen)
    stack.setNavigationBarHidden(true)
    assertEquals<UIViewController?>(screen, statusBarDecider(stack))
  }

  @Test fun aContainerThatDoesNotPassTheQuestionOnAnswersItself() {
    val container = UIViewController(nibName = null, bundle = null)
    container.addChildViewController(screen)
    assertEquals<UIViewController?>(container, statusBarDecider(container))
    assertNull(statusBarDecider(null))
  }

  @Test fun aWindowOfItsOwnOnlyForIconsThePhoneWouldNotGiveAndOnlyWhenTheScreenIsNotAsked() {
    // A light phone gives dark icons, a dark phone light ones.
    assertTrue(needsOwnWindow(dark = true, phoneIsDark = true) { false })
    assertTrue(needsOwnWindow(dark = false, phoneIsDark = false) { false })
    assertFalse(needsOwnWindow(dark = true, phoneIsDark = false) { false })
    assertFalse(needsOwnWindow(dark = false, phoneIsDark = true) { false })
    assertFalse(needsOwnWindow(dark = true, phoneIsDark = true) { true })
    assertFalse(needsOwnWindow(dark = null, phoneIsDark = true) { false })
  }

  /** At the first layout the view may have no window yet, and a container may move it later: Compose's own layout does not change then. */
  @Test fun whereTheScreenLiesIsAskedAgainWhenItComesOnShowAndWhenItMoves() {
    val bars = ScreenBars()
    var asked = 0
    val under = derivedStateOf {
      asked++
      bars.under(null)
    }
    assertEquals(BarsUnder(status = false, navigation = false), under.value, "no window")
    under.value
    assertEquals(1, asked)
    bars.onShow(true)
    under.value
    assertEquals(2, asked, "on show")
    bars.viewDidAppear(false)
    under.value
    assertEquals(3, asked, "in its window")
    bars.lookAgain()
    under.value
    assertEquals(4, asked, "moved")
  }

  @Test fun theScreensAnswerIsWhatItsPageAskedForAndTheSystemsWhenItHasNoSay() {
    val bars = ScreenBars()
    assertEquals(UIStatusBarStyleDefault, bars.preferredStatusBarStyle)
    bars.icons(darkStatusIcons = true, darkNavigationIcons = null)
    assertEquals(UIStatusBarStyleDarkContent, bars.preferredStatusBarStyle)
    bars.icons(darkStatusIcons = false, darkNavigationIcons = null)
    assertEquals(UIStatusBarStyleLightContent, bars.preferredStatusBarStyle)
    bars.icons(darkStatusIcons = null, darkNavigationIcons = null)
    assertEquals(UIStatusBarStyleDefault, bars.preferredStatusBarStyle)
  }
}
