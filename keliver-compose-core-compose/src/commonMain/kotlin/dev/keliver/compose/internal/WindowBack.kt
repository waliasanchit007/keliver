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
@file:OptIn(ExperimentalKeliverBackApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverOwnBackDispatcher
import dev.keliver.compose.LocalBackHandlersEnabled
import dev.keliver.compose.LocalOnBackPressedDispatcher
import dev.keliver.compose.material3.DrawerState
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import kotlinx.coroutines.launch

/**
 * U86: back inside a window (a dialog, a sheet, a menu, a popup). A window is a root of its own: on the host its back never reaches the
 * screen below, and as in Compose the newest enabled `BackHandler` inside the window has it before the window's own dismissal. So
 * the `BackHandler`s of a window's content (a `KeliverNavHost`'s too) register here, not with the screen, and the window's widget carries
 * one hidden event ([onBack], its `windowBack` property) while any of them is enabled: the host then takes back in the window's own
 * content and sends it here. Sent as null (nothing) while there is none: the platform's window handles back, with no trip to the guest.
 *
 * U90: the content of a widget that takes back itself without being a window (a drawer's sheet, an expanded search bar) has one too
 * ([rememberContentBack]). Such content is part of the screen, so the screen around ([screen], null for a window, whose back is never the
 * screen's) is told while it takes back: a host that goes back on its own must not do so then.
 */
@KeliverGeneratedApi
public class WindowBack internal constructor(
  private val isWindow: Boolean,
  private val screen: KeliverOwnBackDispatcher? = null,
) : KeliverOwnBackDispatcher {
  private val callbacks = ArrayList<OnBackPressedCallback>()
  private var anyEnabled by mutableStateOf(false)
  internal var onDismiss: (() -> Unit)? = null

  /** The widget is open, so back would close it. */
  internal var isOpen: Boolean = false
    set(value) {
      field = value
      tellScreen()
    }

  /** The host composes the content of the widget while it is closed too, so a handler in there takes back then (a drawer's sheet). */
  internal var composedWhenClosed: Boolean = false

  /** What the [screen] is told of: enabled while the widget or a handler in its content takes back. */
  internal val ownBack = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() = press()
  }

  private val press: () -> Unit = {
    val newest = callbacks.lastOrNull { it.isEnabled }
    // A press the host took for a handler that is gone since (two quick presses): the window's own turn, as it would be natively.
    if (newest != null) newest.handleOnBackPressed() else onDismiss?.invoke()
  }

  /** The window's `windowBack` event: null while no handler inside the window is enabled. */
  public val onBack: (() -> Unit)? get() = if (anyEnabled) press else null

  /** One slot of the window. */
  @Composable
  public fun Content(content: @Composable () -> Unit) {
    // Only a window has a focus and a keyboard of its own: a sheet's or a search bar's content uses the ones around it.
    CompositionLocalProvider(
      LocalOnBackPressedDispatcher provides this,
      LocalGuestWindow provides if (isWindow) this else LocalGuestWindow.current,
      content = content,
    )
  }

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    val previous = onBackPressedCallback.enabledChangedCallback
    val ours: () -> Unit = {
      previous?.invoke()
      recompute()
    }
    onBackPressedCallback.enabledChangedCallback = ours
    callbacks += onBackPressedCallback
    recompute()
    return object : Cancellable {
      override fun cancel() {
        if (onBackPressedCallback.enabledChangedCallback === ours) onBackPressedCallback.enabledChangedCallback = previous
        callbacks -= onBackPressedCallback
        recompute()
      }
    }
  }

  private fun recompute() {
    val now = callbacks.any { it.isEnabled }
    if (anyEnabled != now) anyEnabled = now
    tellScreen()
  }

  private fun tellScreen() {
    val now = isOpen || (composedWhenClosed && callbacks.any { it.isEnabled })
    if (ownBack.isEnabled != now) ownBack.isEnabled = now
  }

  /** A search bar in a drawer's sheet: the screen's business, and no handler of the sheet's. In a window it is nobody's. */
  override fun addOwnBack(callback: OnBackPressedCallback): Cancellable = screen?.addOwnBack(callback) ?: NotAdded
}

private object NotAdded : Cancellable {
  override fun cancel() {}
}

/** A window's [WindowBack]. [onDismiss]: what back does when no handler has it, null when the window's properties say it does nothing. */
@KeliverGeneratedApi
@Composable
public fun rememberWindowBack(onDismiss: (() -> Unit)?): WindowBack {
  val back = remember { WindowBack(isWindow = true).also { ChannelHolder.windowEntered() } }
  SideEffect { back.onDismiss = onDismiss }
  DisposableEffect(back) { onDispose { ChannelHolder.windowLeft(back) } }
  return back
}

/**
 * The [WindowBack] of the content of a widget that is no window but takes back itself while it is [open], which [onDismiss] then does as the
 * widget would. Closed, the host does not compose the content (a search bar's).
 */
@KeliverGeneratedApi
@Composable
public fun rememberContentBack(open: Boolean, onDismiss: () -> Unit): WindowBack = rememberContentBack({ open }, false, onDismiss)

/** [rememberContentBack] of a drawer's sheet: back closes the drawer, and a closed drawer's sheet is composed all the same. */
@KeliverGeneratedApi
@Composable
public fun rememberDrawerContentBack(state: DrawerState): WindowBack {
  val scope = rememberCoroutineScope()
  // Not `isOpen`: a drawer that starts or is restored open reads false there until the host's first report.
  return rememberContentBack({ state.currentValue == DrawerValue.Open }, true) { scope.launch { state.close() } }
}

/** [open] may read state: its changes are followed without composing anything. */
@OptIn(KeliverGeneratedApi::class)
@Composable
private fun rememberContentBack(open: () -> Boolean, composedWhenClosed: Boolean, onDismiss: () -> Unit): WindowBack {
  val screen = LocalOnBackPressedDispatcher.current as? KeliverOwnBackDispatcher
  val back = remember(screen) { WindowBack(isWindow = false, screen) }
  SideEffect {
    back.onDismiss = onDismiss
    back.composedWhenClosed = composedWhenClosed
  }
  if (screen != null) {
    // As `BackHandler` follows it: a screen that is not on show takes no back, and hiding or showing it composes nothing in it.
    val handlersEnabled = LocalBackHandlersEnabled.current
    val isOpen by rememberUpdatedState(open)
    SideEffect { back.isOpen = open() && handlersEnabled.value }
    LaunchedEffect(back, handlersEnabled) {
      snapshotFlow { isOpen() && handlersEnabled.value }.collect { back.isOpen = it }
    }
    DisposableEffect(back) {
      val told = screen.addOwnBack(back.ownBack)
      onDispose { told.cancel() }
    }
  }
  return back
}

/** The window whose content this is, null on the screen itself: a window has a focus and a keyboard controller of its own ([ChannelScope]). */
@OptIn(KeliverGeneratedApi::class)
internal val LocalGuestWindow = staticCompositionLocalOf<WindowBack?> { null }
