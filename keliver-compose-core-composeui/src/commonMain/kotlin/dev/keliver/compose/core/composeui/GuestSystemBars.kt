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
@file:OptIn(dev.keliver.widget.KeliverFrameWidgetApi::class, KeliverExperimentalApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.widget.compose.LocalContentShown
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * What the guest on show says about the system bars, for the host that owns the window: what its screen asked for with
 * `SystemBarIcons`, and else what suits the background of its theme. All of it is snapshot state. See [GuestSystemBars] the function.
 */
@KeliverExperimentalApi
@Stable
public class GuestSystemBars internal constructor() {
  private class Asked(val channel: String, val darkStatus: Boolean?, val darkNavigation: Boolean?)

  internal class Background(color: Color) {
    var color: Color by mutableStateOf(color)
  }

  /** What each guest composition asked last, the newest last. */
  private val asked = mutableStateListOf<Asked>()

  /** How many widgets carry each channel now. A channel moves to another widget, so for a moment it may have none. */
  private val carriers = mutableStateMapOf<String, Int>()
  private val backgrounds = mutableStateListOf<Background>()

  /** Whether the status bar's icons are to be dark; null: the guest says nothing, so the host's own choice stands. */
  public val darkStatusBarIcons: Boolean? get() = asked.lastOrNull()?.darkStatus ?: lightBackground

  /** The same for the navigation bar's icons. */
  public val darkNavigationBarIcons: Boolean? get() = asked.lastOrNull()?.darkNavigation ?: lightBackground

  /** The background colour of the guest's own `MaterialTheme`, the outermost one on show; null: it has none and draws in the host's. */
  public val background: Color? get() = backgrounds.lastOrNull()?.color

  private val lightBackground: Boolean? get() = background?.let { it.luminance() > LIGHT }

  internal val leftBehind: List<String> get() = asked.map { it.channel }.filter { it !in carriers }

  internal fun ask(channel: String, darkStatus: Boolean?, darkNavigation: Boolean?) {
    forget(channel)
    if (darkStatus != null || darkNavigation != null) asked += Asked(channel, darkStatus, darkNavigation)
  }

  internal fun forget(channel: String) {
    asked.removeAll { it.channel == channel }
  }

  internal fun carried(channel: String) {
    carriers[channel] = (carriers[channel] ?: 0) + 1
  }

  internal fun left(channel: String) {
    val now = (carriers[channel] ?: 0) - 1
    if (now > 0) carriers[channel] = now else carriers.remove(channel)
  }

  internal fun shown(background: Background) {
    backgrounds += background
  }

  internal fun hidden(background: Background) {
    backgrounds -= background
  }

  private companion object {
    /** Where black and white text have the same contrast on a background (WCAG): dark icons above it, light ones below. */
    const val LIGHT = 0.179f
  }
}

/** Where the guest's widgets report to; null: the host does not ask. */
internal val LocalGuestSystemBars = staticCompositionLocalOf<GuestSystemBars?> { null }

/** Below a guest theme that is reported, or in a window of its own: a theme in there is not the page's. */
internal val LocalGuestThemeReported = staticCompositionLocalOf { false }

/** [content] with what the guests in it say about the system bars. The host puts it around everything it shows of a guest. */
@KeliverExperimentalApi
@Composable
public fun GuestSystemBars(content: @Composable (GuestSystemBars) -> Unit) {
  val bars = remember { GuestSystemBars() }
  val leftBehind = bars.leftBehind
  // A channel nobody carries any more belongs to a guest that is gone (its code was replaced); one that only moves is back at once.
  LaunchedEffect(leftBehind) {
    if (leftBehind.isEmpty()) return@LaunchedEffect
    delay(MOVE_MILLIS.milliseconds)
    leftBehind.forEach(bars::forget)
  }
  CompositionLocalProvider(LocalGuestSystemBars provides bars, LocalGuestThemeReported provides false) { content(bars) }
}

private const val MOVE_MILLIS = 500

/** This widget carries [channel]. */
@Composable
internal fun CarrySystemBars(bars: GuestSystemBars, channel: String) {
  DisposableEffect(bars, channel) {
    bars.carried(channel)
    onDispose { bars.left(channel) }
  }
}

/** The page's background, while it is on show: not in a hidden entry of a retained stack, nor beneath a cached frame or another app. */
@Composable
internal fun ReportGuestBackground(bars: GuestSystemBars, color: Color) {
  if (!LocalContentShown.current || LocalRetainedHidden.current || !color.isSpecified) return
  val background = remember(bars) { GuestSystemBars.Background(color) }
  SideEffect { background.color = color }
  DisposableEffect(bars, background) {
    bars.shown(background)
    onDispose { bars.hidden(background) }
  }
}

/** A dialog's or a sheet's theme says nothing about the page beneath the bars. */
@Composable
internal fun NoGuestBackground(content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalGuestThemeReported provides true, content = content)
}
