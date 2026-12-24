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
@file:OptIn(androidx.compose.runtime.InternalComposeApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.Composition
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.ui.focus.FocusManagerProxy
import dev.keliver.compose.ui.platform.PlatformCommandsProxy

/**
 * A guest composition's channels (design §45.8): the commands of `LocalFocusManager` and of the platform locals, which have no
 * widget of their own. ONE scope per composition (keyed by its composer) holds both proxies, each made when a screen asks for
 * it, and ONE widget carries their wires ([carrier], chosen by `rememberModifierEvents`).
 *
 * A proxy is released once no screen asks for it and it has nothing to send, and the scope with the last of them, so that no
 * widget goes on paying; a disposed composition releases everything, its commands with it.
 *
 * A window (a dialog, a sheet, a menu, a popup) has a focus and a keyboard controller of its own, on the host as in Compose. So a
 * window whose content asks for one of the two has a scope of its own (keyed by [window]) that only a widget of the window carries, and
 * that goes with the window. The other platform locals are the composition's in a window too: a link opened as its dialog closes opens.
 */
internal class ChannelScope(val key: Any, private val composition: Composition, val window: WindowBack? = null) {
  var focus: FocusManagerProxy? = null
    private set
  var platform: PlatformCommandsProxy? = null
    private set
  private var focusUsers = 0
  private var platformUsers = 0

  /** The claim of the widget carrying the wires now (plain: set in composition, cleared when it leaves). */
  var carrier: Claim? = null
    private set

  /** Read by the widgets, written when the carrier leaves or gives way, and when a proxy comes or goes. */
  var epoch: Int by mutableIntStateOf(0)
    private set

  /** The window is gone, and what waited for it with it (its focus is, natively). */
  var windowLeft = false

  /**
   * Whether [claim]'s widget carries the wires: the first one does, but a widget of a window gives way to one of the screen, whose own
   * focus the screen's manager is, and which the host has also while the window is closed.
   */
  fun isCarriedBy(claim: Claim): Boolean {
    val now = carrier
    if (now == null) {
      carrier = claim
    } else if (now.inWindow && !claim.inWindow) {
      carrier = claim
      epoch++ // the one that carried it runs again, and carries it no more (the host runs each command once)
    }
    return carrier === claim
  }

  /** Said once for this composition: a host without `keliver.focus@1`. */
  var missingFeatureSaid = false

  fun focusProxy(): FocusManagerProxy = focus ?: FocusManagerProxy().also {
    focus = it
    it.remote.onDrained = ::release
  }

  fun platformProxy(): PlatformCommandsProxy = platform ?: PlatformCommandsProxy().also {
    platform = it
    it.remote.onDrained = ::release
  }

  /** A screen asks for one of the two, from its composition until it leaves. */
  fun userEntered(focusUser: Boolean, focusProxy: FocusManagerProxy?, platformProxy: PlatformCommandsProxy?) {
    // The proxy the screen holds is the one carried, also when the channel was released between its composition and now.
    val first: Boolean
    if (focusUser) {
      first = focusUsers++ == 0
      if (focusProxy != null && focus == null) focus = focusProxy.also { it.remote.onDrained = ::release }
    } else {
      first = platformUsers++ == 0
      if (platformProxy != null && platform == null) platform = platformProxy.also { it.remote.onDrained = ::release }
    }
    ChannelHolder.publish(this)
    // Every widget with a modifier reads [epoch], so only a channel's first user raises it: what is carried changes then,
    // and a further user (a list row that asks for a local as it scrolls in) reruns no other widget.
    if (first) epoch++
  }

  fun userLeft(focusUser: Boolean) {
    if (focusUser) focusUsers-- else platformUsers--
    release()
  }

  /** Drops what nothing uses and nothing waits on; a command whose screen is gone waits on nothing. */
  fun release() {
    val disposed = composition.isDisposed || windowLeft
    var changed = false
    focus?.remote?.let {
      it.purgeDead()
      if (disposed) it.cancelPending()
      if (disposed || (focusUsers <= 0 && !it.hasPending)) {
        focus = null
        changed = true
      }
    }
    platform?.remote?.let {
      it.purgeDead()
      if (disposed) it.cancelPending()
      if (disposed || (platformUsers <= 0 && !it.hasPending)) {
        platform = null
        changed = true
      }
    }
    if (focus == null && platform == null) {
      ChannelHolder.drop(this)
    } else if (changed) {
      epoch++
    }
  }

  /** A widget's claim to carry its composition's wires. [inWindow]: a widget of a window, for the scope of the composition around it. */
  class Claim(private val scope: ChannelScope, val inWindow: Boolean) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()

    private fun leave() {
      if (scope.carrier === this) {
        scope.carrier = null
        scope.epoch++
      }
      if (scope.composition.isDisposed) scope.release()
    }
  }
}

/** The channel scopes of the guest's compositions. Reset between tests with [reset]. */
internal object ChannelHolder {
  // A plain map on purpose: this runs in a guest, and every composition of one guest runs on the guest's single dispatcher
  // (Zipline's JS thread; a jvm test is one thread too), so access is confined to one thread. (`published` is snapshot
  // state, as the stubs read it from their compositions.)
  private val scopes = HashMap<Any, ChannelScope>()

  /** The scopes some screen has asked a channel of (set once composed): the stubs of that composition read this. */
  val published = mutableStateMapOf<Any, ChannelScope>()

  /** The scope of [composer]'s composition, or of a [window] in it. */
  fun scope(composer: Composer, window: WindowBack? = null): ChannelScope {
    val key: Any = window ?: composer
    return scopes.getOrPut(key) { ChannelScope(key, composer.composition, window) }
  }

  /** The window has left the composition. */
  fun windowLeft(window: WindowBack) {
    val scope = scopes[window] ?: return
    scope.windowLeft = true
    scope.release()
  }

  fun publish(scope: ChannelScope) {
    scopes[scope.key] = scope
    published[scope.key] = scope
  }

  fun drop(scope: ChannelScope) {
    if (scopes[scope.key] === scope) scopes.remove(scope.key)
    if (published[scope.key] === scope) published.remove(scope.key)
  }

  fun reset() {
    scopes.clear()
    published.clear()
  }

  /** How many compositions hold a channel (tests). */
  val size: Int get() = scopes.size
}

/** The focus manager of this composition, or of the window around, with its user counted once composed. */
@Composable
internal fun rememberFocusChannel(): FocusManagerProxy {
  val composer = currentComposer
  val window = LocalGuestWindow.current
  val scope = remember(composer, window) { ChannelHolder.scope(composer, window) }
  val proxy = remember(scope) { scope.focusProxy() }
  remember(proxy) { ChannelUser(scope, focus = proxy, platform = null) }
  return proxy
}

/** The platform commands of this composition; [ofWindow]: of the window around, if there is one (the keyboard's). */
@Composable
internal fun rememberPlatformChannel(ofWindow: Boolean = false): PlatformCommandsProxy {
  val composer = currentComposer
  val window = if (ofWindow) LocalGuestWindow.current else null
  val scope = remember(composer, window) { ChannelHolder.scope(composer, window) }
  val proxy = remember(scope) { scope.platformProxy() }
  remember(proxy) { ChannelUser(scope, focus = null, platform = proxy) }
  return proxy
}

private class ChannelUser(
  private val scope: ChannelScope,
  private val focus: FocusManagerProxy?,
  private val platform: PlatformCommandsProxy?,
) : RememberObserver {
  private var remembered = false

  override fun onRemembered() {
    remembered = true
    scope.userEntered(focus != null, focus, platform)
  }

  override fun onForgotten() = release()
  override fun onAbandoned() = release()

  private fun release() {
    if (remembered) {
      remembered = false
      scope.userLeft(focus != null)
    }
  }
}
