package @@PACKAGE@@

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The host's look, whose icons a system bar shows ([BarIconsLoan]), and which bars a page lies under ([barsUnder]). KeliverLine.kt. */
class SystemBarsFeatureTest {
  private class Window(var dark: Boolean)

  private val loan = BarIconsLoan<Window>({ it.dark }, { window, dark -> window.dark = dark })

  @Test fun theFeatureIsDeclaredWhereTheLibrariesHaveIt() {
    val name = "keliver.systemBars@1"
    assertEquals(guestBarsFeatures() == setOf(name), name in HostFeatures.implemented)
  }

  @Test fun aLookIsReadFromTheSettings() {
    assertEquals(listOf(null, null, false, true), listOf("", "system", "light", "dark").map { KeliverLook.of(it).dark })
    assertEquals(false to Color(0xFFFFE0B2), KeliverLook.of("#FFE0B2").let { it.dark to it.background })
    assertEquals(true, KeliverLook.of("#102a43").dark)
    for (bad in listOf("Light", "#FFF", "#GG0000", "#FF102A43", "blue")) assertFailsWith<IllegalArgumentException>(bad) { KeliverLook.of(bad) }
  }

  @Test fun theAppsIconsComeBackWhenTheScreenLeaves() {
    for (apps in listOf(true, false)) {
      val window = Window(apps)
      loan.say(window, "screen", !apps)
      assertEquals(!apps, window.dark)
      loan.say(window, "screen", null)
      assertEquals(apps, window.dark)
    }
  }

  @Test fun theNewerOfTwoScreensHoldsTheBarUntilItLeaves() {
    val window = Window(dark = true)
    loan.say(window, "list", true)
    loan.say(window, "details", false)
    loan.say(window, "list", true) // it is drawn again beneath
    assertEquals(false, window.dark)
    loan.say(window, "details", null)
    assertEquals(true, window.dark)
    // The older one left first: the newer one's stay, and then the app's come back.
    loan.say(window, "details", false)
    loan.say(window, "list", null)
    assertEquals(false, window.dark)
    loan.say(window, "details", null)
    assertEquals(true, window.dark)
  }

  @Test fun whatTheAppSetMeanwhileStays() {
    val window = Window(dark = true)
    loan.say(window, "screen", false)
    window.dark = true // the app's next page, before the screen is gone
    loan.say(window, "screen", null)
    assertEquals(true, window.dark)
  }

  @Test fun aScreenWithNoSayChangesNothing() {
    val window = Window(dark = true)
    loan.say(window, "screen", null)
    loan.say(window, "screen", null)
    assertEquals(true, window.dark)
  }

  @Test fun aPageHasASayInTheBarsItLiesUnder() {
    val bottomBar = Rect(0f, 0f, 0f, 48f)
    fun under(page: Rect, navigation: Rect = bottomBar) = barsUnder(page, 400, 800, statusTop = 24, navigation)
    assertEquals(BarsUnder(status = true, navigation = true), under(Rect(0f, 0f, 400f, 800f)))
    assertEquals(BarsUnder(status = false, navigation = true), under(Rect(0f, 80f, 400f, 800f)), "below the app's own toolbar")
    assertEquals(BarsUnder(status = true, navigation = false), under(Rect(0f, 0f, 400f, 740f)), "above the app's own tab bar")
    assertEquals(BarsUnder(status = false, navigation = false), under(Rect(0f, 0f, 150f, 800f)), "a narrow pane")
    assertEquals(BarsUnder(status = false, navigation = false), under(Rect(400f, 0f, 800f, 800f)), "beside the window")
    assertEquals(BarsUnder(status = true, navigation = false), under(Rect(0f, 0f, 400f, 800f), Rect.Zero), "no navigation bar")
    assertEquals(BarsUnder(status = true, navigation = true), under(Rect(0f, 0f, 400f, 800f), Rect(0f, 0f, 48f, 0f)), "a bar on the right")
  }
}
