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

import dev.keliver.ui.BackGestureEvent
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.useContents
import platform.Foundation.NSSelectorFromString
import platform.Foundation.valueForKey
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIGestureRecognizerStateBegan
import platform.UIKit.UIGestureRecognizerStateChanged
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UINavigationController
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UIRectEdgeLeft
import platform.UIKit.UIRectEdgeRight
import platform.UIKit.UIScreenEdgePanGestureRecognizer
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * iOS's back for the guests shown in one view controller: a swipe from the leading edge goes to the guest's newest enabled back
 * callback ([callbacks]), as a back press does on Android. It is on only while a callback is enabled. Then it wins over a
 * navigation controller's own pop, which would take the whole Keliver screen away with everything the guest has open in it; with
 * none enabled it is off, and the navigation controller (or nothing) has the swipe. The back happens when the finger lifts; the
 * screen does not follow it, though a callback that asks is told where the finger is ([BackCallbacks.progressed]).
 *
 * Once the swipe begins, the content under the finger loses its gesture, as on Android. Compose reads touches with a recognizer of
 * its own, which `cancelsTouchesInView` does not reach (that ends the touch of native views in the content). It gives way to a
 * recognizer further out that has begun, and then cancels its content's touch, unless the content is already dragging (compose-ui
 * 1.12.2, `TouchesGestureRecognizer.canBePreventedByGestureRecognizer`); so [edge] runs beside no recognizer. For content that is
 * dragging there is [cancelledByBackSwipe]. Compose's own back recognizer always wins there, but its class is internal.
 *
 * One per view controller, however many guest contents it holds, so that the newest callback wins across them. Main thread only,
 * except [callbacks].
 */
@OptIn(ExperimentalNativeApi::class)
internal class BackGesture private constructor(viewController: UIViewController) {
  private val viewController = WeakReference(viewController)

  /** The contents shown in it ([attach], [detach]). */
  private var users = 0

  val callbacks = BackCallbacks { enabled ->
    dispatch_async(dispatch_get_main_queue()) { setEnabled(enabled) }
  }

  // UIKit keeps neither a recognizer's target nor its delegate alive: these properties do.
  private val target = PanTarget { swiped(it) }
  private val delegate = Delegate()

  private val edge = UIScreenEdgePanGestureRecognizer(target = target, action = NSSelectorFromString("onPan:")).also {
    it.edges = UIRectEdgeLeft
  }

  /** The leading edge is the right one: the content's layout direction, which an app may have set in Compose only. */
  var rightToLeft = false
    set(value) {
      if (field == value) return
      field = value
      edge.edges = if (value) UIRectEdgeRight else UIRectEdgeLeft
    }

  /**
   * From iOS 26 a navigation controller also pops on a swipe that starts anywhere in the content. This one sees such a swipe first
   * and does nothing with it, so that the pop, which must wait for it to fail, does not start; everything else in the content (a
   * pager, a list) gets the touch as before.
   */
  private val content = if (UINavigationController.instancesRespondToSelector(NSSelectorFromString(CONTENT_POP))) {
    UIPanGestureRecognizer(target = null, action = null).also {
      it.cancelsTouchesInView = false
      it.delaysTouchesEnded = false
    }
  } else {
    null
  }

  internal val recognizers: List<UIGestureRecognizer> = listOfNotNull(edge, content).onEach {
    it.enabled = false
    it.delegate = delegate
  }

  /** A guest content in the view controller is on screen. */
  fun attach() {
    if (users++ > 0) return
    val viewController = viewController.get() ?: return
    if (this !in all) all += this
    recognizers.forEach { viewController.view.addGestureRecognizer(it) }
  }

  /** That content went. */
  fun detach() {
    if (--users > 0) return
    all -= this
    recognizers.forEach { it.view?.removeGestureRecognizer(it) }
  }

  private fun setEnabled(enabled: Boolean) {
    recognizers.forEach { it.enabled = enabled }
  }

  private fun swiped(pan: UIPanGestureRecognizer) {
    if (pan.state == UIGestureRecognizerStateBegan) callbacks.swipeBegan()
    val view = pan.view ?: return callbacks.cancelled()
    val inward = if (rightToLeft) -1 else 1
    val distance = pan.translationInView(view).useContents { x * inward }
    when (pan.state) {
      UIGestureRecognizerStateBegan -> callbacks.started(event(pan, view, distance))

      UIGestureRecognizerStateChanged -> callbacks.progressed(event(pan, view, distance))

      UIGestureRecognizerStateEnded -> {
        val velocity = pan.velocityInView(view).useContents { x * inward }
        if (isBackSwipe(distance, velocity)) callbacks.back() else callbacks.cancelled()
      }

      else -> callbacks.cancelled()
    }
  }

  /** Points are dp. */
  private fun event(pan: UIPanGestureRecognizer, view: UIView, distance: Double): BackGestureEvent {
    val width = view.bounds.useContents { size.width }
    return pan.locationInView(view).useContents {
      BackGestureEvent(
        progress = if (width > 0) (distance / width).coerceIn(0.0, 1.0).toFloat() else 0f,
        swipeEdge = if (rightToLeft) BackGestureEvent.EDGE_RIGHT else BackGestureEvent.EDGE_LEFT,
        x = x.toFloat(),
        y = y.toFloat(),
      )
    }
  }

  /** Whether [other] pops a navigation controller this view controller is in (however deep, as SwiftUI nests it). */
  internal fun isNavigationPop(other: UIGestureRecognizer): Boolean {
    var parent = viewController.get()
    while (parent != null) {
      if (parent is UINavigationController && (other == parent.interactivePopGestureRecognizer || other == parent.contentPop())) return true
      parent = parent.parentViewController
    }
    return false
  }

  private fun UINavigationController.contentPop(): Any? = if (content != null) valueForKey(CONTENT_POP) else null

  private inner class Delegate :
    NSObject(),
    UIGestureRecognizerDelegateProtocol {
    @ObjCSignatureOverride
    override fun gestureRecognizer(
      gestureRecognizer: UIGestureRecognizer,
      shouldBeRequiredToFailByGestureRecognizer: UIGestureRecognizer,
    ): Boolean = isNavigationPop(shouldBeRequiredToFailByGestureRecognizer)

    /** [content] stops nothing in the content, and nothing stops it. [edge] is for itself: what it wins, the content loses. */
    @ObjCSignatureOverride
    override fun gestureRecognizer(
      gestureRecognizer: UIGestureRecognizer,
      shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer,
    ): Boolean = gestureRecognizer != edge
  }

  companion object {
    private const val CONTENT_POP = "interactiveContentPopGestureRecognizer"

    /** The gestures of the view controllers on screen. */
    private val all = mutableListOf<BackGesture>()

    fun of(viewController: UIViewController): BackGesture {
      all.removeAll { it.viewController.get() == null }
      return all.firstOrNull { it.viewController.get() == viewController } ?: BackGesture(viewController).also { all += it }
    }
  }
}

private class PanTarget(private val onPan: (UIPanGestureRecognizer) -> Unit) : NSObject() {
  /** This function must be public to be found by its selector. */
  @ObjCAction
  fun onPan(recognizer: UIPanGestureRecognizer) = onPan.invoke(recognizer)
}
