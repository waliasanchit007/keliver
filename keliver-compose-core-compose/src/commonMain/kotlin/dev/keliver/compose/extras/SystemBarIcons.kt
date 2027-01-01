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
@file:OptIn(dev.keliver.compose.ExperimentalKeliverBackApi::class, dev.keliver.compose.ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.extras

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.internal.rememberPlatformChannel
import dev.keliver.compose.ui.platform.SystemBarRequest

/**
 * A Keliver extra, not Compose API: whether the icons of the system bars (the clock, the battery, the navigation buttons) are dark
 * while this screen is on show. In an Android app a screen sets `isAppearanceLightStatusBars` on its window, and on iOS its view
 * controller answers `preferredStatusBarStyle`; a guest has neither.
 *
 * Most screens need no call: without one the host takes dark icons on a `MaterialTheme` with a light background and light icons on a
 * dark one. Call it where that is wrong, as on a screen with a dark header in a light theme:
 *
 * ```
 * SystemBarIcons(darkStatusBarIcons = false)
 * ```
 *
 * It holds from when the screen is on show until it leaves; null leaves that bar to a call around this one, or to the host. iOS has
 * no icons in its navigation bar, so [darkNavigationBarIcons] does nothing there.
 *
 * Of several calls on show the last that spoke up counts, bar by bar. So give a call around the whole app its value from the start: one
 * that begins with null and speaks up later comes after the screens that have spoken by then.
 *
 * A host without [KeliverHostFeatures.SYSTEM_BARS_1] (0.5.0) keeps the icons it chose: the call does nothing there and says so once.
 */
@KeliverExperimentalApi
@Composable
public fun SystemBarIcons(darkStatusBarIcons: Boolean? = null, darkNavigationBarIcons: Boolean? = null) {
  if (KeliverHostFeatures.SYSTEM_BARS_1 !in LocalHostFeatures.current) {
    SideEffect { sayMissing() }
    return
  }
  val requests = rememberPlatformChannel().systemBars
  val seen = LocalKeliverScreenPresence.current?.isSeen ?: true
  val request = remember(requests) { SystemBarRequest() }
  DisposableEffect(requests, seen) {
    if (seen) requests.enter(request)
    onDispose { if (seen) requests.leave(request) }
  }
  SideEffect {
    request.darkStatus = darkStatusBarIcons
    request.darkNavigation = darkNavigationBarIcons
    requests.tell()
  }
}

private var missingSaid = false

private fun sayMissing() {
  if (missingSaid) return
  missingSaid = true
  println("keliver: `SystemBarIcons` needs the host feature ${KeliverHostFeatures.SYSTEM_BARS_1}, which this host has not declared; the system bars' icons stay as the host sets them.")
}
