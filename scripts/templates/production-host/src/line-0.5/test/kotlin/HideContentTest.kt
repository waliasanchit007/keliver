package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** hideContent's rules ([ContentHiding]) on windows of the test's own. The flag itself, on a real window, is Android's. */
class HideContentTest {
  private class FakeWindow(var secure: Boolean = false, var changes: Int = 0)

  private fun hiding(hide: Boolean) = ContentHiding<FakeWindow>(
    hide = hide,
    isSecure = { it.secure },
    setSecure = { window, secure ->
      window.secure = secure
      window.changes++
    },
  )

  @Test fun offByDefaultNothingIsTouched() {
    val window = FakeWindow()
    val leave = hiding(hide = false).enter(window)
    leave()
    assertEquals(0, window.changes)
  }

  @Test fun aWindowIsSecureWhileAScreenIsInIt() {
    val window = FakeWindow()
    val hiding = hiding(hide = true)
    val first = hiding.enter(window)
    assertTrue(window.secure)
    val second = hiding.enter(window)
    first()
    first() // once is enough: it does not take the second screen away
    assertTrue(window.secure)
    second()
    assertFalse(window.secure)
    assertEquals(2, window.changes)
  }

  @Test fun aWindowTheAppMadeSecureStaysSecure() {
    val window = FakeWindow(secure = true)
    val hiding = hiding(hide = true)
    hiding.enter(window)()
    hiding.hide = false
    assertTrue(window.secure)
    assertEquals(0, window.changes)
  }

  @Test fun turningItOnAndOffReachesTheWindowsOnShowAtOnce() {
    val one = FakeWindow()
    val other = FakeWindow()
    val gone = FakeWindow()
    val hiding = hiding(hide = false)
    hiding.enter(one)
    hiding.enter(other)
    hiding.enter(gone)()
    hiding.hide = true
    assertTrue(one.secure && other.secure)
    hiding.hide = true
    hiding.hide = false
    assertFalse(one.secure || other.secure)
    assertEquals(listOf(2, 2, 0), listOf(one.changes, other.changes, gone.changes))
  }
}
