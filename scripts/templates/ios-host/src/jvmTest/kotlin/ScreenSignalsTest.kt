package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals

/** A Keliver screen's signals on iOS (ScreenSignals.kt), driven as UIKit and the lifecycle would. */
class ScreenSignalsTest {
  private val heard = mutableListOf<String>()
  private val onShow = ScreenOnShow(onShown = { heard += "shown" }, onHidden = { heard += "hidden" })

  @Test
  fun `the app's background hides a screen whose lifecycle says nothing, and its return shows it`() {
    onShow.started()
    onShow.appInBackground()
    assertEquals(listOf("shown", "hidden"), heard)
    onShow.appInForeground()
    assertEquals(listOf("shown", "hidden", "shown"), heard)
  }

  @Test
  fun `each change is told once, whichever signal comes first`() {
    onShow.started()
    onShow.appInBackground()
    onShow.stopped()
    onShow.appInForeground()
    assertEquals(listOf("shown", "hidden"), heard, "the lifecycle stopped it, so the lifecycle starts it")
    onShow.started()
    assertEquals(listOf("shown", "hidden", "shown"), heard)
    onShow.stopped()
    onShow.appInBackground()
    onShow.started()
    onShow.appInForeground()
    assertEquals(listOf("shown", "hidden", "shown", "hidden", "shown"), heard)
  }

  @Test
  fun `a screen that was not on show stays hidden when the app returns`() {
    onShow.appInBackground()
    onShow.appInForeground()
    assertEquals(emptyList(), heard)
    onShow.started()
    onShow.stopped() // another tab
    onShow.appInBackground()
    onShow.appInForeground()
    assertEquals(listOf("shown", "hidden"), heard)
  }

  @Test
  fun `a close asked for after the screen went closes nothing`() {
    var closed = 0
    val here = ScreenClose { closed++ }
    here.ask()
    assertEquals(1, closed)
    val gone = ScreenClose { closed++ }
    gone.gone()
    gone.ask()
    assertEquals(1, closed)
  }
}
