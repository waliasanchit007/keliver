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

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.MaterialTheme as GuestTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.luminance as guestLuminance
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.protocol.Change
import dev.keliver.protocol.PropertyChange
import dev.keliver.ui.ThemeSnapshot
import dev.keliver.ui.UiConfiguration
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * MS4-14 (docs/COMPOSE_GENERATOR_DESIGN.md §44): a guest that reads a theme value sees the host's, a host without the
 * snapshot reads the Material 3 baseline, and a theme switch recomposes only the scope that reads.
 */
@OptIn(ExperimentalTestApi::class, dev.keliver.compose.ExperimentalKeliverHostFeaturesApi::class)
class ThemeSnapshotTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  private fun assertClose(expected: Float, actual: String, what: String) {
    val a = actual.toFloat()
    assertTrue(abs(expected - a) < 1e-5f, "$what: host $expected, guest $a")
  }

  @Test fun aGuestReadsTheHostsColourAndItsLuminance() = runComposeUiTest {
    val dark = darkColorScheme()
    val flow = MutableStateFlow(UiConfiguration())
    val host = guestOnHost(uiConfigurations = flow) {
      Column {
        Text("${GuestTheme.colorScheme.primary.guestLuminance()}", modifier = Modifier.guestTestTag("primary"))
        Text("${GuestTheme.colorScheme.background.guestLuminance()}", modifier = Modifier.guestTestTag("background"))
        Text("${GuestTheme.colorScheme.onSurface.guestLuminance()}", modifier = Modifier.guestTestTag("onSurface"))
        Text("${GuestTheme.colorScheme.error.red}", modifier = Modifier.guestTestTag("errorRed"))
      }
    }.also { hosts += it }
    setContent {
      MaterialTheme(colorScheme = dark) {
        val snapshot = themeSnapshot()
        SideEffect { flow.value = UiConfiguration(darkMode = true, theme = snapshot) }
        host.root.Render(null)
      }
    }
    settle(host)
    assertClose(dark.primary.luminance(), textOf("primary"), "primary")
    assertClose(dark.background.luminance(), textOf("background"), "background")
    assertClose(dark.onSurface.luminance(), textOf("onSurface"), "onSurface")
    assertClose(dark.error.red, textOf("errorRed"), "error.red")
  }

  @Test fun aGuestOfAHostWithoutASnapshotReadsTheBaselineLightScheme() = runComposeUiTest {
    val light = lightColorScheme()
    val host = guestOnHost {
      Column {
        Text("${GuestTheme.colorScheme.primary.guestLuminance()}", modifier = Modifier.guestTestTag("primary"))
        Text("${GuestTheme.colorScheme.surfaceContainerHigh.guestLuminance()}", modifier = Modifier.guestTestTag("high"))
      }
    }.also { hosts += it }
    setContent { MaterialTheme(colorScheme = light) { host.root.Render(null) } }
    settle(host)
    assertClose(light.primary.luminance(), textOf("primary"), "primary")
    assertClose(light.surfaceContainerHigh.luminance(), textOf("high"), "surfaceContainerHigh")
  }

  @Test fun theBaselineTableIsMaterial3sLightScheme() = runComposeUiTest {
    var snapshot: ThemeSnapshot? = null
    setContent { MaterialTheme(colorScheme = lightColorScheme()) { snapshot = themeSnapshot() } }
    waitForIdle()
    val colors = snapshot!!.colors
    assertEquals(36, colors.keys.count { it.startsWith("colorScheme.") })
    val differing = ThemeSnapshot.Baseline.colors
      // The fixed roles are not sent when they are the baseline's: ThemeScopeTest compares them with lightColorScheme()'s.
      .filter { (name, argb) -> name != "LocalContentColor" && "Fixed" !in name && colors[name] != argb }
      .map { (name, argb) -> "$name baseline ${argb.toUInt().toString(16)}, Material3 ${colors[name]?.toUInt()?.toString(16)}" }
    assertEquals(emptyList(), differing)
  }

  @Test fun theSnapshotCarriesTypographyAndShapes() = runComposeUiTest {
    var snapshot: ThemeSnapshot? = null
    setContent { MaterialTheme { snapshot = themeSnapshot() } }
    waitForIdle()
    val s = snapshot!!
    assertEquals(15, s.textStyles.size)
    assertEquals(16f, s.textStyles["typography.titleMedium"]!!.fontSize)
    assertEquals(500, s.textStyles["typography.titleMedium"]!!.fontWeight)
    assertEquals(12f, s.shapes["shapes.medium"]!!.topStart)
  }

  /** The twelve fixed roles are sent only when a theme changes them: a guest reads the baseline for a name it was not sent. */
  @Test fun aFixedRoleIsSentOnlyWhenTheThemeChangesIt() = runComposeUiTest {
    var snapshot: ThemeSnapshot? = null
    setContent { MaterialTheme(colorScheme = lightColorScheme().copy(primaryFixed = androidx.compose.ui.graphics.Color.Red)) { snapshot = themeSnapshot() } }
    waitForIdle()
    assertEquals(mapOf("colorScheme.primaryFixed" to 0xFFFF0000.toInt()), snapshot!!.colors.filterKeys { "Fixed" in it })
  }

  @Test fun theFirstFrameReadsTheSnapshotTheHostBoundWith() = runComposeUiTest {
    val counts = ThemeCounts()
    val black = ThemeSnapshot(colors = mapOf("colorScheme.primary" to 0xFF000000.toInt()))
    val host = guestOnHost(uiConfigurations = MutableStateFlow(UiConfiguration(theme = black))) { Reads(counts) }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    assertEquals(1, counts.reads, "composed once, with the host's value from the start")
    assertClose(0f, textOf("reads"), "black primary")
  }

  /** The host sends the theme only when it changed (keliver-treehouse-host's ThemeOnceStateFlow): null keeps the last one. */
  @Test fun aConfigurationWithoutAThemeKeepsTheLastOne() = runComposeUiTest {
    val counts = ThemeCounts()
    val black = ThemeSnapshot(colors = mapOf("colorScheme.primary" to 0xFF000000.toInt()))
    val flow = MutableStateFlow(UiConfiguration(theme = black))
    val host = guestOnHost(uiConfigurations = flow) { Reads(counts) }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    flow.value = UiConfiguration(density = 2.0, theme = null)
    settle(host)
    assertEquals(1, counts.reads, "an unchanged theme recomposed the reader")
    assertClose(0f, textOf("reads"), "still black")
  }

  @Test fun aThemeSwitchRecomposesOnlyTheScopeThatReads() = runComposeUiTest {
    val counts = ThemeCounts()
    val flow = MutableStateFlow(UiConfiguration())
    val host = guestOnHost(uiConfigurations = flow) {
      Column {
        PassesReferences(counts)
        Reads(counts)
      }
    }.also { hosts += it }
    var scheme by mutableStateOf(lightColorScheme())
    setContent {
      MaterialTheme(colorScheme = scheme) {
        val snapshot = themeSnapshot()
        SideEffect { flow.value = UiConfiguration(darkMode = scheme.background.luminance() < 0.5f, theme = snapshot) }
        host.root.Render(null)
      }
    }
    settle(host)
    // This guest was created before the host's first snapshot arrived, so its reader recomposed once for it.
    assertEquals(1, counts.passesReferences)
    val readsBefore = counts.reads
    assertClose(lightColorScheme().primary.luminance(), textOf("reads"), "light primary")

    // The host switches to dark: a new configuration with another snapshot.
    val batchesBefore = host.wire.size
    val dark = darkColorScheme()
    scheme = dark
    settle(host)

    assertEquals(1, counts.passesReferences, "a scope that only passes references recomposed")
    assertEquals(readsBefore + 1, counts.reads, "the reading scope recomposes exactly once")
    assertClose(dark.primary.luminance(), textOf("reads"), "dark primary")
    // On the wire the switch is one property change: the "reads" text. Nothing else (the Text of the scope that
    // only passes references, whose colour is the reference) was sent again.
    val sent = host.wire.drop(batchesBefore).flatMap {
      Json.decodeFromString(ListSerializer(Change.serializer()), it)
    }
    assertEquals(1, sent.size, "$sent")
    assertTrue(sent.single() is PropertyChange, "${sent.single()}")
  }

  /**
   * Two compositions of one guest runtime (a shown content and a hidden one; the iOS template keeps both): one closing
   * must not reset the theme the other reads (review of #447, H1).
   */
  @Test fun oneCompositionClosingKeepsTheOthersTheme() = runComposeUiTest {
    val darkScheme = darkColorScheme()
    val lightScheme = lightColorScheme()
    val countsA = ThemeCounts()
    val flowA = MutableStateFlow(UiConfiguration(darkMode = true, theme = themeSnapshotOf(darkScheme)))
    val flowB = MutableStateFlow(UiConfiguration(theme = themeSnapshotOf(lightScheme)))
    val a = guestOnHost(uiConfigurations = flowA) { Reads(countsA) }.also { hosts += it }
    val b = guestOnHost(uiConfigurations = flowB) { Reads(ThemeCounts()) }.also { hosts += it }
    setContent {
      MaterialTheme(colorScheme = darkScheme) {
        a.root.Render(null)
      }
    }
    settle(a)
    // B wrote last, so its value is the one a read sees now (last writer wins; documented).
    assertClose(lightScheme.primary.luminance(), textOf("reads"), "last writer")

    // B closes: A's own theme is the one that remains.
    b.close()
    settle(a)
    assertClose(darkScheme.primary.luminance(), textOf("reads"), "A's theme after B closed")

    // The last composition closing falls back to the baseline.
    a.close()
    assertEquals(ThemeSnapshot.Baseline, dev.keliver.compose.ThemeSnapshotState.current)
  }
}

private fun themeSnapshotOf(scheme: androidx.compose.material3.ColorScheme): ThemeSnapshot =
  ThemeSnapshot(colors = mapOf("colorScheme.primary" to scheme.primary.toArgb()))

/** How many times each guest scope's body ran. */
internal class ThemeCounts {
  var passesReferences = 0
  var reads = 0
}

@Composable
private fun PassesReferences(counts: ThemeCounts) {
  counts.passesReferences++
  Text("refs", color = GuestTheme.colorScheme.primary, modifier = Modifier.guestTestTag("refs"))
}

@Composable
private fun Reads(counts: ThemeCounts) {
  counts.reads++
  Text("${GuestTheme.colorScheme.primary.guestLuminance()}", modifier = Modifier.guestTestTag("reads"))
}
