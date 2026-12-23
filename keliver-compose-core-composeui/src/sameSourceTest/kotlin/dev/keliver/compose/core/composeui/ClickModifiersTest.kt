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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.clickmodifiers.guest.ClicksPanel as GuestClicksPanel
import dev.keliver.compose.core.composeui.clickmodifiers.native.ClicksPanel as NativeClicksPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Clicks with a role, a label and no ripple (docs/COMPOSE_GENERATOR_DESIGN.md §46): `Modifier.clickable(onClickLabel, role)`, `clickable(interactionSource,
 * indication = null)`, and `role` on `selectable`, `toggleable` and `triStateToggleable`. `clickmodifiers/guest/ClicksPanel.kt` differs from
 * `clickmodifiers/native/ClicksPanel.kt` in its imports only. Compared with native Compose: the pixels (at rest and while pressed, which is
 * where a ripple would show), the semantics node of each element (role, label, state, the actions) and the events of a real tap.
 */
@OptIn(ExperimentalTestApi::class)
class ClickModifiersTest {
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

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(), content = content)
  }

  private companion object {
    const val PUMPS = 8
    const val DOUBLE_TAP_WAIT_MS = 600L
    val TAGS = listOf(
      "labelled", "plain", "noRipple", "withSource", "selectable", "toggleable", "tri", "selectableNoRipple",
      "combined", "comboClickOnly", "comboNoRipple", "toggleNoRipple", "triNoRipple", "disabled",
    )
  }

  /** Runs [block] on the native panel (host null) or on the guest's, inside a 200 x 130 slot. */
  private fun run(guest: Boolean, block: ComposeUiTest.(GuestOnHost?) -> Unit) = runComposeUiTest {
    val host = if (guest) guestOnHost { GuestClicksPanel() }.also { hosts += it } else null
    setContent {
      Theme {
        Box(Modifier.size(200.dp, 200.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeClicksPanel()
        }
      }
    }
    settle(host)
    block(host)
  }

  private fun ComposeUiTest.picture(): ImageBitmap = onNodeWithTag("slot").captureToImage()

  /** The semantics a screen reader and a test see of one element. */
  private fun ComposeUiTest.describe(tag: String): String {
    val c = onNodeWithTag(tag).fetchSemanticsNode().config
    return listOf(
      "role=${c.getOrNull(SemanticsProperties.Role)}",
      "selected=${c.getOrNull(SemanticsProperties.Selected)}",
      "toggle=${c.getOrNull(SemanticsProperties.ToggleableState)}",
      "disabled=${c.contains(SemanticsProperties.Disabled)}",
      "click=${c.getOrNull(SemanticsActions.OnClick)?.label}/${c.contains(SemanticsActions.OnClick)}",
      "long=${c.getOrNull(SemanticsActions.OnLongClick)?.label}/${c.contains(SemanticsActions.OnLongClick)}",
    ).joinToString(", ")
  }

  private fun ComposeUiTest.counts(): String = onNodeWithTag("counts").fetchSemanticsNode().config
    .getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

  @Test fun theRestingPixelsAreTheSame() {
    var native: ImageBitmap? = null
    run(false) { native = picture() }
    var guest: ImageBitmap? = null
    run(true) { guest = picture() }
    saveImage("click-modifiers/clicks-native.png", native!!)
    saveImage("click-modifiers/clicks-guest.png", guest!!)
    assertEquals(0, differingPixels(native!!, guest!!, "click-modifiers/clicks-diff.png"), "pixels that differ between native Compose and the guest")
  }

  @Test fun everyElementHasTheSemanticsNativeComposeGives() {
    val native = mutableMapOf<String, String>()
    run(false) { TAGS.forEach { native[it] = describe(it) } }
    val guest = mutableMapOf<String, String>()
    run(true) { TAGS.forEach { guest[it] = describe(it) } }
    for (tag in TAGS) assertEquals(native[tag], guest[tag], "semantics of $tag")
    // The values are Compose's, not only equal to each other: a label and a role did reach the node.
    assertEquals("role=Button, selected=null, toggle=null, disabled=false, click=Open details/true, long=null/false", guest["labelled"])
    assertEquals("role=Tab, selected=null, toggle=null, disabled=false, click=Pick/true, long=null/false", guest["withSource"])
    assertEquals("role=RadioButton, selected=false, toggle=null, disabled=false, click=null/true, long=null/false", guest["selectable"])
    assertEquals("role=Switch, selected=null, toggle=Off, disabled=false, click=null/true, long=null/false", guest["toggleable"])
    assertEquals("role=Checkbox, selected=null, toggle=Off, disabled=false, click=null/true, long=null/false", guest["tri"])
  }

  @Test fun aTapDoesWhatItDoesNatively() {
    fun taps(guest: Boolean): List<String> {
      val seen = mutableListOf<String>()
      run(guest) { host ->
        seen += "start: ${counts()}"
        for (tag in TAGS) {
          onNodeWithTag(tag).performClick()
          // `combinedClickable` with a double click waits for the double-tap timeout before it is a click.
          mainClock.advanceTimeBy(DOUBLE_TAP_WAIT_MS)
          settle(host)
          seen += "$tag: ${counts()} | ${describe(tag)}"
        }
      }
      return seen
    }
    val native = taps(false)
    val guest = taps(true)
    assertEquals(native, guest)
    assertNotEquals(guest.first().substringAfter(": "), guest.last().substringAfter(": ").substringBefore(" |"), "the taps changed state")
  }

  @Test fun aPressedElementWithNoIndicationShowsNoRipple() {
    fun pressed(guest: Boolean, tag: String): Pair<ImageBitmap, ImageBitmap> {
      lateinit var rest: ImageBitmap
      lateinit var down: ImageBitmap
      run(guest) { host ->
        rest = picture()
        onNodeWithTag(tag).performTouchInput { down(center) }
        mainClock.advanceTimeBy(300)
        settle(host)
        down = picture()
        onNodeWithTag(tag).performTouchInput { up() }
      }
      return rest to down
    }
    for (guest in listOf(false, true)) {
      val (rest, down) = pressed(guest, "noRipple")
      assertEquals(0, differingPixels(rest, down, "click-modifiers/noripple-diff.png"), "no ripple while pressed (guest=$guest)")
    }
    // The host's own indication still shows for a plain click, so the comparison above is not vacuous.
    val (rest, down) = pressed(true, "plain")
    assertNotEquals(0, differingPixels(rest, down, "click-modifiers/ripple-diff.png"), "a plain clickable draws its ripple")
    val (nativeRest, nativeDown) = pressed(false, "plain")
    assertEquals(differingPixels(nativeRest, nativeDown, "click-modifiers/ripple-native-diff.png") > 0, true)
  }

  @Test fun aRippleWithAThemeColourAndTheThemesIndicationLookAsTheyDoNatively() {
    for (tag in listOf("rippled", "themed")) {
      fun pressed(guest: Boolean): Pair<ImageBitmap, ImageBitmap> {
        lateinit var rest: ImageBitmap
        lateinit var down: ImageBitmap
        run(guest) { host ->
          rest = picture()
          onNodeWithTag(tag).performTouchInput { down(center) }
          mainClock.advanceTimeBy(300)
          settle(host)
          down = picture()
          onNodeWithTag(tag).performTouchInput { up() }
        }
        return rest to down
      }
      val (nativeRest, nativeDown) = pressed(false)
      val (_, guestDown) = pressed(true)
      assertNotEquals(0, differingPixels(nativeRest, nativeDown, "click-modifiers/$tag-native-diff.png"), "$tag draws while pressed")
      assertEquals(0, differingPixels(nativeDown, guestDown, "click-modifiers/$tag-diff.png"), "$tag pressed: native against the guest")
    }
  }

  @Test fun aLongPressAndADoubleTapReachTheirOwnHandlers() {
    fun gestures(guest: Boolean): List<String> {
      val seen = mutableListOf<String>()
      run(guest) { host ->
        fun step(label: String, tag: String, input: TouchInjectionScope.() -> Unit) {
          onNodeWithTag(tag).performTouchInput(input)
          // A click that may become a double click waits for the double-tap timeout before it is a click.
          mainClock.advanceTimeBy(DOUBLE_TAP_WAIT_MS)
          settle(host)
          seen += "$label: ${counts()}"
        }
        step("long press, all three handlers", "combined") { longClick() }
        step("double tap, all three handlers", "combined") { doubleClick() }
        step("tap, all three handlers", "combined") { click() }
        step("long press, click only", "comboClickOnly") { longClick() }
        step("double tap, click only", "comboClickOnly") { doubleClick() }
        step("long press, click and long click", "comboNoRipple") { longClick() }
        step("tap, click and long click", "comboNoRipple") { click() }
        step("double tap, click and long click", "comboNoRipple") { doubleClick() }
      }
      return seen
    }
    val native = gestures(false)
    val guest = gestures(true)
    assertEquals(native, guest)
    // Not only equal: each handler ran for its own gesture (the log is `L`ong, `D`ouble, `C`lick in the order they happened).
    assertTrue(guest[0].endsWith(" L 0 "), guest[0])
    assertTrue(" LD " in guest[1], guest[1])
    assertTrue(" LDC " in guest[2], guest[2])
  }

  /** Without `onDoubleClick` a tap is a click at once, as natively: no double-tap timeout is waited for. */
  @Test fun aSingleTapWithoutADoubleClickDoesNotWait() {
    fun clickedAt(guest: Boolean): String {
      var seen = ""
      run(guest) { host ->
        mainClock.autoAdvance = false
        onNodeWithTag("comboClickOnly").performTouchInput { click() }
        repeat(3) {
          host?.pump()
          mainClock.advanceTimeByFrame()
        }
        seen = counts()
        mainClock.autoAdvance = true
      }
      return seen
    }
    val native = clickedAt(false)
    assertEquals(native, clickedAt(true))
    // `counts labelled plain noRipple withSource selected on tri combined clickOnly comboNoRipple`: clickOnly is 1 after three frames.
    assertTrue(native.endsWith(" Off  1 "), native)
  }

  @Test fun anElementWithNoLongClickHasNoLongClickAction() {
    run(true) {
      assertEquals(
        "role=null, selected=null, toggle=null, disabled=false, click=null/true, long=null/false",
        describe("comboClickOnly"),
      )
      assertEquals(
        "role=Button, selected=null, toggle=null, disabled=false, click=Open/true, long=More/true",
        describe("combined"),
      )
    }
  }
}
