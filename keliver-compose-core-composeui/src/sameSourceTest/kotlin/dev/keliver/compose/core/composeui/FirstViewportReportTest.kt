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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as gdp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * U66 (MS4-33): the guest's answer to the host's FIRST viewport report when that report equals what the guest assumed for its first window
 * (the loading strategy sets `lastVisibleIndex` to the end of the preload on the first load), with nothing else recomposing the guest. Then the
 * report writes the values the guest already holds and invalidates nothing, while the first composition loaded one item (or page) less than
 * the host shows. A device host's first report is of that kind (the corpus's pager samples: `[0, 2, 0]`); the Skiko host first reports
 * `[0, 0, 0]`, before its items are laid out, which moves the window by itself, so the reports whose last index is 0 are not delivered here.
 * The corpus harness (`renderPair`) also sets the theme from a `SideEffect`, which recomposes the guest once, and hid the bug.
 * The guest is composed once, told nothing afterwards: the host's own report is the only thing that can move its window.
 */
class FirstViewportReportTest {
  private fun explicit(prefix: String) = guestCorpus.single { it.id.startsWith(prefix) && it.id.endsWith("#explicit") }

  private fun check(width: Int, height: Int, lastText: String, content: @Composable () -> Unit) = runComposeUiTest {
    val tap = EventTap()
    val host = guestOnHost(tap = tap, content = content)
    val deliver = tap.deliver
    tap.deliver = { event -> if (event.args.getOrNull(1)?.toString() != "0") deliver(event) }
    setContent {
      MaterialTheme {
        Box(Modifier.size(width.dp, height.dp)) { host.root.Render(null) }
      }
    }
    repeat(40) {
      mainClock.advanceTimeByFrame()
      host.pump(mainClock.currentTime * 1_000_000)
    }
    val text = host.wire.joinToString("\n")
    assertTrue("\"$lastText\"" in text, "the guest answered the host's report (${tap.sent}) with $lastText; its batches: ${host.wire.size}")
    assertEquals(1, host.wire.count { "\"$lastText\"" in it }, "$lastText crossed once")
    host.close()
  }

  /** A list whose window already covers what the host shows sends nothing more after the host's reports (and the fix does not loop). */
  @Test fun aCoveredReportSendsNoBatch() = runComposeUiTest {
    val tap = EventTap()
    val host = guestOnHost(tap = tap) {
      LazyColumn(GuestModifier.fillMaxSize()) {
        items(5, key = { it }) { index -> Text("Row $index", GuestModifier.height(40.gdp)) }
      }
    }
    setContent {
      MaterialTheme {
        Box(Modifier.size(360.dp, 640.dp)) { host.root.Render(null) }
      }
    }
    repeat(40) {
      mainClock.advanceTimeByFrame()
      host.pump(mainClock.currentTime * 1_000_000)
    }
    assertTrue(tap.sent.isNotEmpty(), "the host reported its viewport")
    assertEquals(1, host.wire.size, "the first batch held all five rows; the reports ${tap.sent} added none")
    host.close()
  }

  @Test fun aHorizontalPagerAnswersItsFirstReport() = check(360, 640, "Page 2") { explicit("HorizontalPager(").content() }

  @Test fun aVerticalPagerAnswersItsFirstReport() = check(360, 640, "Page 2") { explicit("VerticalPager(").content() }

  /** 16 rows of 40 dp fill 640 dp exactly: the host reports rows 0 to 15, the guest's assumed last visible index. */
  @Test fun aLazyColumnAnswersItsFirstReport() = check(360, 640, "Row 15") {
    LazyColumn(GuestModifier.fillMaxSize()) {
      items(100, key = { it }) { index -> Text("Row $index", GuestModifier.height(40.gdp)) }
    }
  }

  /** Four columns of 40 dp rows, 160 dp: items 0 to 15. */
  @Test fun aLazyGridAnswersItsFirstReport() = check(360, 160, "Cell 15") {
    LazyVerticalGrid(GridCells.Fixed(4), GuestModifier.fillMaxSize()) {
      items(600, key = { it }) { index -> Text("Cell $index", GuestModifier.height(40.gdp)) }
    }
  }
}
