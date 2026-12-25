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
package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.LocalOnBackPressedDispatcher
import dev.keliver.compose.material3.DrawerState
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import kotlinx.coroutines.launch

/**
 * U86: back inside a window (a dialog, a sheet, a menu, a popup). A window is a root of its own: on the host its back never reaches the
 * screen below, and as in Compose the newest enabled `BackHandler` inside the window has it before the window's own dismissal. So
 * the `BackHandler`s of a window's content (a `KeliverNavHost`'s too) register here, not with the screen, and the window's widget carries
 * one hidden event ([onBack], its `windowBack` property) while any of them is enabled: the host then takes back in the window's own
 * content and sends it here. Sent as null (nothing) while there is none: the platform's window handles back, with no trip to the guest.
 *
 * U90: the content of a widget that takes back itself without being a window (a drawer's sheet, an expanded search bar) has one too
 * ([rememberContentBack]).
 */
@KeliverGeneratedApi
public class WindowBack internal constructor(private val isWindow: Boolean) : OnBackPressedDispatcher {
  private val callbacks = ArrayList<OnBackPressedCallback>()
  private var anyEnabled by mutableStateOf(false)
  internal var onDismiss: (() -> Unit)? = null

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
  }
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

/** The [WindowBack] of the content of a widget that is no window but takes back itself, which [onDismiss] then does as the widget would. */
@KeliverGeneratedApi
@Composable
public fun rememberContentBack(onDismiss: () -> Unit): WindowBack {
  val back = remember { WindowBack(isWindow = false) }
  SideEffect { back.onDismiss = onDismiss }
  return back
}

/** [rememberContentBack] of a drawer's sheet: back closes the drawer. */
@KeliverGeneratedApi
@Composable
public fun rememberDrawerContentBack(state: DrawerState): WindowBack {
  val scope = rememberCoroutineScope()
  return rememberContentBack { scope.launch { state.close() } }
}

/** The window whose content this is, null on the screen itself: a window has a focus and a keyboard controller of its own ([ChannelScope]). */
@OptIn(KeliverGeneratedApi::class)
internal val LocalGuestWindow = staticCompositionLocalOf<WindowBack?> { null }
