package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

/**
 * A guest's close of its screen (ScreenClose.kt), against an app whose onClose removes the last of its screens.
 * The SAME file in the Android host (src/test) and the iOS host (src/jvmTest); keep them identical.
 */
class ScreenCloseTest {
  private val time = TestTimeSource()
  private val screens = mutableListOf("home", "orders", "order 42")
  private val closer = ScreenClose(time) { screens.removeAt(screens.lastIndex) }

  @Test fun twoClosesAtOnceCloseItOnce() {
    closer.shown()
    closer.ask()
    closer.ask()
    assertEquals(listOf("home", "orders"), screens)
    // One asked for from inside onClose too, however long onClose takes.
    var closed = 0
    lateinit var slow: ScreenClose
    slow = ScreenClose(time) {
      closed++
      time += 2_000.milliseconds
      if (closed == 1) slow.ask()
    }
    slow.ask()
    assertEquals(1, closed)
  }

  /** The screen may still be composed, leaving: a second reply must not close the one beneath. */
  @Test fun aCloseSoonAfterOneIsIgnored() {
    closer.shown()
    closer.ask()
    time += 300.milliseconds
    closer.ask()
    time += 699.milliseconds
    closer.ask()
    assertEquals(listOf("home", "orders"), screens)
  }

  /** onClose left the screen up (it asked "Discard?" and the user stayed). */
  @Test fun aScreenStillOnShowASecondLaterCanCloseAgain() {
    var closed = 0
    val kept = ScreenClose(time) {
      closed++
      time += 5_000.milliseconds
    }
    kept.shown()
    kept.ask()
    // The second counts from onClose's return, not from the call.
    time += 999.milliseconds
    kept.ask()
    assertEquals(1, closed)
    time += 1.milliseconds
    kept.ask()
    assertEquals(2, closed)
  }

  @Test fun aStoppedScreenStaysIgnoredAfterASecond() {
    closer.shown()
    closer.ask()
    closer.hidden()
    time += 5_000.milliseconds
    closer.ask()
    assertEquals(listOf("home", "orders"), screens)
  }

  @Test fun anOnCloseThatThrewCanBeAskedAgain() {
    var closed = 0
    val failing = ScreenClose(time) {
      closed++
      error("no screen to pop")
    }
    failing.shown()
    assertFailsWith<IllegalStateException> { failing.ask() }
    failing.ask()
    assertEquals(1, closed)
    time += 1_000.milliseconds
    assertFailsWith<IllegalStateException> { failing.ask() }
    assertEquals(2, closed)
  }

  @Test fun aCloseAskedForAfterTheScreenWentClosesNothing() {
    closer.shown()
    closer.gone()
    time += 5_000.milliseconds
    closer.ask()
    closer.shown()
    closer.ask()
    assertEquals(3, screens.size)
  }

  /** The app kept the screen (a tab: its onClose selects another one). */
  @Test fun aScreenBackOnShowCanCloseItselfAgainAtOnce() {
    var closed = 0
    val tab = ScreenClose(time) { closed++ }
    tab.shown()
    tab.ask()
    tab.hidden()
    tab.shown()
    tab.ask()
    tab.ask()
    assertEquals(2, closed)
  }
}
