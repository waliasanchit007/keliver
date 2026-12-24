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
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.tooling.CompositionGroup
import dev.keliver.compose.ui.focus.FocusManagerProxy
import dev.keliver.compose.ui.platform.PlatformCommandsProxy

/**
 * A guest composition's channels (design §45.8): the commands of `LocalFocusManager` and of the platform locals, which have no
 * widget of their own. ONE scope per composition (keyed by its composer) holds both proxies, each made when a screen asks for
 * it, and ONE widget carries their wires: the one that watches ([ChannelHolder.watches]).
 *
 * A proxy is released once no screen asks for it and it has nothing to send, and the scope with the last of them, so that no
 * widget goes on paying; a disposed composition releases everything, its commands with it.
 */
internal class ChannelScope(val composer: Composer) {
  var focus: FocusManagerProxy? = null
    private set
  var platform: PlatformCommandsProxy? = null
    private set
  private var focusUsers = 0
  private var platformUsers = 0

  /** Read by the watcher, written when a proxy comes or goes. */
  var epoch: Int by mutableIntStateOf(0)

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
    // Only a channel's first user raises [epoch]: what is carried changes then, and a further user (a list row that asks for a
    // local as it scrolls in) reruns no widget.
    if (first) epoch++
  }

  fun userLeft(focusUser: Boolean) {
    if (focusUser) focusUsers-- else platformUsers--
    release()
  }

  /** Drops what nothing uses and nothing waits on; a command whose screen is gone waits on nothing. */
  fun release() {
    val disposed = composer.composition.isDisposed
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
}

/** The channel scopes of the guest's compositions. Reset between tests with [reset]. */
internal object ChannelHolder {
  // Plain maps on purpose: this runs in a guest, and every composition of one guest runs on the guest's single dispatcher
  // (Zipline's JS thread; a jvm test is one thread too), so access is confined to one thread. (`published` is snapshot
  // state, as a stub reads it from its composition.)
  private val scopes = HashMap<Composer, ChannelScope>()

  /** The scopes some screen has asked a channel of (set once composed): the watcher of that composition reads this. */
  val published = mutableStateMapOf<Composer, ChannelScope>()

  /** Each composition's watcher: its [ChainGenerations], or [Nobody] since the watcher left. No entry: the next widget that runs. */
  private val watchers = HashMap<Composer, Any>()

  private object Nobody

  /**
   * Whether [widget] watches the channels of the composition [composer]: it reads [published], so it runs again when a screen
   * asks for a channel, and carries the channels' wires. ONE widget of each composition does, as the read costs more than all
   * else a widget does for its chain. It must be a widget the host draws whenever it draws the screen, so it is the first one of
   * a pass that runs EVERY widget (parents run before their contents, so it is an outermost one): of the composition's first
   * pass, or of [rerunWidgets].
   *
   * When it leaves (a loading screen replaced by the content, a login that is popped), no widget takes over by running next:
   * that could be a list row the user then scrolls away. If a channel is in use, every widget of the composition runs once more
   * in the next frame; if none is, that happens when a screen next asks for one ([publish]).
   *
   * Called in composition; true must be followed by a remembered [watch].
   */
  fun watches(composer: Composer, widget: ChainGenerations): Boolean {
    val watcher = watchers[composer]
    if (watcher == null) {
      // Nobody is told when a composition whose watcher left earlier is disposed: its entry goes here, when another one starts.
      watchers.keys.removeAll { it.composition.isDisposed }
      watchers[composer] = widget
    }
    return watcher == null || watcher === widget
  }

  /** Remembered by the widget that watches: gives the watch back when the widget leaves. */
  fun watch(composer: Composer, widget: ChainGenerations): RememberObserver = Watch(composer, widget)

  private class Watch(private val composer: Composer, private val widget: ChainGenerations) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()

    private fun leave() {
      if (watchers[composer] !== widget) return
      if (composer.composition.isDisposed) {
        watchers.remove(composer)
        scopes[composer]?.release()
      } else if (composer in published) {
        rerunWidgets(composer)
      } else {
        watchers[composer] = Nobody
      }
    }
  }

  /**
   * Every widget of the composition [composer] with a modifier runs once more in its next frame, and the first of them watches.
   * The generated widgets only: app code above and between them does not run. All of them and not the first alone, because the
   * first may leave in that same frame.
   */
  private fun rerunWidgets(composer: Composer) {
    watchers.remove(composer)
    rerun(composer.compositionData.compositionGroups)
  }

  private fun rerun(groups: Iterable<CompositionGroup>) {
    for (group in groups) {
      for (slot in group.data) if (slot is ChainGenerations) slot.widget?.invalidate()
      rerun(group.compositionGroups)
    }
  }

  fun scope(composer: Composer): ChannelScope = scopes.getOrPut(composer) { ChannelScope(composer) }

  fun publish(scope: ChannelScope) {
    scopes[scope.composer] = scope
    if (published[scope.composer] === scope) return
    published[scope.composer] = scope
    if (watchers[scope.composer] === Nobody) rerunWidgets(scope.composer)
  }

  fun drop(scope: ChannelScope) {
    if (scopes[scope.composer] === scope) scopes.remove(scope.composer)
    if (published[scope.composer] === scope) published.remove(scope.composer)
  }

  fun reset() {
    scopes.clear()
    published.clear()
    watchers.clear()
  }

  /** How many compositions hold a channel (tests). */
  val size: Int get() = scopes.size

  /** How many compositions have, or had, a watcher (tests). */
  val watched: Int get() = watchers.size
}

/** This composition's scope, with its user counted once composed. */
@Composable
internal fun rememberFocusChannel(): FocusManagerProxy {
  val composer = currentComposer
  val scope = remember(composer) { ChannelHolder.scope(composer) }
  val proxy = remember(scope) { scope.focusProxy() }
  remember(proxy) { ChannelUser(scope, focus = proxy, platform = null) }
  return proxy
}

@Composable
internal fun rememberPlatformChannel(): PlatformCommandsProxy {
  val composer = currentComposer
  val scope = remember(composer) { ChannelHolder.scope(composer) }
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
