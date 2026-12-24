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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.themescope.guest.AppTheme as GuestAppTheme
import dev.keliver.compose.core.composeui.themescope.guest.CapturedDefaultsPanel as GuestCapturedDefaultsPanel
import dev.keliver.compose.core.composeui.themescope.guest.CapturedInDialogPanel as GuestCapturedInDialogPanel
import dev.keliver.compose.core.composeui.themescope.guest.CapturedInDrawingPanel as GuestCapturedInDrawingPanel
import dev.keliver.compose.core.composeui.themescope.guest.CapturedInHolderPanel as GuestCapturedInHolderPanel
import dev.keliver.compose.core.composeui.themescope.guest.CapturedInMenuPanel as GuestCapturedInMenuPanel
import dev.keliver.compose.core.composeui.themescope.guest.CapturedInScopesPanel as GuestCapturedInScopesPanel
import dev.keliver.compose.core.composeui.themescope.guest.CapturedInSlotsPanel as GuestCapturedInSlotsPanel
import dev.keliver.compose.core.composeui.themescope.guest.DialogPanel as GuestDialogPanel
import dev.keliver.compose.core.composeui.themescope.guest.ListPanel as GuestListPanel
import dev.keliver.compose.core.composeui.themescope.guest.LocalsPanel as GuestLocalsPanel
import dev.keliver.compose.core.composeui.themescope.guest.NestedPanel as GuestNestedPanel
import dev.keliver.compose.core.composeui.themescope.guest.ReadsPanel as GuestReadsPanel
import dev.keliver.compose.core.composeui.themescope.guest.SheetPanel as GuestSheetPanel
import dev.keliver.compose.core.composeui.themescope.guest.SnackbarPanel as GuestSnackbarPanel
import dev.keliver.compose.core.composeui.themescope.guest.ThemedPanel as GuestThemedPanel
import dev.keliver.compose.core.composeui.themescope.guest.TooltipPanel as GuestTooltipPanel
import dev.keliver.compose.core.composeui.themescope.guest.WeightPanel as GuestWeightPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedDefaultsPanel as NativeCapturedDefaultsPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedInDialogPanel as NativeCapturedInDialogPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedInDrawingPanel as NativeCapturedInDrawingPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedInHolderPanel as NativeCapturedInHolderPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedInMenuPanel as NativeCapturedInMenuPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedInScopesPanel as NativeCapturedInScopesPanel
import dev.keliver.compose.core.composeui.themescope.native.CapturedInSlotsPanel as NativeCapturedInSlotsPanel
import dev.keliver.compose.core.composeui.themescope.native.DialogPanel as NativeDialogPanel
import dev.keliver.compose.core.composeui.themescope.native.ListPanel as NativeListPanel
import dev.keliver.compose.core.composeui.themescope.native.LocalsPanel as NativeLocalsPanel
import dev.keliver.compose.core.composeui.themescope.native.NestedPanel as NativeNestedPanel
import dev.keliver.compose.core.composeui.themescope.native.ReadsPanel as NativeReadsPanel
import dev.keliver.compose.core.composeui.themescope.native.SheetPanel as NativeSheetPanel
import dev.keliver.compose.core.composeui.themescope.native.SnackbarPanel as NativeSnackbarPanel
import dev.keliver.compose.core.composeui.themescope.native.ThemedPanel as NativeThemedPanel
import dev.keliver.compose.core.composeui.themescope.native.TooltipPanel as NativeTooltipPanel
import dev.keliver.compose.core.composeui.themescope.native.WeightPanel as NativeWeightPanel
import dev.keliver.compose.material3.LocalContentColor as GuestLocalContentColor
import dev.keliver.compose.material3.MaterialTheme as GuestTheme
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.Typography as GuestTypography
import dev.keliver.compose.material3.contentColorFor as guestContentColorFor
import dev.keliver.compose.material3.darkColorScheme as guestDarkColorScheme
import dev.keliver.compose.material3.lightColorScheme as guestLightColorScheme
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.PropertyChange
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A guest themes part of its screen as Compose does (docs/COMPOSE_GENERATOR_DESIGN.md §51): the panels of `themescope/guest` differ from
 * `themescope/native` in their imports only (`SameSourceFilesTest`) and draw the same pixels, under a host theme that is not Material's
 * default, before and after the guest switches its own scheme. And the other half: a screen that uses none of it sends nothing.
 */
class ThemeScopeTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  // A host theme unlike the default in every part, so a reference that resolved to a default would show.
  private val hostColors = lightColorScheme(primary = Color(0xFF3E2723), tertiary = Color(0xFF1565C0), surfaceContainerHighest = Color(0xFFE0F2F1))
  private val hostTypography = Typography(titleMedium = TextStyle(fontSize = 25.sp), bodyLarge = TextStyle(fontSize = 15.sp))
  private val hostShapes = Shapes(medium = RoundedCornerShape(20.dp))

  /** The whole scene (a dialog is a layer of its own), light and then dark, each after [frames] frames. */
  private fun pictures(guest: (@Composable (Boolean) -> Unit)?, frames: Int, native: @Composable (Boolean) -> Unit): Pair<ImageBitmap, ImageBitmap> {
    var light: ImageBitmap? = null
    var dark: ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(320f, 560f), density = Density(1f)) {
      mainClock.autoAdvance = false
      var isDark by mutableStateOf(false)
      val flow = MutableStateFlow(UiConfiguration())
      val host = guest?.let { panel ->
        guestOnHost(uiConfigurations = flow) {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { panel(isDark) }
        }.also { hosts += it }
      }
      setContent {
        MaterialTheme(colorScheme = hostColors, typography = hostTypography, shapes = hostShapes) {
          val snapshot = themeSnapshot()
          SideEffect { flow.value = UiConfiguration(theme = snapshot) }
          Box(Modifier.size(320.dp, 560.dp)) { if (host != null) host.root.Render(null) else native(isDark) }
        }
      }
      fun settle() = repeat(frames) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
        waitForIdle()
      }
      settle()
      light = captureToImage()
      isDark = true
      settle()
      dark = captureToImage()
    }
    return light!! to dark!!
  }

  private fun same(name: String, guest: @Composable (Boolean) -> Unit, native: @Composable (Boolean) -> Unit, frames: Int = SETTLE) {
    val expected = pictures(null, frames, native)
    val actual = pictures(guest, frames, native)
    saveImage("theme-scope/$name-native-light.png", expected.first)
    saveImage("theme-scope/$name-guest-light.png", actual.first)
    saveImage("theme-scope/$name-native-dark.png", expected.second)
    saveImage("theme-scope/$name-guest-dark.png", actual.second)
    assertNotEquals(0, differingPixels(expected.first, expected.second, "theme-scope/$name-change.png"), "$name: the scheme's change is visible in Compose")
    assertEquals(0, differingPixels(expected.first, actual.first, "theme-scope/$name-diff-light.png"), "$name, light: pixels that differ from Compose")
    assertEquals(0, differingPixels(expected.second, actual.second, "theme-scope/$name-diff-dark.png"), "$name, dark: pixels that differ from Compose")
  }

  @Test fun anAppsThemeDrawsAsInCompose() = same("themed", { GuestThemedPanel(it) }, { NativeThemedPanel(it) })

  @Test fun nestedThemesAndCapturedValuesDrawAsInCompose() = same("nested", { GuestNestedPanel(it) }, { NativeNestedPanel(it) })

  @Test fun providedLocalsDrawAsInCompose() = same("locals", { GuestLocalsPanel(it) }, { NativeLocalsPanel(it) })

  @Test fun aScopeAddsNoLayout() = same("weight", { GuestWeightPanel(it) }, { NativeWeightPanel(it) })

  @Test fun readsInAScopeAreTheScopes() = same("reads", { GuestReadsPanel(it) }, { NativeReadsPanel(it) })

  @Test fun aDialogInAScopeHasItsTheme() = same("dialog", { GuestDialogPanel(it) }, { NativeDialogPanel(it) })

  // What is read in one place and used in another is the value of where it was read (review of #605, BLOCKING 1).

  @Test fun aColourReadOutsideALibrarysSlotIsTheOutersInIt() = same("captured-slots", { GuestCapturedInSlotsPanel(it) }, { NativeCapturedInSlotsPanel(it) })

  @Test fun aColourReadOutsideAScopeIsTheOutersInIt() = same("captured-scopes", { GuestCapturedInScopesPanel(it) }, { NativeCapturedInScopesPanel(it) })

  @Test fun defaultsMadeOutsideAreTheOuters() = same("captured-defaults", { GuestCapturedDefaultsPanel(it) }, { NativeCapturedDefaultsPanel(it) })

  @Test fun aDialogDrawsWhatThePageRead() = same("captured-dialog", { GuestCapturedInDialogPanel(it) }, { NativeCapturedInDialogPanel(it) })

  @Test fun aMenuDrawsWhatThePageRead() = same("captured-menu", { GuestCapturedInMenuPanel(it) }, { NativeCapturedInMenuPanel(it) })

  @Test fun aHolderCarriesWhatAScopeProvided() = same("captured-holder", { GuestCapturedInHolderPanel(it) }, { NativeCapturedInHolderPanel(it) })

  @Test fun anAppsDrawingInASlotHasTheColoursItRead() = same("captured-drawing", { GuestCapturedInDrawingPanel(it) }, { NativeCapturedInDrawingPanel(it) })

  // What opens with an animation is compared when it is at rest.

  @Test fun aSheetInAScopeHasItsTheme() = same("sheet", { GuestSheetPanel(it) }, { NativeSheetPanel(it) }, frames = AT_REST)

  @Test fun aTooltipInAScopeHasItsTheme() = same("tooltip", { GuestTooltipPanel(it) }, { NativeTooltipPanel(it) }, frames = AT_REST)

  @Test fun aSnackbarInAScopeHasItsTheme() = same("snackbar", { GuestSnackbarPanel(it) }, { NativeSnackbarPanel(it) }, frames = AT_REST)

  @Test fun aListsItemsInAScopeHaveItsTheme() = same("list", { GuestListPanel(it) }, { NativeListPanel(it) }, frames = AT_REST)

  /** The baseline schemes, "on" colours and styles a guest holds are the ones of the Compose this library is built with. */
  @Test fun theGuestsDefaultsAreMaterials() = runComposeUiTest {
    val light = lightColorScheme()
    val dark = darkColorScheme()
    fun argb(colors: List<GuestColor>) = colors.map { it.argb }
    assertEquals(roles(light), argb(guestLightColorScheme().roles), "light")
    assertEquals(roles(dark), argb(guestDarkColorScheme().roles), "dark")
    for ((native, guest) in listOf(light to guestLightColorScheme(), dark to guestDarkColorScheme())) {
      for (c in roles(native).toSet() + 0x12345678) {
        val expected = native.contentColorFor(Color(c))
        val actual = guest.guestContentColorFor(GuestColor(c))
        assertEquals(expected.toArgb().takeIf { expected != Color.Unspecified }, actual.argb.takeIf { actual != GuestColor.Unspecified }, "contentColorFor(${c.toUInt().toString(16)})")
      }
    }
    fun numbers(s: TextStyle) = listOf(s.fontSize.value, s.lineHeight.value, s.letterSpacing.value, s.fontWeight?.weight?.toFloat())
    val t = Typography()
    assertEquals(
      listOf(
        t.displayLarge, t.displayMedium, t.displaySmall, t.headlineLarge, t.headlineMedium, t.headlineSmall, t.titleLarge, t.titleMedium,
        t.titleSmall, t.bodyLarge, t.bodyMedium, t.bodySmall, t.labelLarge, t.labelMedium, t.labelSmall,
      ).map(::numbers),
      GuestTypography().styles.map { listOf(it.fontSize.value, it.lineHeight.value, it.letterSpacing.value, it.fontWeight?.weight?.toFloat()) },
      "typography",
    )
    val s = Shapes()
    val g = dev.keliver.compose.material3.Shapes()
    assertEquals(
      listOf(s.extraSmall, s.small, s.medium, s.large, s.extraLarge).map { it.topStart.toPx(Size(100f, 100f), Density(1f)) },
      listOf(g.extraSmall, g.small, g.medium, g.large, g.extraLarge).map { it.topStart.dpOrNull()!!.value },
      "shapes",
    )
  }

  /** The scope's values are the guest's at its first composition: nothing was asked of the host. */
  @Test fun aReadInAScopeNeedsNoHost() {
    val read = mutableListOf<Any?>()
    guestOnHost {
      GuestAppTheme(dark = true) {
        read += GuestTheme.colorScheme.primary
        read += GuestTheme.typography.bodyLarge.fontSize.value
        read += GuestLocalContentColor.current.referenceName
      }
      read += GuestTheme.colorScheme.primary.referenceName
    }.also { hosts += it }
    assertEquals(listOf<Any?>(GuestColor(0xFF80CBC4), 18f, "LocalContentColor", "colorScheme.primary"), read)
  }

  /** Only what differs from the theme around a scope is sent, and only the property that changed is sent again. */
  @Test fun aScopeSendsWhatChanged() {
    var primary by mutableStateOf(GuestColor.Red)
    val host = guestOnHost {
      GuestTheme(colorScheme = GuestTheme.colorScheme.copy(primary = primary)) { GuestText("a") }
    }.also { hosts += it }
    val first = host.wire.single()
    assertEquals(1, host.created[THEME_SCOPE])
    assertTrue("""{"primary":4294901760}""" in first, first)
    primary = GuestColor.Blue
    host.pumpUntilSent()
    assertEquals(2, host.wire.size)
    assertTrue("""{"primary":4278190335}""" in host.wire[1], host.wire[1])
    val changes = Json.decodeFromString(ListSerializer(Change.serializer()), host.wire[1])
    assertTrue(changes.single() is PropertyChange, "one property, of the scope: ${host.wire[1]}")
  }

  /** The whole screen under its host's theme: no scope widget, and the reads and references of the wire it always had. */
  @Test fun aScreenThatThemesNothingSendsNothing() {
    val host = guestOnHost {
      GuestText("primary", color = GuestTheme.colorScheme.primary, style = GuestTheme.typography.titleMedium)
      GuestText("content", color = GuestLocalContentColor.current)
    }.also { hosts += it }
    assertEquals(null, host.created[THEME_SCOPE])
    val wire = host.wire.single()
    assertTrue("""{"ref":"colorScheme.primary"}""" in wire && """{"ref":"typography.titleMedium"}""" in wire && """{"ref":"LocalContentColor"}""" in wire, wire)
  }

  private fun GuestOnHost.pumpUntilSent() {
    val before = wire.size
    repeat(SETTLE) {
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
      if (wire.size == before) pump()
    }
  }

  private fun roles(s: ColorScheme): List<Int> = listOf(
    s.primary, s.onPrimary, s.primaryContainer, s.onPrimaryContainer, s.inversePrimary, s.secondary, s.onSecondary, s.secondaryContainer,
    s.onSecondaryContainer, s.tertiary, s.onTertiary, s.tertiaryContainer, s.onTertiaryContainer, s.background, s.onBackground, s.surface,
    s.onSurface, s.surfaceVariant, s.onSurfaceVariant, s.surfaceTint, s.inverseSurface, s.inverseOnSurface, s.error, s.onError,
    s.errorContainer, s.onErrorContainer, s.outline, s.outlineVariant, s.scrim, s.surfaceBright, s.surfaceDim, s.surfaceContainer,
    s.surfaceContainerHigh, s.surfaceContainerHighest, s.surfaceContainerLow, s.surfaceContainerLowest, s.primaryFixed, s.primaryFixedDim,
    s.onPrimaryFixed, s.onPrimaryFixedVariant, s.secondaryFixed, s.secondaryFixedDim, s.onSecondaryFixed, s.onSecondaryFixedVariant,
    s.tertiaryFixed, s.tertiaryFixedDim, s.onTertiaryFixed, s.onTertiaryFixedVariant,
  ).map { it.toArgb() }

  private companion object {
    const val SETTLE = 12
    const val AT_REST = 90
    const val THEME_SCOPE = CORE_WIRE_OFFSET + 511
  }
}
