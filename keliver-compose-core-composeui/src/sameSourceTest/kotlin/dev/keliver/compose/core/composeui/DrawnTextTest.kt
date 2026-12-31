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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.themedraw.guest.DrawnTextPanel as GuestDrawnTextPanel
import dev.keliver.compose.core.composeui.themedraw.guest.LocalStylePanel as GuestLocalStylePanel
import dev.keliver.compose.core.composeui.themedraw.guest.SlotStylePanel as GuestSlotStylePanel
import dev.keliver.compose.core.composeui.themedraw.native.DrawnTextPanel as NativeDrawnTextPanel
import dev.keliver.compose.core.composeui.themedraw.native.LocalStylePanel as NativeLocalStylePanel
import dev.keliver.compose.core.composeui.themedraw.native.SlotStylePanel as NativeSlotStylePanel
import dev.keliver.compose.ui.text.font.FontFamily as GuestFontFamily
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A text drawn in a `Canvas` with a font: one the host registered, the host theme's own, a generic one, and a line height style. The
 * guest's pixels equal Compose's, and they follow the theme when its font changes.
 */
class DrawnTextTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @BeforeTest fun register() {
    HostResources.clear()
    HostResources.registerFontFamily("Brand", FontFamily.Monospace)
  }

  @AfterTest fun closeGuests() {
    HostResources.clear()
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(8) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun typography(font: FontFamily): Typography = Typography().let { it.copy(labelSmall = it.labelSmall.copy(fontFamily = font)) }

  /** The labels under a theme with one font, then under the same theme with another. [native]: the brand's font; null draws the guest. */
  private fun pictures(native: FontFamily?): Pair<ImageBitmap, ImageBitmap> {
    var before: ImageBitmap? = null
    var after: ImageBitmap? = null
    runComposeUiTest {
      val flow = MutableStateFlow(UiConfiguration())
      val host = if (native == null) {
        guestOnHost(uiConfigurations = flow) {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) {
            GuestDrawnTextPanel(GuestFontFamily.named("Brand"))
          }
        }.also { hosts += it }
      } else {
        null
      }
      var typography by mutableStateOf(typography(FontFamily.Monospace))
      setContent {
        MaterialTheme(typography = typography) {
          val snapshot = themeSnapshot()
          SideEffect { flow.value = UiConfiguration(theme = snapshot) }
          Box(Modifier.size(120.dp, 150.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeDrawnTextPanel(native!!)
          }
        }
      }
      settle(host)
      before = onNodeWithTag("slot").captureToImage()
      typography = typography(FontFamily.Serif)
      settle(host)
      after = onNodeWithTag("slot").captureToImage()
    }
    return before!! to after!!
  }

  @Test fun aFontInADrawnTextIsTheHostsAndFollowsTheTheme() {
    val native = pictures(native = FontFamily.Monospace)
    val guest = pictures(native = null)
    val withoutTheBrand = pictures(native = FontFamily.Default)
    saveImage("drawn-text/native-before.png", native.first)
    saveImage("drawn-text/guest-before.png", guest.first)
    saveImage("drawn-text/native-after.png", native.second)
    saveImage("drawn-text/guest-after.png", guest.second)
    assertNotEquals(0, differingPixels(native.first, withoutTheBrand.first, "drawn-text/diff-brand.png"), "the brand's font is visible in the picture")
    assertNotEquals(0, differingPixels(native.first, native.second, "drawn-text/diff-change.png"), "the theme's font is visible in the picture")
    assertEquals(0, differingPixels(native.first, guest.first, "drawn-text/diff-before.png"), "pixels that differ from Compose")
    assertEquals(0, differingPixels(native.second, guest.second, "drawn-text/diff-after.png"), "after the theme's font changed: pixels that differ from Compose")
  }

  /** A theme with a font and sizes of its own, none of them Material's: each style is [size] or a little more or less. */
  private data class Look(val font: FontFamily, val size: Int) {
    val typography: Typography = Typography().let {
      it.copy(
        bodyLarge = it.bodyLarge.copy(fontFamily = font, fontSize = size.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontFamily = font, fontSize = (size + 5).sp),
        labelLarge = it.labelLarge.copy(fontFamily = font, fontSize = (size - 2).sp),
        labelSmall = it.labelSmall.copy(fontFamily = font, fontSize = (size + 2).sp),
      )
    }
  }

  /**
   * `LocalStylePanel` under two themes at once, then with the first theme changed. Both guests are in one process, where the theme sent
   * last is what every one of them knows. [sendsTheme]: false for a host without `keliver.themeSnapshot@1`.
   */
  private fun localStyles(guest: Boolean, sendsTheme: Boolean = true): Pair<ImageBitmap, ImageBitmap> {
    var before: ImageBitmap? = null
    var after: ImageBitmap? = null
    runComposeUiTest {
      val flows = List(2) { MutableStateFlow(UiConfiguration()) }
      val guests = if (guest) flows.map { flow -> guestOnHost(uiConfigurations = flow) { WithFeatures { GuestLocalStylePanel() } } } else emptyList()
      hosts += guests
      var looks by mutableStateOf(listOf(Look(FontFamily.Monospace, 13), Look(FontFamily.Serif, 20)))
      setContent {
        Column(Modifier.size(120.dp, 280.dp).testTag("slot")) {
          looks.forEachIndexed { i, look ->
            MaterialTheme(typography = look.typography) {
              val snapshot = themeSnapshot()
              SideEffect { if (sendsTheme) flows[i].value = UiConfiguration(theme = snapshot) }
              Box(Modifier.size(120.dp, 140.dp)) {
                if (guest) guests[i].root.Render(null) else NativeLocalStylePanel()
              }
            }
          }
        }
      }
      fun settleAll() = repeat(2) { if (guest) guests.forEach { settle(it) } else settle(null) }
      settleAll()
      before = onNodeWithTag("slot").captureToImage()
      looks = listOf(Look(FontFamily.Cursive, 17), looks[1])
      settleAll()
      after = onNodeWithTag("slot").captureToImage()
    }
    return before!! to after!!
  }

  private fun theLocalTextStyleIsTheOneOfItsPlace(sendsTheme: Boolean, name: String) {
    val native = localStyles(guest = false)
    val guest = localStyles(guest = true, sendsTheme)
    saveImage("drawn-text/$name-native-before.png", native.first)
    saveImage("drawn-text/$name-guest-before.png", guest.first)
    saveImage("drawn-text/$name-native-after.png", native.second)
    saveImage("drawn-text/$name-guest-after.png", guest.second)
    assertNotEquals(0, differingPixels(native.first, native.second, "drawn-text/$name-diff-change.png"), "the theme's change is visible in the picture")
    assertEquals(0, differingPixels(native.first, guest.first, "drawn-text/$name-diff-before.png"), "pixels that differ from Compose")
    assertEquals(0, differingPixels(native.second, guest.second, "drawn-text/$name-diff-after.png"), "after one theme changed: pixels that differ from Compose")
  }

  @Test fun theLocalTextStyleIsTheOneOfItsPlaceUnderEachOfTwoThemes() = theLocalTextStyleIsTheOneOfItsPlace(sendsTheme = true, "local")

  @Test fun theLocalTextStyleIsTheOneOfItsPlaceOnAHostThatSendsNoTheme() = theLocalTextStyleIsTheOneOfItsPlace(sendsTheme = false, "unsent")

  /** What the host tells the guest of its theme. The last: the theme just changed, or another host of the process sent its own later. */
  private enum class Told { ITS_THEME, NOTHING, ANOTHER_THEME }

  /** `SlotStylePanel` and its menu, which is in a window of its own. [told] null draws Compose's. */
  private fun slotStyles(told: Told?): Pair<ImageBitmap, ImageBitmap> {
    var panel: ImageBitmap? = null
    var menu: ImageBitmap? = null
    runComposeUiTest {
      val flow = MutableStateFlow(UiConfiguration())
      val host = told?.let { guestOnHost(uiConfigurations = flow) { WithFeatures { GuestSlotStylePanel() } }.also { hosts += it } }
      setContent {
        MaterialTheme { if (told == Told.ANOTHER_THEME) SendTheme { flow.value = it } }
        MaterialTheme(typography = Look(FontFamily.Serif, 17).typography) {
          if (told == Told.ITS_THEME) SendTheme { flow.value = it }
          Box(Modifier.size(160.dp, 260.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeSlotStylePanel()
          }
        }
      }
      settle(host)
      panel = onNodeWithTag("slot").captureToImage()
      menu = onNodeWithTag("menu", useUnmergedTree = true).captureToImage()
    }
    return panel!! to menu!!
  }

  @Test fun aTextDrawnInAWidgetsSlotIsInTheStyleTheHostGivesTheSlot() {
    val native = slotStyles(told = null)
    saveImage("drawn-text/slots-native.png", native.first)
    saveImage("drawn-text/menu-native.png", native.second)
    for (told in Told.entries) {
      val guest = slotStyles(told)
      saveImage("drawn-text/slots-$told.png", guest.first)
      saveImage("drawn-text/menu-$told.png", guest.second)
      assertEquals(0, differingPixels(native.first, guest.first, "drawn-text/slots-diff-$told.png"), "$told: pixels that differ from Compose")
      assertEquals(0, differingPixels(native.second, guest.second, "drawn-text/menu-diff-$told.png"), "$told, in the menu: pixels that differ from Compose")
    }
  }

  @Test fun onlyADebugHostThatDoesNotReadTheFontIsTold() {
    fun reports(vararg features: String): List<String> {
      val savedSink = AnimationMismatches.sink
      val said = mutableListOf<String>()
      AnimationMismatches.reset()
      AnimationMismatches.sink = { said += it }
      try {
        runComposeUiTest {
          val host = guestOnHost {
            WithFeatures(*features) {
              GuestDrawnTextPanel(GuestFontFamily.named("Brand"))
              GuestDrawnTextPanel(GuestFontFamily.named("Brand"))
            }
          }.also { hosts += it }
          setContent { MaterialTheme { host.root.Render(null) } }
          settle(host)
        }
      } finally {
        AnimationMismatches.sink = savedSink
        AnimationMismatches.reset()
      }
      return said.filter { KeliverHostFeatures.DRAWN_TEXT_1 in it }
    }
    val debugOf050 = reports(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.ANIMATION_AUDIT_1)
    assertEquals(1, debugOf050.count { "the font `Brand`" in it }, debugOf050.joinToString("\n"))
    assertEquals(1, debugOf050.count { "labelSmall" in it }, debugOf050.joinToString("\n"))
    assertEquals(emptyList(), reports(KeliverHostFeatures.RECORDED_DRAW_1), "a release build says nothing")
    assertEquals(
      emptyList(),
      reports(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.ANIMATION_AUDIT_1, KeliverHostFeatures.DRAWN_TEXT_1),
      "a host that reads them",
    )
  }
}

/** Tells the guest the theme of this place, as a host does. */
@Composable
private fun SendTheme(send: (UiConfiguration) -> Unit) {
  val snapshot = themeSnapshot()
  SideEffect { send(UiConfiguration(theme = snapshot)) }
}

@Composable
private fun WithFeatures(vararg features: String = arrayOf(KeliverHostFeatures.RECORDED_DRAW_1), content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalHostFeatures provides features.toSet(), content = content)
}
