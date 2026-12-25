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
package dev.keliver.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.keliver.RedwoodCodegenApi

/**
 * [content] that may be composed without being on show (a kept screen beneath another, an app under a cached frame). While it is [covered]
 * no back handler of the platform's inside it takes a back press, whoever composed it: Material's own in an open drawer's sheet or an
 * expanded search bar, an app widget's `BackHandler`. Compose disposes such a screen, and its handlers with it.
 *
 * A change of [covered] composes only the handlers again, and only on Android's older dispatcher; nothing in [content] is disposed.
 * - The navigation event dispatcher: [content] always has a child of the one around it, which is turned off and on. The handlers stay
 *   registered, in their order among all others. A back gesture that one of them follows when the content is covered ends with it.
 * - Android's `OnBackPressedDispatcher` has no children: [content] gets one that nothing dispatches to while it is covered
 *   ([coveredPlatformBack]), so the handlers are added again, as the newest, when it is on show, as those of a screen that Compose
 *   composes again are. A back gesture that one of them follows when the content is covered is cancelled for it.
 */
@RedwoodCodegenApi
@Composable
public fun CoveredBack(covered: Boolean, content: @Composable () -> Unit) {
  val provided = listOfNotNull(coveredNavigationEvents(covered), coveredPlatformBack(covered)).toTypedArray()
  CompositionLocalProvider(*provided, content = content)
}

/** The platform's back dispatcher where it is not the navigation event one (Android), null where there is none. */
@Composable
internal expect fun coveredPlatformBack(covered: Boolean): ProvidedValue<*>?

@Composable
private fun coveredNavigationEvents(covered: Boolean): ProvidedValue<*>? {
  val parent = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return null
  // One for good: a NavigationBackHandler stays on the dispatcher it was first composed with, so another could never take its place.
  val owner = remember { ChildOwner(parent, enabled = !covered) }
  SideEffect { owner.navigationEventDispatcher.isEnabled = !covered }
  DisposableEffect(owner) { onDispose { owner.navigationEventDispatcher.dispose() } }
  return LocalNavigationEventDispatcherOwner provides owner
}

private class ChildOwner(parent: NavigationEventDispatcher, enabled: Boolean) : NavigationEventDispatcherOwner {
  override val navigationEventDispatcher = NavigationEventDispatcher(parent).also { it.isEnabled = enabled }
}
