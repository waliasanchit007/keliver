/*
 * KeliverPage (KeliverLine.kt) with no guest yet, on the iOS host's platform half: what it asks of the system bars for each look, and
 * that it takes its word back when it leaves. What a guest says is held by core composeui's SystemBarsTest; the two platforms' own
 * windows need a device.
 */
package @@PACKAGE@@

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.Modifier as GuestModifier
import dev.keliver.compose.material3.lightColorScheme as guestColorScheme
import dev.keliver.compose.root.composeui.keliverComposeWidgetSystem
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class KeliverPageTest {
  private class Bars(var status: Boolean = true) : PlatformBars {
    val said = mutableListOf<Pair<Boolean?, Boolean?>>()

    override fun under(page: Rect?) = BarsUnder(status, navigation = true)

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

  /** A standalone Android host's window is the page's, so its first frame has the page's icons already. */
  @Test
  fun aPageThatIsUnderTheBarsSaysSoBeforeItIsLaidOut() = runComposeUiTest {
    val bars = Bars()
    setContent {
      CompositionLocalProvider(LocalPlatformBars provides bars) { KeliverPage(KeliverLook.of("light")) {} }
    }
    waitForIdle()
    assertEquals<List<Pair<Boolean?, Boolean?>>>(listOf(true to true), bars.said.distinct())
  }

  /**
   * A bundle that is already published, with a `MaterialTheme` and no `Surface` in it, on a phone with the other setting: its plain text
   * is readable on what the page shows, and so are the icons.
   */
  @Test
  fun aGuestsThemeWithoutASurfaceIsReadableOnEveryLook() = runComposeUiTest {
    val bars = Bars()
    var look by mutableStateOf("dark")
    var background by mutableStateOf(GuestColor.White)
    var text = Color.Unspecified
    setContent {
      CompositionLocalProvider(LocalPlatformBars provides bars) {
        KeliverPage(KeliverLook.of(look)) { KeliverTheme { GuestTheme(background) { text = LocalContentColor.current } } }
      }
    }
    for (aLook in listOf("dark", "light", "#102A43")) {
      for ((guest, page) in listOf(GuestColor.White to Color.White, GuestColor.Black to Color.Black)) {
        look = aLook
        background = guest
        waitForIdle()
        val name = "$page on $aLook"
        val image = onRoot().captureToImage().toPixelMap()
        assertEquals(page, image[image.width / 2, image.height / 2], name)
        assertEquals(page == Color.White, text.luminance() < 0.179f, "text on $name")
        val dark = page == Color.White
        assertEquals<Pair<Boolean?, Boolean?>>(dark to dark, bars.said.last(), "icons on $name")
      }
    }
  }

  /** What a guest's `MaterialTheme(colorScheme = …)` around [page] is on the host. */
  @Composable
  private fun GuestTheme(background: GuestColor, page: @Composable () -> Unit) {
    val theme = remember {
      keliverComposeWidgetSystem().KeliverComposeCore.ExtraThemeScope().apply {
        materialTheme(true)
        content.insert(
          0,
          object : Widget<@Composable (Modifier) -> Unit> {
            override val value: @Composable (Modifier) -> Unit = { page() }
            override var modifier: GuestModifier = GuestModifier
          },
        )
      }
    }
    SideEffect { theme.colorScheme(guestColorScheme(background = background)) }
    theme.value(Modifier)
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
