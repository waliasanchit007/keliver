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
package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals

private enum class Tab { Home, Cart }

/** What an author writes in any Compose app: a tab in `rememberSaveable`, its screens' state under the tab, and no `Saver`. */
class SavedEnumTest {
  private var select: (Tab) -> Unit = {}
  private var shown: Tab? = null
  private var typed = ""
  private var type: (String) -> Unit = {}

  @Composable
  private fun Shop() {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    select = { tab = it }
    shown = tab
    rememberSaveableStateHolder().SaveableStateProvider(tab) {
      var text by rememberSaveable { mutableStateOf("") }
      type = { text = it }
      typed = text
    }
  }

  /** The host keeps text only, so the second guest has nothing of the first but that. (On the JVM; SavedEnumsJsTest is the engine's half.) */
  @Test
  fun aTabAndItsScreenComeBackAfterAProcessDeath() {
    // One lambda for every guest: rememberSaveable's keys are places in the code, and a second lambda is another place.
    val shop: @Composable () -> Unit = { Shop() }
    val first = savingGuest(null, shop)
    assertEquals(Tab.Home, shown)
    Snapshot.withMutableSnapshot { type("milk") }
    val atHome = checkNotNull(first.snapshotState())
    Snapshot.withMutableSnapshot { select(Tab.Cart) }
    val atCart = checkNotNull(first.snapshotState())
    first.close()
    assertEquals(emptyList(), atHome.notSaved + atCart.notSaved)

    savingGuest(atHome, shop).close()
    assertEquals(Tab.Home, shown)
    assertEquals("milk", typed)
    savingGuest(atCart, shop).close()
    assertEquals(Tab.Cart, shown)
    assertEquals("", typed)
  }
}
