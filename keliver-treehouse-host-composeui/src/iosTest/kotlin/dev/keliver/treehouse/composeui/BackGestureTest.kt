/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.treehouse.composeui

import dev.keliver.ui.OnBackPressedCallback
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UINavigationController
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UIRectEdgeLeft
import platform.UIKit.UIRectEdgeRight
import platform.UIKit.UIScreenEdgePanGestureRecognizer
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController

/** The guest's back swipe against a real navigation controller. No touch is sent: the ios-tap driver's BackSwipe does that. */
class BackGestureTest {
  private val screen = UIViewController()
  private val container = UIViewController().apply { addChildViewController(screen) }
  private val navigation = UINavigationController(rootViewController = UIViewController()).apply {
    pushViewController(container, animated = false)
    view.layoutIfNeeded()
  }
  private val gesture = BackGesture.of(screen)

  @AfterTest fun detach() = gesture.detach()

  private fun callback(enabled: Boolean) = object : OnBackPressedCallback(enabled) {
    override fun handleOnBackPressed() = Unit
  }

  /** Callbacks change on Treehouse's thread; the recognizers follow on the main queue. */
  private fun runMainQueue() {
    repeat(5) { NSRunLoop.mainRunLoop.runMode(NSDefaultRunLoopMode!!, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.01)) }
  }

  @Test fun theSwipeIsOnOnlyWhileAGuestCallbackIs() {
    gesture.attach()
    assertTrue(gesture.recognizers.none { it.enabled })
    val form = callback(enabled = true)
    gesture.callbacks.addCallback(form)
    runMainQueue()
    assertTrue(gesture.recognizers.all { it.enabled && it.view == screen.view })
    form.isEnabled = false
    runMainQueue()
    assertTrue(gesture.recognizers.none { it.enabled })
  }

  @Test fun theNavigationControllersPopWaitsForIt() {
    gesture.attach()
    assertTrue(gesture.isNavigationPop(navigation.interactivePopGestureRecognizer!!))
    assertFalse(gesture.isNavigationPop(UIPanGestureRecognizer()))
  }

  /** What it wins, Compose's touch recognizer loses (and cancels its content's touch); the pan beside it takes nothing away. */
  @Test fun theEdgeSwipeRunsBesideNoOtherRecognizer() {
    gesture.attach()
    val (edge, content) = gesture.recognizers.partition { it is UIScreenEdgePanGestureRecognizer }
    val other = UIPanGestureRecognizer()
    fun beside(it: UIGestureRecognizer) = it.delegate!!.gestureRecognizer(it, shouldRecognizeSimultaneouslyWithGestureRecognizer = other)
    assertFalse(beside(edge.single()))
    assertTrue(content.all(::beside))
  }

  @Test fun theEdgeIsTheContentsLeadingOne() {
    gesture.attach()
    val edge = gesture.recognizers.first() as UIScreenEdgePanGestureRecognizer
    assertEquals(UIRectEdgeLeft, edge.edges)
    gesture.rightToLeft = true
    assertEquals(UIRectEdgeRight, edge.edges)
    gesture.rightToLeft = false
    assertEquals(UIRectEdgeLeft, edge.edges)
  }

  @Test fun twoContentsOfOneViewControllerShareOneSwipe() {
    gesture.attach()
    val second = BackGesture.of(screen)
    assertEquals(gesture, second)
    second.attach()
    second.detach()
    assertTrue(gesture.recognizers.all { it.view == screen.view }, "the first content lost its swipe when the second went")
    assertFalse(BackGesture.of(container) == gesture)
  }

  @Test fun aContentThatWentLeavesNoRecognizer() {
    gesture.attach()
    gesture.detach()
    assertTrue(gesture.recognizers.all { it.view == null })
    gesture.attach() // for @AfterTest's detach
  }
}
