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

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraEntryKind
import dev.keliver.compose.foundation.lazy.LazyListStateWire
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B2 (S1_USAGE, "Lists in a prepared entry"): a kept kind entry is parked, not disposed, and the host owns a list's scroll
 * state, so without a reset the next item would open at the previous item's position. At the park (the entry's declared epoch
 * changes) a kind entry's list starts again at the wire's initial position; an entry of no kind is never parked and is left alone.
 * Nothing here reads a clock.
 */
@OptIn(ExperimentalTestApi::class)
class EntryListResetTest {
  /** A guest list as the host builds it: the wire the guest sent (a fresh state, no command) through the real converter. */
  private class ListWidget(private val wire: LazyListStateWire) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    var state: LazyListState? = null
    var visitSeen: Int? = null
    override val value: @Composable (Modifier) -> Unit = { _ ->
      visitSeen = LocalEntryVisit.current
      val s = wire.toCompose()
      state = s
      LazyColumn(Modifier.size(200.dp, 100.dp), state = s) { items(50) { Text("Row $it", Modifier.height(40.dp)) } }
    }
  }

  private fun kindOf(id: String): KeliverModifier = KeliverModifier.then(
    object : ExtraEntryKind {
      override val kind = id
    },
  )

  private fun DrawHost.listEntry(
    key: String,
    state: Int,
    epoch: Int,
    kind: String?,
    wire: LazyListStateWire = LazyListStateWire(0, 0, null),
  ): ListWidget {
    addEntry(key, state, epoch)
    if (kind != null) entry(key).modifier = kindOf(kind)
    val root = ComposeUiExtraContentEpoch()
    root.epoch(epoch)
    val list = ListWidget(wire)
    root.content.insert(0, list)
    entry(key).content.insert(0, root)
    return list
  }

  private fun DrawHost.move(key: String, state: Int, epoch: Int) {
    declare(key, state, epoch)
    bumpContent(key, epoch)
  }

  @Test
  fun aParkedKindEntrysListStartsAtTheTopAtTheNextVisitAndIsLeftAloneWithinOne() = runComposeUiTest {
    val host = DrawHost()
    val list = host.listEntry("detail", ENTRY_STATE_PREPARED, 1, "detail")
    startHost(host, Modifier.size(200.dp, 100.dp))
    waitForIdle()
    assertEquals(1, list.visitSeen, "a kind entry's content sees its epoch as the visit")

    batch { host.move("detail", ENTRY_STATE_SHOWN, 2) } // the bind: item 7
    onNode(hasScrollToIndexAction()).performScrollToIndex(7)
    waitForIdle()
    assertEquals(7, list.state!!.firstVisibleItemIndex, "the user scrolled item 7's list")
    waitForIdle()
    assertEquals(7, list.state!!.firstVisibleItemIndex, "left alone within the visit")

    batch { host.move("detail", ENTRY_STATE_PREPARED, 3) } // the park
    batch { host.move("detail", ENTRY_STATE_SHOWN, 4) } // the bind: item 8
    assertEquals(0, list.state!!.firstVisibleItemIndex, "item 8 opens at the top, not at item 7's position")
    assertEquals(0, list.state!!.firstVisibleItemScrollOffset)
  }

  /** §45.9: a hoisted state that came back within a visit (a loading spinner gone) starts where it was, in that visit alone. */
  @Test
  fun aStateThatCameBackStartsWhereItWasButTheNextVisitStartsAtTheTop() = runComposeUiTest {
    val host = DrawHost()
    val back = LazyListStateWire(0, 0, null, startIndex = 7, startOffset = 12)
    val list = host.listEntry("detail", ENTRY_STATE_SHOWN, 2, "detail", back)
    startHost(host, Modifier.size(200.dp, 100.dp))
    waitForIdle()
    assertEquals(7 to 12, list.state!!.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset })

    batch { host.move("detail", ENTRY_STATE_PREPARED, 3) } // the park
    batch { host.move("detail", ENTRY_STATE_SHOWN, 4) } // the bind: item 8
    assertEquals(0 to 0, list.state!!.let { it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset }, "item 8 opens at the top")
  }

  @Test
  fun anEntryOfNoKindIsNeverResetAndSeesNoVisit() = runComposeUiTest {
    val host = DrawHost()
    val list = host.listEntry("plain", ENTRY_STATE_SHOWN, 1, null)
    startHost(host, Modifier.size(200.dp, 100.dp))
    waitForIdle()
    assertEquals(null, list.visitSeen)
    onNode(hasScrollToIndexAction()).performScrollToIndex(7)
    waitForIdle()
    batch { host.move("plain", ENTRY_STATE_SHOWN, 2) }
    assertEquals(7, list.state!!.firstVisibleItemIndex, "an ordinary entry keeps what it has")
  }
}
