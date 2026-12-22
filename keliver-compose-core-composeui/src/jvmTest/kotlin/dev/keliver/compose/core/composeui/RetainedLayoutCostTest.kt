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

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B4b: what the container costs an ordinary screen (no reveal anywhere): its layout passes, the entries it measures and
 * places, and the frames its reveal loop asks for. The numbers were recorded on the container BEFORE B4b's drawing and are
 * pinned here unchanged: an app without reveals pays nothing for them.
 */
@OptIn(ExperimentalTestApi::class)
class RetainedLayoutCostTest {
  @Test
  fun aGuestThatDeclaresNoStatePaysTheSameLayoutAsBefore() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("list")
    host.content("list", 1, "list")
    host.addEntry("detail")
    host.content("detail", 1, "detail 0")
    startHost(host)
    repeat(5) { n -> batch { host.probes.getValue("detail").text = "detail ${n + 1}" } }
    val c = host.container.counts
    println("COST legacy layouts=${c.layouts} measured=${c.measured} placed=${c.placed} frames=${c.framesAsked}")
    assertEquals(EXPECT_LEGACY, listOf(c.layouts, c.measured, c.placed, c.framesAsked))
  }

  @Test
  fun aGuestWithKindsAndAPreparedEntryPaysTheSameLayoutAsBefore() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list 0")
    startHost(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    repeat(5) { n -> batch { host.probes.getValue("list").text = "list ${n + 1}" } }
    val c = host.container.counts
    println("COST states layouts=${c.layouts} measured=${c.measured} placed=${c.placed} frames=${c.framesAsked}")
    assertEquals(EXPECT_STATES, listOf(c.layouts, c.measured, c.placed, c.framesAsked))
  }

  private companion object {
    // layouts, measured, placed, framesAsked
    val EXPECT_LEGACY = listOf(1, 1, 1, 0)
    val EXPECT_STATES = listOf(2, 3, 2, 0)
  }
}
