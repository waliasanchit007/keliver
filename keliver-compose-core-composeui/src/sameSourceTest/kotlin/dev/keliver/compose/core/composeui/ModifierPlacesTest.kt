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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.composeui.modifierplaces.guest.AnimatedRowsPanel as GuestAnimatedRowsPanel
import dev.keliver.compose.core.composeui.modifierplaces.guest.FillParentPanel as GuestFillParentPanel
import dev.keliver.compose.core.composeui.modifierplaces.guest.ParentDataPanel as GuestParentDataPanel
import dev.keliver.compose.core.composeui.modifierplaces.native.AnimatedRowsPanel as NativeAnimatedRowsPanel
import dev.keliver.compose.core.composeui.modifierplaces.native.FillParentPanel as NativeFillParentPanel
import dev.keliver.compose.core.composeui.modifierplaces.native.ParentDataPanel as NativeParentDataPanel
import dev.keliver.compose.core.modifier.GenLazyItemScopeFillParentMaxWidth1
import dev.keliver.widget.Widget
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The modifiers a parent's scope gives, at their place among others (design §35, U52's M2): a guest draws what Compose draws.
 * `fillParentMaxWidth`, `Height` and `Size` measure where they stand, so the host applies them there; `weight`, `align`,
 * `alignByBaseline`, `matchParentSize` and `animateItem` only tell the parent something, so the host may apply them first.
 */
@OptIn(ExperimentalTestApi::class)
class ModifierPlacesTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** Native Compose and the guest, side by side. */
  private fun ComposeUiTest.mount(host: GuestOnHost, native: @Composable () -> Unit) {
    setContent {
      Row {
        Box(Modifier.size(200.dp, 240.dp).testTag("native")) { native() }
        Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
      }
    }
  }

  private fun ComposeUiTest.differing(name: String): Int {
    val native = onNodeWithTag("native").captureToImage()
    val guest = onNodeWithTag("guest").captureToImage()
    saveImage("modifier-places/$name-native.png", native)
    saveImage("modifier-places/$name-guest.png", guest)
    return differingPixels(native, guest, "modifier-places/$name-diff.png")
  }

  private fun compare(cases: List<String>, native: @Composable (String) -> Unit, guest: @Composable (String) -> Unit) {
    val differing = cases.associateWith { case ->
      var pixels = -1
      runComposeUiTest {
        val host = guestOnHost { guest(case) }.also { hosts += it }
        mount(host) { native(case) }
        repeat(8) {
          waitForIdle()
          host.pump()
        }
        waitForIdle()
        pixels = differing(case)
      }
      pixels
    }
    assertEquals(cases.associateWith { 0 }, differing, "pixels that differ between native Compose and the guest")
  }

  @Test fun fillParentMaxAppliesAtItsPlaceInAColumn() = compare(
    listOf(
      "column-padding-before-width",
      "column-padding-after-width",
      "column-padding-before-width-fraction",
      "column-background-before-width-fraction",
      "column-background-after-width-fraction",
      "column-padding-before-height-fraction",
      "column-padding-before-size-fraction",
    ),
    { NativeFillParentPanel(it) },
    { GuestFillParentPanel(it) },
  )

  @Test fun fillParentMaxAppliesAtItsPlaceInARow() = compare(
    listOf("row-padding-before-width-fraction", "row-padding-after-width-fraction", "row-background-before-height-fraction"),
    { NativeFillParentPanel(it) },
    { GuestFillParentPanel(it) },
  )

  @Test fun fillParentMaxFindsTheNearestItemsScope() = compare(
    listOf("column-nested-in-the-item", "row-inside-a-column"),
    { NativeFillParentPanel(it) },
    { GuestFillParentPanel(it) },
  )

  @Test fun whatOnlyTellsTheParentDrawsTheSameFromAnyPlace() = compare(
    listOf("row-weight", "column-weight", "row-align", "column-align", "box-align", "row-baseline", "box-match-parent", "box-align-and-match"),
    { NativeParentDataPanel(it) },
    { GuestParentDataPanel(it) },
  )

  @Test fun animateItemAfterOtherModifiersDrawsEveryFrameOfCompose() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = guestOnHost { GuestAnimatedRowsPanel(guestStep.value) }.also { hosts += it }
    fun pump() = host.pump(mainClock.currentTime * 1_000_000)
    mount(host) { NativeAnimatedRowsPanel(nativeStep.value) }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pump()
    }
    val frames = linkedMapOf("start" to differing("animate-start"))
    for (step in 1..3) {
      nativeStep.value = step
      guestStep.value = step
      Snapshot.sendApplyNotifications()
      pump()
      var elapsed = 0L
      for (ms in listOf(16L, 96L, 192L, 304L, 2_000L)) {
        mainClock.advanceTimeBy(ms - elapsed)
        elapsed = ms
        pump()
        frames["$step at $ms ms"] = differing("animate-$step-$ms")
      }
    }
    assertEquals(frames.mapValues { 0 }, frames.toMap(), "pixels that differ between native Compose and the guest, by frame")
  }

  /** A widget that is not generated (an app's own) never walks the chain, so it takes `fillParentMaxWidth` first, as it always did. */
  @Test fun aWidgetThatIsNotGeneratedStillFillsItsParent() = runComposeUiTest {
    val item = ScopedChildren()
    item.insert(0, OwnWidget(FillWidth))
    setContent {
      LazyColumn(Modifier.size(180.dp, 220.dp)) { item { item.Render(this) } }
    }
    onNodeWithTag("own").assertWidthIsEqualTo(90.dp)
  }

  private object FillWidth : GenLazyItemScopeFillParentMaxWidth1 {
    override val fraction = 0.5f
  }

  private class OwnWidget(override var modifier: KeliverModifier) : Widget<@Composable (Modifier) -> Unit> {
    override val value: @Composable (Modifier) -> Unit = { Box(it.testTag("own").height(20.dp).background(Color.Red)) }
  }
}
