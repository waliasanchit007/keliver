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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.activity.compose.BackHandler
import dev.keliver.android.content.res.Configuration
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.everyday.guest.EverydayPanel as GuestEverydayPanel
import dev.keliver.compose.core.composeui.everyday.native.EverydayPanel as NativeEverydayPanel
import dev.keliver.compose.foundation.isSystemInDarkTheme as guestIsSystemInDarkTheme
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.platform.LocalConfiguration
import dev.keliver.compose.ui.platform.LocalWindowInfo as GuestLocalWindowInfo
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.ui.Cancellable
import dev.keliver.ui.LayoutDirection as HostLayoutDirection
import dev.keliver.ui.Margin
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.Size as HostSize
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The everyday API that needs nothing new from the host (docs/COMPOSE_GENERATOR_DESIGN.md §47): `isSystemInDarkTheme()`,
 * `LocalLayoutDirection`, `LocalWindowInfo`, `contentColorFor`, the unit values, `absolutePadding`, `absoluteOffset`, `size(DpSize)`,
 * `drawText(textMeasurer, …)`. `everyday/guest/EverydayPanel.kt` differs from `everyday/native/EverydayPanel.kt` in its imports only,
 * and the guest's pixels equal Compose's, light and dark, left to right and right to left, at density 1 and 2.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, InternalComposeUiApi::class)
class EverydayApiTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  /** The host's configuration, made as `RedwoodContent` and `TreehouseContent` make it. */
  @Composable
  private fun hostConfiguration(): UiConfiguration {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    return UiConfiguration(
      darkMode = isSystemInDarkTheme(),
      viewportSize = HostSize((window.width / density.density).toDouble().dp, (window.height / density.density).toDouble().dp),
      density = density.density.toDouble(),
      layoutDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) HostLayoutDirection.Rtl else HostLayoutDirection.Ltr,
      theme = themeSnapshot(),
      fontScale = density.fontScale.toDouble(),
    )
  }

  private fun picture(guest: Boolean, dark: Boolean, direction: LayoutDirection, density: Float): ImageBitmap {
    var image: ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(WIDTH * density, HEIGHT * density), density = Density(density)) {
      val configurations = MutableStateFlow(UiConfiguration(density = density.toDouble()))
      val host = if (guest) {
        guestOnHost(uiConfigurations = configurations) {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { GuestEverydayPanel() }
        }.also { hosts += it }
      } else {
        null
      }
      setContent {
        CompositionLocalProvider(LocalSystemTheme provides if (dark) SystemTheme.Dark else SystemTheme.Light, LocalLayoutDirection provides direction) {
          MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            val configuration = hostConfiguration()
            SideEffect { configurations.value = configuration }
            Box(Modifier.fillMaxSize().testTag("slot")) {
              if (host != null) host.root.Render(null) else NativeEverydayPanel()
            }
          }
        }
      }
      settle(host)
      image = onNodeWithTag("slot").captureToImage()
    }
    return image!!
  }

  private fun compare(dark: Boolean, direction: LayoutDirection, density: Float): ImageBitmap {
    val name = "everyday/${if (dark) "dark" else "light"}-$direction-$density"
    val native = picture(guest = false, dark, direction, density)
    val guest = picture(guest = true, dark, direction, density)
    saveImage("$name-native.png", native)
    saveImage("$name-guest.png", guest)
    assertEquals(0, differingPixels(native, guest, "$name-diff.png"), "$name: pixels that differ between native Compose and the guest")
    return native
  }

  @Test fun thePanelIsTheSameNativelyAndAsAGuest() {
    val light = compare(dark = false, LayoutDirection.Ltr, 1f)
    val dark = compare(dark = true, LayoutDirection.Ltr, 1f)
    val rtl = compare(dark = false, LayoutDirection.Rtl, 1f)
    compare(dark = false, LayoutDirection.Rtl, 2f)
    // What is compared changes with what the host says: the comparison is not of one picture four times.
    assertNotEquals(light.toPixelMap().buffer.toList(), dark.toPixelMap().buffer.toList())
    assertNotEquals(light.toPixelMap().buffer.toList(), rtl.toPixelMap().buffer.toList())
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  private fun configuration(width: Int, height: Int, dark: Boolean = false, bottomInset: Int = 0) =
    UiConfiguration(darkMode = dark, viewportSize = HostSize(width.dp, height.dp), density = 2.0, fontScale = 1.5, safeAreaInsets = Margin(bottom = bottomInset.dp))

  /** As an app writes them: Compose's `current` of both is `@ReadOnlyComposable`, so these compile natively, and must in the guest. */
  @Composable
  @ReadOnlyComposable
  private fun isTablet(): Boolean = LocalConfiguration.current.screenWidthDp >= 600

  @Composable
  @ReadOnlyComposable
  private fun isWideWindow(): Boolean = GuestLocalWindowInfo.current.containerDpSize.width.value >= 600f

  /** Android's `LocalConfiguration` has no desktop twin to compare with: its numbers are the host's, and it follows a rotation. */
  @Test fun theConfigurationIsTheHostsSizeOrientationAndFontScale() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration(density = 2.0))
    val host = guestOnHost(uiConfigurations = flow) {
      GuestColumn {
        val configuration = LocalConfiguration.current
        val orientation = when (configuration.orientation) {
          Configuration.ORIENTATION_LANDSCAPE -> "landscape"
          Configuration.ORIENTATION_PORTRAIT -> "portrait"
          else -> "undefined"
        }
        GuestText("${configuration.screenWidthDp} ${configuration.screenHeightDp} ${configuration.fontScale} $orientation", modifier = GuestModifier.guestTestTag("text"))
        GuestText("${isTablet()} ${isWideWindow()}", modifier = GuestModifier.guestTestTag("tablet"))
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    // The host has not measured the content yet.
    assertEquals("0 0 1.0 undefined", textOf("text"))
    flow.value = configuration(360, 640)
    settle(host)
    assertEquals("360 640 1.5 portrait", textOf("text"))
    flow.value = configuration(640, 360)
    settle(host)
    assertEquals("640 360 1.5 landscape", textOf("text"))
    assertEquals("true true", textOf("tablet"))
  }

  /** A host that sends a configuration per frame (its insets, while the keyboard moves) does not compose these readers again. */
  @Test fun aReaderIsComposedAgainOnlyWhenWhatItReadsChanges() = runComposeUiTest {
    val flow = MutableStateFlow(configuration(360, 640))
    var darkReads = 0
    var windowReads = 0
    val host = guestOnHost(uiConfigurations = flow) {
      GuestColumn {
        DarkReader { darkReads++ }
        WindowReader { windowReads++ }
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    val darkBefore = darkReads
    val windowBefore = windowReads
    for (inset in 1..5) {
      flow.value = configuration(360, 640, bottomInset = inset * 20)
      settle(host)
    }
    assertEquals(darkBefore to windowBefore, darkReads to windowReads, "an inset change composed a reader of the dark mode or the window size")
    flow.value = configuration(360, 640, dark = true, bottomInset = 100)
    settle(host)
    assertEquals(darkBefore + 1 to windowBefore, darkReads to windowReads)
    assertEquals("true", textOf("dark"))
    flow.value = configuration(400, 640, dark = true, bottomInset = 100)
    settle(host)
    assertEquals(darkBefore + 1 to windowBefore + 1, darkReads to windowReads)
    assertEquals("800 x 1280", textOf("window"))
  }

  /** A host's back dispatcher, as `androidx.activity`'s: the last enabled callback added takes the press. */
  private class BackDispatcher : OnBackPressedDispatcher {
    private val callbacks = mutableListOf<OnBackPressedCallback>()

    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
      callbacks += onBackPressedCallback
      return object : Cancellable {
        override fun cancel() {
          callbacks -= onBackPressedCallback
        }
      }
    }

    /** Whether a guest took the press (else the app would close the screen). */
    fun press(): Boolean = callbacks.lastOrNull { it.isEnabled }?.also { it.handleOnBackPressed() } != null
  }

  /**
   * `androidx.activity.compose.BackHandler`, with its import changed (Android's own is not on the desktop, so there is no twin to
   * run): the last enabled handler composed wins, the newest lambda runs, a disabled or removed one does not take the press.
   */
  @Test fun theBackHandlerOfActivityComposeKeepsItsSemantics() = runComposeUiTest {
    val dispatcher = BackDispatcher()
    val log = mutableListOf<String>()
    var inner by mutableStateOf(true)
    var innerEnabled by mutableStateOf(true)
    var count by mutableStateOf(1)
    val host = guestOnHost(backDispatcher = dispatcher) {
      GuestColumn {
        BackHandler { log += "outer" }
        val n = count
        if (inner) BackHandler(enabled = innerEnabled) { log += "inner $n" }
        GuestText("$n")
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    fun press(): String {
      settle(host)
      log.clear()
      return if (dispatcher.press()) log.single() else "the app's"
    }
    assertEquals("inner 1", press())
    count = 2
    assertEquals("inner 2", press())
    innerEnabled = false
    assertEquals("outer", press())
    innerEnabled = true
    assertEquals("inner 2", press())
    inner = false
    assertEquals("outer", press())
  }

  @Composable
  private fun DarkReader(onCompose: () -> Unit) {
    val dark = guestIsSystemInDarkTheme()
    onCompose()
    GuestText("$dark", modifier = GuestModifier.guestTestTag("dark"))
  }

  @Composable
  private fun WindowReader(onCompose: () -> Unit) {
    val window = GuestLocalWindowInfo.current
    onCompose()
    GuestText("${window.containerSize}", modifier = GuestModifier.guestTestTag("window"))
  }

  private companion object {
    const val PUMPS = 8
    const val WIDTH = 400
    const val HEIGHT = 700
  }
}
