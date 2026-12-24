package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A guest's close of its screen (ScreenClose.kt), against an app whose onClose removes the last of its screens.
 * The SAME file in the Android host (src/test) and the iOS host (src/jvmTest); keep them identical.
 */
class ScreenCloseTest {
  private val screens = mutableListOf("home", "orders", "order 42")
  private val closer = ScreenClose { screens.removeAt(screens.lastIndex) }

  @Test fun twoClosesBeforeTheScreenWentCloseItOnce() {
    closer.shown()
    closer.ask()
    closer.ask()
    assertEquals(listOf("home", "orders"), screens)
    closer.gone()
    closer.ask()
    assertEquals(listOf("home", "orders"), screens)
  }

  @Test fun aCloseAskedForAfterTheScreenWentClosesNothing() {
    closer.shown()
    closer.gone()
    closer.ask()
    closer.shown()
    closer.ask()
    assertEquals(3, screens.size)
  }

  /** The app kept the screen (a tab: its onClose selects another one). */
  @Test fun aScreenBackOnShowCanCloseItselfAgain() {
    var closed = 0
    val tab = ScreenClose { closed++ }
    tab.shown()
    tab.ask()
    tab.shown()
    tab.ask()
    tab.ask()
    assertEquals(2, closed)
  }
}
