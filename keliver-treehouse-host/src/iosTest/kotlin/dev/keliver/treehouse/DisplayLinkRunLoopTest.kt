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
package dev.keliver.treehouse

import kotlin.test.Test
import kotlin.test.assertTrue
import platform.CoreFoundation.CFRunLoopAddCommonMode
import platform.CoreFoundation.CFRunLoopGetMain
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSRunLoop
import platform.Foundation.NSTimer
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode

/**
 * A guest frame asked for while a native scroll moves (the main run loop in `UITrackingRunLoopMode`) comes once the scroll has
 * ended. The test process has no UIApplication, which is what makes the tracking mode a common one, so the test does.
 *
 * A display link needs a display: where the process gets none (the reason [IosDisplayLinkClockTest] is ignored), a link added
 * in the default mode does not fire either. The test then says so and checks nothing; IosHostSourceTest (portal-relay) holds
 * the modes over the sources on every platform.
 */
class DisplayLinkRunLoopTest {
  @Test
  fun aFrameAskedForWhileANativeScrollMovesComesAfterIt() {
    if (!firesWhenAskedIn(NSDefaultRunLoopMode!!)) {
      println("DisplayLinkRunLoopTest: SKIPPED, this process has no display (a link in the default mode does not fire)")
      return
    }
    CFRunLoopAddCommonMode(CFRunLoopGetMain(), CFStringCreateWithCString(null, TRACKING, kCFStringEncodingUTF8))
    assertTrue(firesWhenAskedIn(TRACKING), "a frame asked for during a native scroll never came once it had ended")
  }

  /** Whether a link subscribed while the main run loop runs in [mode] fires while it runs in the default mode. */
  private fun firesWhenAskedIn(mode: String): Boolean {
    var asked = false
    var fired = false
    val target = DisplayLinkTarget {
      unsubscribe()
      fired = true
    }
    val loop = NSRunLoop.mainRunLoop
    val timer = NSTimer.timerWithTimeInterval(0.0, repeats = false) { _ ->
      target.subscribe()
      asked = true
    }
    loop.addTimer(timer, forMode = mode)
    pump(mode) { asked }
    assertTrue(asked, "the main run loop did not run in $mode")
    pump(NSDefaultRunLoopMode!!) { fired }
    target.close()
    return fired
  }

  /** Runs the main run loop in [mode] until [done], at most 40 passes of 50 ms. */
  private fun pump(mode: String, done: () -> Boolean) {
    repeat(40) {
      if (done()) return
      NSRunLoop.mainRunLoop.runMode(mode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.05))
    }
  }

  private companion object {
    /** `UITrackingRunLoopMode`'s value. */
    const val TRACKING = "UITrackingRunLoopMode"
  }
}
