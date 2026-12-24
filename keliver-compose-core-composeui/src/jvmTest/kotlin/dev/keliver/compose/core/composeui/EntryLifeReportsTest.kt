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

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraEntryKind
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B2 (SHOW_BEFORE_COMPUTE.md 3.3, M6): the container reports every entry it keeps parked or disposed, a screen without a kind
 * included, as `nav.parked(kind)` and `nav.disposed(kind, detail)` on the host's reports. No test reads a real clock.
 */
@OptIn(ExperimentalTestApi::class)
class EntryLifeReportsTest {
  private val box = 200.dp to 100.dp
  private val heard = mutableListOf<Triple<String, String, String?>>()

  private fun r(name: String, kind: String, detail: String?) = Triple(name, kind, detail)

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  private fun kindOf(id: String): KeliverModifier = KeliverModifier.then(
    object : ExtraEntryKind {
      override val kind = id
    },
  )

  /** `list` (no kind) shown; `detail`, a kind's entry, prepared. */
  private fun ComposeUiTest.begin(provide: Boolean = true): DrawHost {
    mainClock.autoAdvance = false
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.entry("detail").modifier = kindOf("detail")
    host.content("detail", 1, "shell", box)
    startHost(host, androidx.compose.ui.Modifier.size(200.dp)) { inner ->
      if (provide) {
        ProvideRevealReports(onReport = { n, k, d -> heard += Triple(n, k, d) }) { inner() }
      } else {
        inner()
      }
    }
    frame(3)
    return host
  }

  @Test
  fun aKindsEntryPoppedAndKeptIsParkedOnceAndBindingItAgainIsNotAPark() = runComposeUiTest {
    val host = begin()
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) } // the bind
    frame(2)
    assertEquals(emptyList(), heard, "a bind is neither")
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 3) } // the pop's park
    frame(2)
    assertEquals(listOf(r("nav.parked", "detail", null)), heard)
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 4) } // item 8
    frame(2)
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 5) }
    frame(2)
    assertEquals(2, heard.count { it.first == "nav.parked" })
    assertEquals(0, heard.count { it.first == "nav.disposed" })
  }

  @Test
  fun aKindsEntryRemovedWhileShownIsRemovedShownAndWhilePreparedIsDropped() = runComposeUiTest {
    val host = begin()
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
    frame(2)
    batch { host.removeEntry("detail") } // the park check failed: the guest disposed it at the pop
    frame(2)
    assertEquals(listOf(r("nav.disposed", "detail", "removedShown")), heard)

    heard.clear()
    batch {
      host.addEntry("detail2", ENTRY_STATE_PREPARED, 1)
      host.entry("detail2").modifier = kindOf("detail")
      host.content("detail2", 1, "shell", box)
    }
    frame(2)
    batch { host.removeEntry("detail2") } // memory pressure, background, discard
    frame(2)
    assertEquals(listOf(r("nav.disposed", "detail", "dropped")), heard)
  }

  @Test
  fun aScreenWithoutAKindIsCountedDisposedAtEveryPop() = runComposeUiTest {
    val host = begin()
    batch {
      host.addEntry("plain", ENTRY_STATE_SHOWN, 2)
      host.content("plain", 2, "plain", box)
    }
    frame(2)
    batch { host.removeEntry("plain") }
    frame(2)
    assertEquals(listOf(r("nav.disposed", "", "popped")), heard)
  }

  @Test
  fun aGuestThatDeclaresNoStatesIsCountedToo() = runComposeUiTest {
    mainClock.autoAdvance = false
    val host = DrawHost()
    host.addEntry("a")
    host.content("a", 0, "a", box)
    startHost(host, androidx.compose.ui.Modifier.size(200.dp)) { inner ->
      ProvideRevealReports(onReport = { n, k, d -> heard += Triple(n, k, d) }) { inner() }
    }
    frame(3)
    batch {
      host.addEntry("b")
      host.content("b", 0, "b", box)
    }
    frame(2)
    batch { host.removeEntry("b") }
    frame(2)
    assertEquals(listOf(r("nav.disposed", "", "popped")), heard)
  }

  @Test
  fun aHostThatProvidesNoReportsWatchesNothingAndDrawsTheSame() = runComposeUiTest {
    val host = begin(provide = false)
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
    frame(2)
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 3) }
    frame(2)
    batch { host.removeEntry("detail") }
    frame(2)
    assertEquals(emptyList(), heard)
  }
}
