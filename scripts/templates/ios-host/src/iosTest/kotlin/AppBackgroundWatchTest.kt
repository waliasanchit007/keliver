package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification

/**
 * The app's going to the background and coming back, as the 0.5 line's reveal summary line and host signals read it from UIKit
 * ([AppBackgroundWatch]): each transition once, on a private notification center (the test posts what UIKit posts; no clock).
 */
class AppBackgroundWatchTest {
  private fun post(center: NSNotificationCenter, name: String?) = center.postNotificationName(name!!, null)

  @Test
  fun eachTransitionIsHeardOnceHoweverOftenUIKitPostsIt() {
    val center = NSNotificationCenter()
    val log = mutableListOf<String>()
    val watch = AppBackgroundWatch(center, onBackground = { log += "background" }, onForeground = { log += "foreground" }, isInBackground = { false })
    watch.start()
    watch.start() // a second start adds nothing

    post(center, UIApplicationWillEnterForegroundNotification) // the launch's own foreground: no background before it
    assertEquals(emptyList(), log)

    post(center, UIApplicationDidEnterBackgroundNotification)
    post(center, UIApplicationDidEnterBackgroundNotification)
    assertEquals(listOf("background"), log)

    post(center, UIApplicationWillEnterForegroundNotification)
    post(center, UIApplicationWillEnterForegroundNotification)
    assertEquals(listOf("background", "foreground"), log)

    post(center, UIApplicationDidEnterBackgroundNotification)
    assertEquals(listOf("background", "foreground", "background"), log)
  }

  @Test
  fun aWatchStartedInTheBackgroundHearsItsFirstReturn() {
    val center = NSNotificationCenter()
    val log = mutableListOf<String>()
    val watch = AppBackgroundWatch(center, onBackground = { log += "background" }, onForeground = { log += "foreground" }, isInBackground = { true })
    watch.start()
    post(center, UIApplicationWillEnterForegroundNotification)
    assertEquals(listOf("foreground"), log)
    post(center, UIApplicationWillEnterForegroundNotification)
    assertEquals(listOf("foreground"), log)
  }

  @Test
  fun aStoppedWatchHearsNothing() {
    val center = NSNotificationCenter()
    var heard = 0
    val watch = AppBackgroundWatch(center, onBackground = { heard++ }, onForeground = { heard++ }, isInBackground = { false })
    watch.start()
    watch.stop()
    post(center, UIApplicationDidEnterBackgroundNotification)
    post(center, UIApplicationWillEnterForegroundNotification)
    assertEquals(0, heard)
  }
}
