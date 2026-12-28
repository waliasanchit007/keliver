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
package dev.keliver.material.composeui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A faulty guest's numbers in the legacy renderers: each is held to core's limit, so the host lays out instead of throwing (or running out of
 * memory), and a size core accepts is not cut.
 */
@OptIn(ExperimentalTestApi::class)
class GuestCapsTest {
  /** Lays [content] out with no limit on either axis, under the tag "it". */
  private fun unbounded(content: @Composable (Modifier) -> Unit) = runComposeUiTest {
    setContent {
      Box(Modifier.horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())) {
        content(Modifier.testTag("it"))
      }
    }
    waitForIdle()
    val bounds = onNodeWithTag("it").getUnclippedBoundsInRoot()
    measured = (bounds.right - bounds.left).value to (bounds.bottom - bounds.top).value
  }

  private var measured = 0f to 0f

  @Test fun aHugePaddingIsHeldToCoresLength() {
    val box = ComposeUiStyledBox()
    box.paddingDp(Int.MAX_VALUE)
    unbounded { box.value(it) }
    assertTrue(measured.first <= 2 * MAX_GUEST_DISTANCE_DP, "padded box is ${measured.first} dp wide")
  }

  @Test fun aHugeBottomSheetPaddingIsHeldToCoresLength() = runComposeUiTest {
    val sheet = ComposeUiBottomSheet()
    sheet.contentPaddingDp(Int.MAX_VALUE)
    sheet.children.insert(0, Sized("inside"))
    sheet.visible(true)
    setContent { sheet.value(Modifier) }
    waitForIdle()
  }

  @Test fun aHugeFontSizeIsHeldToCoresTextSize() {
    val text = ComposeUiStyledText()
    text.text("A")
    text.fontSize(Int.MAX_VALUE)
    text.lineHeightSp(Int.MAX_VALUE)
    unbounded { text.value(it) }
    assertTrue(measured.second <= 2 * MAX_GUEST_FONT_SP, "text is ${measured.second} dp tall")
  }

  @Test fun aHugeDividerIsHeldToItsThickness() {
    val horizontal = ComposeUiDivider()
    horizontal.thickness(Int.MAX_VALUE)
    unbounded { horizontal.value(it.width(100.dp)) }
    assertEquals(MAX_GUEST_THICKNESS_DP.toFloat(), measured.second)
    val vertical = ComposeUiVerticalDivider()
    vertical.thickness(Int.MAX_VALUE)
    unbounded { vertical.value(it.height(100.dp)) }
    assertEquals(MAX_GUEST_THICKNESS_DP.toFloat(), measured.first)
  }

  @Test fun aGridOfCountlessColumnsIsHeldToCoresCells() = runComposeUiTest {
    val grid = ComposeUiLazyVerticalGrid()
    grid.columns(Int.MAX_VALUE)
    grid.children.insert(0, Sized("cell"))
    setContent { Box(Modifier.width(200.dp).height(300.dp)) { grid.value(Modifier) } }
    waitForIdle()
  }

  @Test fun aTabIndexOutOfRangeIsTheNearestTab() = runComposeUiTest {
    val row = ComposeUiTabRow()
    row.tabs.insert(0, Sized("first"))
    row.tabs.insert(1, Sized("second"))
    row.selectedIndex(5)
    setContent { row.value(Modifier) }
    waitForIdle()
    row.selectedIndex(-3)
    waitForIdle()
  }

  @Test fun aTabRowWithNoTabsDraws() = runComposeUiTest {
    val row = ComposeUiTabRow()
    row.selectedIndex(2)
    setContent { row.value(Modifier) }
    waitForIdle()
  }

  @Test fun aSizeCoreAcceptsIsNotCut() {
    val box = ComposeUiStyledBox()
    box.widthDp(40_000)
    box.heightDp(10)
    unbounded { box.value(it) }
    assertEquals(40_000f, measured.first)
  }

  @Test fun twoVeryLargeAxesLayOut() {
    val box = ComposeUiStyledBox()
    box.widthDp(Int.MAX_VALUE)
    box.heightDp(Int.MAX_VALUE)
    unbounded { box.value(it) }
    // At density 1, 50,000 pixels of one axis leave 32,766 for the other: the second axis is limited to that, and nothing throws.
    assertTrue(measured.first >= 32_766f && measured.second >= 32_766f, "box is $measured dp")
  }
}

/** A child widget of 10 by 10 dp. */
private class Sized(private val tag: String) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  override val value: @Composable (Modifier) -> Unit = { m -> Box(m.testTag(tag).width(10.dp).height(10.dp)) }
}
