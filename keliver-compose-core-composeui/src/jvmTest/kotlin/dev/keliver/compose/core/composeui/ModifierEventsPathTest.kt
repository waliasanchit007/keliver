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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.internal.ModifierEventsVariant
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.platform.LocalFocusManager
import dev.keliver.compose.ui.unit.dp
import dev.keliver.protocol.Create
import dev.keliver.protocol.ModifierChange
import kotlin.test.Test
import kotlin.test.assertEquals

/** spike/core-cost: what the ways to split a chain ([ModifierEventsVariant]) must keep. */
class ModifierEventsPathTest {
  private fun forEach(vararg variants: Int, block: (Int) -> Unit) {
    val before = ModifierEventsVariant.v
    try {
      for (v in variants) {
        ModifierEventsVariant.v = v
        block(v)
      }
    } finally {
      ModifierEventsVariant.v = before
    }
  }

  @Test
  fun aChangedChainKeepsTheWidgetAndItsContentsState() = forEach(0, 3, 6, 7, 8) { variant ->
    val host = KindGuestHost()
    var kind by mutableIntStateOf(0)
    var remembered = 0
    host.setContent {
      Column {
        Text("before")
        val drag = Modifier.draggable(rememberDraggableState { }, Orientation.Horizontal)
        val chain = when (kind) {
          0 -> Modifier.padding(4.dp)
          1 -> Modifier.clickable { }
          else -> drag
        }
        Row(chain) {
          remember { remembered++ }
          Text("inside")
        }
        Text("after")
      }
    }
    host.settle()
    val built = host.batches.size
    for (next in listOf(1, 0, 2, 0, 1, 2, 1, 2, 0)) {
      kind = next
      host.settle()
    }
    val later = host.batches.drop(built).flatten()
    assertEquals(0, later.count { it is Create }, "variant $variant: $later")
    assertEquals(9, later.count { it is ModifierChange }, "variant $variant")
    assertEquals(1, remembered, "variant $variant")
    host.close()
  }

  /** A screen asks for the manager after its widgets were composed: one of them must take it. */
  private fun carriedAfter(firstLeaves: Boolean): Boolean {
    val host = KindGuestHost()
    var first by mutableStateOf(true)
    var ask by mutableStateOf(false)
    host.setContent {
      if (first) Text("first")
      Text("second")
      if (ask) LocalFocusManager.current
    }
    host.settle()
    if (firstLeaves) first = false
    host.settle()
    ask = true
    repeat(4) { host.pump() } // the manager is published after the first frame, with no batch
    return ModifierEventsVariant.carried().also { host.close() }
  }

  @Test
  fun aManagerAskedForLaterIsCarried() = forEach(0, 3, 6, 7, 8) { assertEquals(true, carriedAfter(firstLeaves = false), "variant $it") }

  @Test
  fun aManagerAskedForAfterTheFirstWidgetLeftIsCarried() = forEach(0, 3, 6, 7, 8) { assertEquals(true, carriedAfter(firstLeaves = true), "variant $it") }

  /** The widget that carries the manager leaves: another takes it, though nothing else recomposed. */
  @Test
  fun aManagerWhoseCarrierLeftIsCarriedAgain() = forEach(0, 3, 6, 7, 8) { variant ->
    val host = KindGuestHost()
    var first by mutableStateOf(true)
    host.setContent {
      if (first) Text("first")
      Text("second")
      LocalFocusManager.current
    }
    repeat(4) { host.pump() }
    assertEquals(true, ModifierEventsVariant.carried(), "variant $variant, before")
    first = false
    repeat(4) { host.pump() }
    assertEquals(true, ModifierEventsVariant.carried(), "variant $variant, after")
    host.close()
  }
}
