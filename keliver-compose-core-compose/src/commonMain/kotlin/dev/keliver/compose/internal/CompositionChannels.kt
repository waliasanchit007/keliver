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
 *
 * A window (a dialog, a sheet, a menu, a popup) has a focus and a keyboard controller of its own, on the host as in Compose. So a
 * window whose content asks for one of the two has a scope of its own (keyed by [window]) that only a widget of the window carries, and
 * that goes with the window. The other platform locals are the composition's in a window too: a link opened as its dialog closes opens.
 */
internal class ChannelScope(val composer: Composer, val window: WindowBack? = null) {
  /** What [ChannelHolder] keeps it by. */
  val key: Any get() = window ?: composer

  var focus: FocusManagerProxy? = null
    private set
  var platform: PlatformCommandsProxy? = null
    private set
  private var focusUsers = 0
  private var platformUsers = 0

  /** Read by the watcher, written when a proxy comes or goes. */
  var epoch: Int by mutableIntStateOf(0)
    private set

  /** The window is gone, and what waited for it with it (its focus is, natively). */
  var windowLeft = false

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
    val disposed = composer.composition.isDisposed || windowLeft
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

/** The channel scopes of the guest's compositions, and of the windows in them. Reset between tests with [reset]. */
internal object ChannelHolder {
  /** What a widget watches ([watches]), one bit each: the channels of its composition, those of the window it is in. */
  const val SCREEN = 1
  const val WINDOW = 1 shl 1

  // Plain maps on purpose: this runs in a guest, and every composition of one guest runs on the guest's single dispatcher
  // (Zipline's JS thread; a jvm test is one thread too), so access is confined to one thread. (`published` is snapshot
  // state, as a stub reads it from its composition.) Each is keyed as a scope is: a composition's composer, or a [WindowBack].
  private val scopes = HashMap<Any, ChannelScope>()

  /** The scopes some screen has asked a channel of (set once composed): the watcher of that composition or window reads this. */
  val published = mutableStateMapOf<Any, ChannelScope>()

  /** Each composition's and window's watcher: its [ChainGenerations], or [Nobody] since the watcher left. No entry: the next widget that runs. */
  private val watchers = HashMap<Any, Any>()

  /** The windows composed now: while there is none, no widget asks which window it is in. */
  private var windows = 0

  private object Nobody

  /**
   * What [widget] watches for the composition [composer] ([SCREEN], [WINDOW], both, 0 for nothing): it reads [published], so it
   * runs again when a screen asks for a channel, and carries the channels' wires. ONE widget of each composition does, as the read
   * costs more than all else a widget does for its chain. It must be a widget the host draws whenever it draws the screen, so it is
   * the first one of a pass that runs EVERY widget (parents run before their contents, so it is an outermost one): of the
   * composition's first pass, or of [rerunWidgets].
   *
   * When it leaves (a loading screen replaced by the content, a login that is popped), no widget takes over by running next:
   * that could be a list row the user then scrolls away. If a channel is in use, every widget of the composition runs once more
   * in the next frame; if none is, that happens when a screen next asks for one ([publish]).
   *
   * A window's content has a watcher of its own for the window's channels, in the same way. It watches the screen's too while no
   * widget outside a window does, and gives them up to the first that comes: the screen's focus manager is the screen's, and the
   * host has a widget of the screen also while the window is closed.
   *
   * Called in composition; a bit must be followed by a remembered [watch].
   */
  fun watches(composer: Composer, widget: ChainGenerations): Int {
    val window = if (windows == 0) null else composer.consume(LocalGuestWindow)
    widget.window = window
    val screen = if (watchesKey(composer, widget)) SCREEN else 0
    return if (window != null && watchesKey(window, widget)) screen or WINDOW else screen
  }

  private fun watchesKey(key: Any, widget: ChainGenerations): Boolean {
    val watcher = watchers[key]
    if (watcher === widget) return true
    if (watcher == null) {
      // Nobody is told when a composition whose watcher left earlier is disposed: its entry goes here, when another one starts.
      watchers.keys.removeAll { it is Composer && it.composition.isDisposed }
    } else if (key is WindowBack || widget.window != null || watcher !is ChainGenerations || watcher.window == null) {
      return false
    } else {
      // A widget of the screen after one of a window: that one runs again, and carries the wires no more (the host runs each command once).
      watcher.widget?.invalidate()
    }
    watchers[key] = widget
    return true
  }

  /** Remembered by the widget that watches: gives the watch of the composition, or of its [window], back when the widget leaves. */
  fun watch(composer: Composer, window: WindowBack?, widget: ChainGenerations): RememberObserver = Watch(composer, window, widget)

  private class Watch(private val composer: Composer, private val window: WindowBack?, private val widget: ChainGenerations) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()

    private fun leave() {
      val key: Any = window ?: composer
      if (watchers[key] !== widget) return
      if (composer.composition.isDisposed) {
        watchers.remove(key)
        scopes[key]?.release()
      } else if (key in published) {
        rerunWidgets(composer, window)
      } else {
        watchers[key] = Nobody
      }
    }
  }

  /**
   * Every widget of the composition [composer], or of the [window] in it, with a modifier runs once more in its next frame, and the
   * first of them watches. The generated widgets only: the app's composables above and between them do not run. A lazy list is such a
   * widget, so its content block runs again and makes the item lambdas of the loaded rows again, and `items(list) { … }` with them. All
   * of them and not the first alone, because the first may leave in that same frame.
   */
  private fun rerunWidgets(composer: Composer, window: WindowBack?) {
    watchers.remove(window ?: composer)
    forEachGroup(composer.compositionData.compositionGroups) { group ->
      for (slot in group.data) if (slot is ChainGenerations && (window == null || slot.window === window)) slot.widget?.invalidate()
    }
  }

  /** The scope of [composer]'s composition, or of a [window] in it. */
  fun scope(composer: Composer, window: WindowBack? = null): ChannelScope =
    scopes.getOrPut(window ?: composer) { ChannelScope(composer, window) }

  /** A window is composed for the first time, before its content. */
  fun windowEntered() {
    windows++
  }

  /** The window has left the composition. */
  fun windowLeft(window: WindowBack) {
    if (windows > 0) windows--
    watchers.remove(window)
    val scope = scopes[window] ?: return
    scope.windowLeft = true
    scope.release()
  }

  fun publish(scope: ChannelScope) {
    scopes[scope.key] = scope
    if (published[scope.key] === scope) return
    published[scope.key] = scope
    if (watchers[scope.key] === Nobody) rerunWidgets(scope.composer, scope.window)
  }

  fun drop(scope: ChannelScope) {
    if (scopes[scope.key] === scope) scopes.remove(scope.key)
    if (published[scope.key] === scope) published.remove(scope.key)
  }

  fun reset() {
    scopes.clear()
    published.clear()
    watchers.clear()
    windows = 0
  }

  /** How many compositions and windows hold a channel (tests). */
  val size: Int get() = scopes.size

  /** How many compositions and windows have, or had, a watcher (tests). */
  val watched: Int get() = watchers.size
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

/**
 * [visit] for each group and then for those in it, parents first. A loop and no recursion: a screen can have more than 200 groups
 * inside each other, and a debug build on iOS has room for only about 250 calls in hosts up to 0.5.0 (`EngineStack.kt`).
 */
internal inline fun forEachGroup(groups: Iterable<CompositionGroup>, visit: (CompositionGroup) -> Unit) {
  val open = ArrayDeque<Iterator<CompositionGroup>>()
  open.addLast(groups.iterator())
  while (open.isNotEmpty()) {
    val level = open.last()
    if (level.hasNext()) {
      val group = level.next()
      visit(group)
      open.addLast(group.compositionGroups.iterator())
    } else {
      open.removeLast()
    }
  }
}
