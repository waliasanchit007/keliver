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
@file:OptIn(ExperimentalKeliverBackApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.internal.gateNow
import dev.keliver.compose.internal.rememberFocusChannel
import dev.keliver.compose.ui.focus.FocusDirection
import dev.keliver.compose.ui.focus.FocusManager
import dev.keliver.compose.ui.focus.FocusManagerProxy

/**
 * `LocalFocusManager.current` (MS4-44): the guest's focus manager, whose `clearFocus` and `moveFocus` run
 * on the host's. One per composition (the composer is the key), and one per window (a dialog, a sheet, a menu, a popup), whose
 * focus is its own; its wire rides on one widget of that composition or window (see `rememberModifierEvents`).
 */
public object LocalFocusManager {
  public val current: FocusManager
    @Composable get() {
      // Published once composed (and released when the last screen asking for it has left and its commands are sent),
      // so the widgets of this composition recompose and one takes it.
      val proxy = rememberFocusChannel()
      // On a screen that is not seen (design §45.8) the commands wait until it is.
      val presence = LocalKeliverScreenPresence.current ?: return proxy
      return remember(proxy, presence) { ScreenFocusManager(proxy, presence) }
    }

  private class ScreenFocusManager(private val proxy: FocusManagerProxy, private val presence: KeliverScreenPresence) : FocusManager {
    override fun clearFocus(force: Boolean) = proxy.clearFocus(force, presence.gateNow())
    override fun moveFocus(focusDirection: FocusDirection) = proxy.moveFocus(focusDirection, presence.gateNow())
  }
}
