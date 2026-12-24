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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.lazy.LazyColumn as GuestLazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.material3.PrimaryTabRow
import dev.keliver.compose.material3.RangeSlider
import dev.keliver.compose.material3.SecondaryTabRow
import dev.keliver.compose.material3.Tab
import dev.keliver.compose.material3.Text
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the host had to change in what a bundle sent is reported once, and a repeated lazy key is named. */
@OptIn(ExperimentalTestApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
class HostNamesWhatItChangedTest {
  private fun reportsOf(content: @Composable () -> Unit): List<String> {
    val reported = mutableListOf<String>()
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    try {
      runComposeUiTest {
        val host = guestOnHost { content() }
        try {
          setContent { MaterialTheme { host.root.Render(null) } }
          repeat(3) {
            waitForIdle()
            host.pump()
          }
          waitForIdle()
        } finally {
          host.close()
        }
      }
    } finally {
      GeneratedMismatches.sink = sink
      GeneratedMismatches.reset()
    }
    return reported
  }

  @Test fun aRepeatedKeyIsNamed() {
    val reported = reportsOf { GuestLazyColumn { items(listOf("user-7", "user-7"), key = { it }) { Text(it) } } }
    assertEquals(1, reported.size, reported.joinToString())
    assertTrue("'user-7'" in reported.single(), reported.single())
  }

  @Test fun aLongRepeatedKeyIsCut() {
    val long = "k".repeat(80) + "tail"
    val reported = reportsOf { GuestLazyColumn { items(listOf(long, long), key = { it }) { Text("a") } } }
    assertEquals(1, reported.size, reported.joinToString())
    assertTrue("'${"k".repeat(80)}'" in reported.single(), reported.single())
  }

  @Test fun aClampedRangeSliderIsReportedOnce() {
    assertEquals(emptyList(), reportsOf { RangeSlider(value = 0.2f..0.8f, onValueChange = {}) })
    val reported = reportsOf {
      RangeSlider(value = 5f..6f, onValueChange = {})
      RangeSlider(value = -6f..-5f, onValueChange = {})
    }
    assertEquals(1, reported.size, reported.joinToString())
    assertTrue("slider" in reported.single(), reported.single())
  }

  @Test fun aClampedTabIndexIsReportedOnce() {
    val tabs: @Composable () -> Unit = {
      Tab(selected = true, onClick = {}) { Text("a") }
      Tab(selected = false, onClick = {}) { Text("b") }
    }
    assertEquals(emptyList(), reportsOf { PrimaryTabRow(selectedTabIndex = 1) { tabs() } })
    val reported = reportsOf {
      PrimaryTabRow(selectedTabIndex = 5) { tabs() }
      SecondaryTabRow(selectedTabIndex = -1) { tabs() }
    }
    assertEquals(1, reported.size, reported.joinToString())
    assertTrue("tab" in reported.single(), reported.single())
  }

  /**
   * The list follows its first visible row by key. A later repeat that is that row keeps the key when the window grows up
   * to hold an earlier one, or the list would jump to the earlier row.
   */
  @Test fun aRepeatedKeyThatEntersTheWindowDoesNotMoveTheList() = runComposeUiTest {
    val window = ScopedChildren()
    var before by mutableIntStateOf(3)
    (listOf("s:a") + (4..12).map { "s:$it" }).forEachIndexed { i, key -> window.insert(i, row(key)) }
    val state = LazyListState(firstVisibleItemIndex = 3)
    val host = LazyHost(state)
    setContent { LazyColumn(Modifier.size(100.dp), state) { lazyWindow(window, before, 0, host) } }
    waitForIdle()
    assertEquals(3, state.firstVisibleItemIndex)
    runOnIdle {
      listOf("s:a", "s:1", "s:2").forEachIndexed { i, key -> window.insert(i, row(key)) }
      before = 0
    }
    waitForIdle()
    assertEquals(3, state.firstVisibleItemIndex)
  }

  private fun row(key: String): ComposeUiExtraLazyItem = ComposeUiExtraLazyItem().also {
    it.key(key)
    it.content.insert(0, Block())
  }

  /** A row of 20 dp, so that the list has somewhere to scroll. */
  private class Block : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: dev.keliver.Modifier = dev.keliver.Modifier
    override val value: @Composable (Modifier) -> Unit = { Box(it.height(20.dp).width(20.dp)) }
  }
}
