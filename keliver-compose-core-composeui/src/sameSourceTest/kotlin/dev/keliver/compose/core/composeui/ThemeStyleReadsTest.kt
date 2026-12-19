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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Shapes as GuestShapes
import dev.keliver.compose.material3.Surface as GuestSurface
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.Typography as GuestTypography
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.ui.unit.sp as guestSp
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * MS4-14d (docs/COMPOSE_GENERATOR_DESIGN.md §44.1, KNOWN_BUGS U65): a guest that reads a theme style or shape gets the host's
 * numbers, the same as native Compose, and a read never becomes an override: a copy of a reference still follows the host's
 * theme. The host's theme here is NOT Material 3's default (title medium is 30 sp, medium shape 20 dp), so a value that came
 * from a baseline or from the guest would show.
 */
@OptIn(ExperimentalTestApi::class)
class ThemeStyleReadsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private val hostTypography = Typography().copy(
    titleMedium = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = 0.5.sp, fontWeight = FontWeight.W600),
    bodyMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = 0.25.sp, fontWeight = FontWeight.W300),
  )
  private val hostShapes = Shapes(medium = RoundedCornerShape(20.dp))

  @Composable private fun HostTheme(content: @Composable () -> Unit) =
    MaterialTheme(typography = hostTypography, shapes = hostShapes, content = content)

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  @Test fun theReadsEqualNativesAndACopyStillFollowsTheHost() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration())
    val host = guestOnHost(uiConfigurations = flow) {
      GuestColumn {
        GuestText(readout(GuestTypography.titleMedium.fontSize.value, GuestTypography.titleMedium.lineHeight.value, GuestTypography.titleMedium.letterSpacing.value, GuestTypography.titleMedium.fontWeight?.weight ?: -1, GuestShapes.medium.topStart.dpOrNull()!!.value), modifier = GuestModifier.guestTestTag("reads"))
        // A copy of a reference: the colour is the only override. A read before the copy must not have become one.
        val copy = GuestTypography.bodyMedium.copy(color = GuestColor.Red)
        GuestText(readout(copy.fontSize.value, copy.lineHeight.value, copy.letterSpacing.value, copy.fontWeight?.weight ?: -1, 0f), style = copy, modifier = GuestModifier.guestTestTag("copy"))
      }
    }.also { hosts += it }
    setContent {
      HostTheme {
        val snapshot = themeSnapshot()
        SideEffect { flow.value = UiConfiguration(theme = snapshot) }
        host.root.Render(null)
      }
    }
    settle(host)

    val t = hostTypography.titleMedium
    val native = readout(t.fontSize.value, t.lineHeight.value, t.letterSpacing.value, t.fontWeight!!.weight, hostShapes.medium.topStart.toPx(Size(100f, 100f), Density(1f)))
    assertEquals(native, textOf("reads"), "the guest's reads against native Compose's")
    val b = hostTypography.bodyMedium
    assertEquals(readout(b.fontSize.value, b.lineHeight.value, b.letterSpacing.value, b.fontWeight!!.weight, 0f), textOf("copy"), "a copy keeps reading the host's value")
    assertEquals(30f, t.fontSize.value, "the test's theme is not the default")
  }

  @Test fun aCopyOfAReferenceDrawsLikeNativeCompose() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration())
    val host = guestOnHost(uiConfigurations = flow) {
      GuestColumn {
        GuestText("Title", style = GuestTypography.titleMedium.copy(color = GuestColor.Red))
        GuestText("Body", style = GuestTypography.bodyMedium.copy(color = GuestColor.Blue, letterSpacing = 1.guestSp))
        GuestText("Plain", style = GuestTypography.titleMedium)
      }
    }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      HostTheme {
        val snapshot = themeSnapshot()
        SideEffect { flow.value = UiConfiguration(theme = snapshot) }
        Box(Modifier.size(300.dp, 300.dp).testTag("slot")) {
          if (showGuest) {
            host.root.Render(null)
          } else {
            Column {
              Text("Title", style = MaterialTheme.typography.titleMedium.copy(color = Color.Red))
              Text("Body", style = MaterialTheme.typography.bodyMedium.copy(color = Color.Blue, letterSpacing = 1.sp))
              Text("Plain", style = MaterialTheme.typography.titleMedium)
            }
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    settle(host)
    val guest = onNodeWithTag("slot").captureToImage()
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-14d/style-copy-diff.png"), "pixels that differ between native Compose and the guest")
    // The picture is not blank: 30 sp red text was drawn.
    assertNotEquals(0, nonWhite(native))
  }

  /** A shape reference is a `CornerBasedShape` since 14d; the host must still resolve it by name, not build it from its (read) corners. */
  @Test fun aShapeReferenceStillDrawsTheHostsCorners() = runComposeUiTest {
    val flow = MutableStateFlow(UiConfiguration())
    val host = guestOnHost(uiConfigurations = flow) {
      GuestSurface(shape = GuestShapes.medium, color = GuestColor.Red, modifier = GuestModifier.guestSize(100.guestDp, 100.guestDp)) {}
    }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      HostTheme {
        val snapshot = themeSnapshot()
        SideEffect { flow.value = UiConfiguration(theme = snapshot) }
        Box(Modifier.size(120.dp, 120.dp).testTag("slot")) {
          if (showGuest) host.root.Render(null) else Surface(shape = MaterialTheme.shapes.medium, color = Color.Red, modifier = Modifier.size(100.dp, 100.dp)) {}
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    settle(host)
    val guest = onNodeWithTag("slot").captureToImage()
    assertEquals(0, differingPixels(native, guest, "ms4-14d/shape-ref-diff.png"), "pixels that differ between native Compose and the guest")
    // The 20 dp corner is really drawn (a square would have no transparent corner pixel).
    assertNotEquals(Color.Red, native.toPixelMap()[0, 0])
  }

  private fun nonWhite(image: ImageBitmap): Int {
    val map = image.toPixelMap()
    var n = 0
    for (y in 0 until image.height) for (x in 0 until image.width) if (map[x, y] != Color.White) n++
    return n
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  private fun readout(size: Float, line: Float, spacing: Float, weight: Int, corner: Float) = "size=$size line=$line spacing=$spacing weight=$weight corner=$corner"
}
