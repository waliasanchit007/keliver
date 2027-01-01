/*
 * KeliverPage (KeliverLine.kt) with no guest yet, on the iOS host's platform half: what it asks of the system bars for each look, and
 * that it takes its word back when it leaves. What a guest says is held by core composeui's SystemBarsTest; the two platforms' own
 * windows need a device.
 */
package @@PACKAGE@@

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class KeliverPageTest {
  private class Bars(var status: Boolean = true) : PlatformBars {
    val said = mutableListOf<Pair<Boolean?, Boolean?>>()

    override fun under(page: Rect) = BarsUnder(status, navigation = true)

    override fun icons(darkStatusIcons: Boolean?, darkNavigationIcons: Boolean?) {
      said += darkStatusIcons to darkNavigationIcons
    }
  }

  @Test
  fun theIconsSuitTheLookUntilThePageLeaves() = runComposeUiTest {
    val bars = Bars()
    var look by mutableStateOf<KeliverLook?>(KeliverLook.of("light"))
    setContent {
      CompositionLocalProvider(LocalPlatformBars provides bars) { look?.let { KeliverPage(it) {} } }
    }
    for ((name, dark) in listOf("light" to true, "dark" to false, "#FFE0B2" to true, "#102A43" to false)) {
      look = KeliverLook.of(name)
      waitForIdle()
      assertEquals<Pair<Boolean?, Boolean?>>(dark to dark, bars.said.last(), name)
    }
    look = null
    waitForIdle()
    assertEquals(null to null, bars.said.last())
  }

  @Test
  fun aBarThePageIsNotUnderAndAHostThatMustNotAreLeftAlone() = runComposeUiTest {
    val bars = Bars(status = false)
    var barIcons by mutableStateOf(true)
    setContent {
      CompositionLocalProvider(LocalPlatformBars provides bars) { KeliverPage(KeliverLook.of("light"), barIcons) {} }
    }
    waitForIdle()
    assertEquals<Pair<Boolean?, Boolean?>>(null to true, bars.said.last())
    barIcons = false
    waitForIdle()
    assertEquals(null to null, bars.said.last())
  }

  @Test
  fun theThemeHasTheLooksColours() = runComposeUiTest {
    val seen = mutableMapOf<String, Color>()
    var name by mutableStateOf("#FFE0B2")
    setContent {
      KeliverPage(KeliverLook.of(name)) { KeliverTheme { seen[name] = MaterialTheme.colorScheme.background } }
    }
    waitForIdle()
    name = "dark"
    waitForIdle()
    // Android's window before the first frame has the same two (android-res-host/values/keliver_look.xml).
    name = "light"
    waitForIdle()
    assertEquals(mapOf("#FFE0B2" to Color(0xFFFFE0B2), "dark" to Color(0xFF141218), "light" to Color(0xFFFEF7FF)), seen.toMap())
  }
}
