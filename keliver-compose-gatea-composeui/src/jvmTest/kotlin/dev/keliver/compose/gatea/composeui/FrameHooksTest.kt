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
package dev.keliver.compose.gatea.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.horizontalScroll
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.gatea.composeui.samples.guest.LongList as GuestLongList
import dev.keliver.compose.gatea.composeui.samples.guest.LongRow as GuestLongRow
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.ScrollOrigin
import dev.keliver.widget.TextLines
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * NF5 A4a (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 5, and 5.2): the generated renderers are the
 * recorder's `ScrollOrigin` and `TextLines`. Per scroller of the generated groups (`LazyColumn`,
 * `LazyRow`, a `verticalScroll` and a `horizontalScroll` modifier), scrolled by one pixel is not at
 * its origin, and back at 0 is; a position the guest set is not at the origin either. A drawn text
 * reports the lines it laid out, and nothing it has not laid out.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class)
class FrameHooksTest {
  // A guest's recomposer would outlive its test and show as pending work to a later test's frame checks.
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.show(content: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost { content() }.also { hosts += it }
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) } } }
    settle(host)
    return host
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(4) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun GuestOnHost.rootWidget() = root.widgets.single() as GeneratedWidget

  private fun ComposeUiTest.scrollBy(x: Float, y: Float) {
    onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(x, y) }
    waitForIdle()
  }

  private fun assertOneStep(host: GuestOnHost, test: ComposeUiTest, x: Float, y: Float, what: String) {
    val origin: ScrollOrigin = host.rootWidget()
    assertTrue(origin.atOrigin, "$what: at its origin before anything")
    test.scrollBy(x, y)
    assertFalse(origin.atOrigin, "$what: scrolled by a pixel blocks the write")
    test.scrollBy(-x, -y)
    assertTrue(origin.atOrigin, "$what: back at 0 is at its origin again")
  }

  @Test fun aLazyColumnScrolledByAPixel() = runComposeUiTest {
    val host = show { GuestLongList(GuestLazyListState(), count = 100) }
    assertOneStep(host, this, 0f, 1f, "LazyColumn")
  }

  @Test fun aLazyRowScrolledByAPixel() = runComposeUiTest {
    val host = show { GuestLongRow(GuestLazyListState(), count = 100) }
    assertOneStep(host, this, 1f, 0f, "LazyRow")
  }

  @Test fun aVerticalScrollModifierScrolledByAPixel() = runComposeUiTest {
    val host = show {
      Column(GuestModifier.size(200.guestDp, 100.guestDp).verticalScroll(rememberScrollState())) {
        repeat(20) { GuestText("line $it") }
      }
    }
    assertOneStep(host, this, 0f, 1f, "verticalScroll")
  }

  @Test fun aHorizontalScrollModifierScrolledByAPixel() = runComposeUiTest {
    val host = show {
      Row(GuestModifier.size(100.guestDp, 100.guestDp).horizontalScroll(rememberScrollState())) {
        repeat(20) { GuestText("column $it") }
      }
    }
    assertOneStep(host, this, 1f, 0f, "horizontalScroll")
  }

  @Test fun aPositionTheGuestSetIsNotTheOrigin() = runComposeUiTest {
    val lazy = show { GuestLongList(GuestLazyListState(firstVisibleItemIndex = 3), count = 100) }
    assertFalse(lazy.rootWidget().atOrigin, "a lazy list the guest started at item 3")

    val scroll = show {
      Column(GuestModifier.size(200.guestDp, 100.guestDp).verticalScroll(rememberScrollState(initial = 30))) {
        repeat(20) { GuestText("line $it") }
      }
    }
    assertFalse(scroll.rootWidget().atOrigin, "a scroll state the guest started at 30")
  }

  @Test fun aWidgetWithNoScrollerIsAtItsOrigin() = runComposeUiTest {
    val host = show { Column { GuestText("nothing scrolls here") } }
    assertTrue(host.rootWidget().atOrigin)
  }

  @Test fun aScrollerLeavingTheTreeIsForgotten() = runComposeUiTest {
    var scrollable by mutableStateOf(true)
    val host = show {
      val modifier = if (scrollable) GuestModifier.size(200.guestDp, 100.guestDp).verticalScroll(rememberScrollState(initial = 30)) else GuestModifier.size(200.guestDp, 100.guestDp)
      Column(modifier) { repeat(20) { GuestText("line $it") } }
    }
    assertFalse(host.rootWidget().atOrigin)

    scrollable = false
    settle(host)

    assertTrue(host.rootWidget().atOrigin, "the modifier is gone, so is its state")
  }

  @Test fun aDrawnTextReportsItsLinesAndNothingItHasNotLaidOut() = runComposeUiTest {
    val text = ComposeUiGenText2()
    text.text("The quick brown fox jumps over the lazy dog and keeps running through the field")
    var width by mutableStateOf(120.dp)
    setContent { Box(Modifier.size(width, 200.dp)) { text.value(Modifier) } }
    waitForIdle()

    val lines = (text as TextLines).lines(1)
    assertNotNull(lines)
    assertEquals(1, lines.size, "one string")
    val laidOut = lines.single()
    assertTrue(laidOut.size >= 3, "a narrow box wraps: $laidOut")
    for (line in laidOut) {
      assertTrue(line.characterCount > 0 && line.widthPx > 0f, "$line")
      assertTrue(line.placeholderChars in 1..line.characterCount, "$line")
    }
    assertEquals(
      text.run { "The quick brown fox jumps over the lazy dog and keeps running through the field".length },
      laidOut.sumOf { it.characterCount },
      "the lines hold every character",
    )

    // A text the widget now holds but has not laid out yet: no answer, so the write is blocked.
    runOnIdle { text.text("Another text") }
    assertNull((text as TextLines).lines(1), "the layout is of another string")
    waitForIdle()
    assertEquals(1, (text as TextLines).lines(1)!!.single().size)

    // A property it does not draw as text (there is none on Text), and a tag it does not have.
    assertNull((text as TextLines).lines(99))
  }

  @Test fun aTextThatIsNotLaidOutHasNoLines() {
    val text = ComposeUiGenText2()
    text.text("never composed")
    assertNull((text as TextLines).lines(1))
  }

  @Test fun aStringThatIsNotDrawnAnswersWithItsOwnLineLengths() {
    val lines = plainTextLines("a description\nof two lines")
    assertEquals(1, lines.size)
    assertEquals(listOf(13, 12), lines.single().map { it.characterCount })
    assertEquals(listOf(13, 12), lines.single().map { it.placeholderChars })
    assertEquals(emptyList(), plainTextLines(null))
  }
}
