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
@file:OptIn(androidx.compose.runtime.InternalComposeApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.RedwoodCodegenApi::class)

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
import dev.keliver.compose.ComponentRerun
import dev.keliver.compose.LocalComponentRerun
import dev.keliver.compose.ui.focus.FocusManagerProxy
import dev.keliver.compose.ui.platform.PlatformCommandsProxy

/**
 * A guest composition's channels (design §45.8): the commands of `LocalFocusManager` and of the platform locals, which have no
 * widget of their own. ONE scope per composition (keyed by its composer) holds both proxies, each made when a screen asks for
 * it, and ONE widget carries their wires ([carrier]: the one that watches, [ChannelHolder.watches]).
 *
 * A proxy is released once no screen asks for it and it has nothing to send, and the scope with the last of them, so that no
 * widget goes on paying; a disposed composition releases everything, its commands with it.
 */
internal class ChannelScope(val key: Any, private val composition: Composition) {
  var focus: FocusManagerProxy? = null
    private set
  var platform: PlatformCommandsProxy? = null
    private set
  private var focusUsers = 0
  private var platformUsers = 0

  /** The claim of the widget carrying the wires now (plain: set in composition, cleared when it leaves). */
  var carrier: Claim? = null

  /** Read by the watcher, written when the carrier leaves and when a proxy comes or goes. */
  var epoch: Int by mutableIntStateOf(0)

  /** Said once for this composition: a host without `keliver.focus@1`. */
  var missingFeatureSaid = false

  /** This composition's, set by whoever asks for a channel; null when its root provides none (then every widget watches). */
  var rerun: ComponentRerun? = null

  /** No widget watches this composition's channels while one is asked for: every component runs once more, and the first does. */
  fun rerunComponents() {
    if (!composition.isDisposed) rerun?.all()
  }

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
    val disposed = composition.isDisposed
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

  /** A widget's claim to carry its composition's wires. */
  class Claim(private val scope: ChannelScope) : RememberObserver {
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

  /** The scopes some screen has asked a channel of (set once composed): the watcher of that composition reads this. */
  val published = mutableStateMapOf<Any, ChannelScope>()

  /** The watcher of each composition that has one. */
  private val watchers = HashMap<Any, Watcher>()

  private class Watcher(val widget: Any) {
    var everyWidget = false
  }

  /**
   * Whether [widget] (its [ChainGenerations], one per widget with a modifier) watches the channels of the composition [key]: reads
   * [published], and so runs again when a screen asks for a channel. ONE widget of each composition does, as the read costs
   * more than all else a widget does for its chain. It is the first that composes while there is none: parents compose before
   * their contents, so normally the outermost widget, which leaves last.
   *
   * When the watcher has left, the next widget to compose takes over. Until one does, nobody would see a channel come, or a
   * channel already there has no carrier: then every component of the composition runs once more ([ComponentRerun]), and the
   * first takes over ([publish], [watch]).
   *
   * Called in composition; true must be followed by a remembered [watch].
   */
  fun watches(key: Any, widget: Any): Boolean {
    val watcher = watchers[key]
    if (watcher == null) {
      watchers[key] = Watcher(widget)
      return true
    }
    return watcher.widget === widget || watcher.everyWidget
  }

  /** The composition [key] has no [ComponentRerun]: each of its widgets subscribes for itself. */
  fun everyWidgetWatches(key: Any) {
    watchers[key]?.everyWidget = true
  }

  /** Remembered by a widget that watches: gives the watch back when the widget leaves. */
  fun watch(key: Any, widget: Any): RememberObserver = Watch(key, widget)

  private class Watch(private val key: Any, private val widget: Any) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()

    private fun leave() {
      if (watchers[key]?.widget !== widget) return
      watchers.remove(key)
      published[key]?.rerunComponents()
    }
  }

  fun scope(composer: Composer): ChannelScope = scopes.getOrPut(composer) { ChannelScope(composer, composer.composition) }

  fun publish(scope: ChannelScope) {
    scopes[scope.key] = scope
    if (published[scope.key] === scope) return
    published[scope.key] = scope
    if (watchers[scope.key] == null) scope.rerunComponents()
  }

  fun drop(scope: ChannelScope) {
    if (scopes[scope.key] === scope) scopes.remove(scope.key)
    if (published[scope.key] === scope) published.remove(scope.key)
  }

  fun reset() {
    scopes.clear()
    published.clear()
    watchers.clear()
  }

  /** How many compositions hold a channel (tests). */
  val size: Int get() = scopes.size

  /** How many compositions have a watcher (tests). */
  val watched: Int get() = watchers.size
}

/** This composition's scope, with its user counted once composed. */
@Composable
internal fun rememberFocusChannel(): FocusManagerProxy {
  val composer = currentComposer
  val scope = remember(composer) { ChannelHolder.scope(composer) }
  scope.rerun = LocalComponentRerun.current
  val proxy = remember(scope) { scope.focusProxy() }
  remember(proxy) { ChannelUser(scope, focus = proxy, platform = null) }
  return proxy
}

@Composable
internal fun rememberPlatformChannel(): PlatformCommandsProxy {
  val composer = currentComposer
  val scope = remember(composer) { ChannelHolder.scope(composer) }
  scope.rerun = LocalComponentRerun.current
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
