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
@file:OptIn(dev.keliver.compose.ExperimentalKeliverBackApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.remember
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.internal.gateNow
import dev.keliver.compose.ui.focus.FocusDirection
import dev.keliver.compose.ui.focus.FocusManager
import dev.keliver.compose.ui.focus.FocusManagerHolder
import dev.keliver.compose.ui.focus.FocusManagerProxy
import dev.keliver.compose.ui.focus.FocusScope

/**
 * `LocalFocusManager.current` (MS4-44): the guest's focus manager, whose `clearFocus` and `moveFocus` run
 * on the host's. One per composition (the composer is the key); its wire rides on one widget of that
 * composition (see `rememberModifierEvents`).
 */
public object LocalFocusManager {
  public val current: FocusManager
    @Composable get() {
      val composer = currentComposer
      val scope = remember(composer) { FocusManagerHolder.scope(composer) }
      // Published once composed (and withdrawn when the last screen asking for it leaves), so the widgets
      // of this composition recompose and one takes it.
      remember(scope) { Publication(scope) }
      // On a screen that is not seen (design §45.8) the commands wait until it is.
      val presence = LocalKeliverScreenPresence.current ?: return scope.proxy
      return remember(scope, presence) { ScreenFocusManager(scope.proxy, presence) }
    }

  private class ScreenFocusManager(private val proxy: FocusManagerProxy, private val presence: KeliverScreenPresence) : FocusManager {
    override fun clearFocus(force: Boolean) = proxy.clearFocus(force, presence.gateNow())
    override fun moveFocus(focusDirection: FocusDirection) = proxy.moveFocus(focusDirection, presence.gateNow())
  }

  private class Publication(private val scope: FocusScope) : RememberObserver {
    private var remembered = false

    override fun onRemembered() {
      remembered = true
      scope.users++
      FocusManagerHolder.publish(scope)
    }

    override fun onForgotten() = release()
    override fun onAbandoned() = release()

    private fun release() {
      if (remembered) {
        remembered = false
        scope.users--
      }
      // A scope with commands still to send stays published, so a widget keeps carrying them (design §45.8).
      if (scope.users <= 0 && !scope.proxy.remote.hasPending) FocusManagerHolder.drop(scope)
    }
  }
}
