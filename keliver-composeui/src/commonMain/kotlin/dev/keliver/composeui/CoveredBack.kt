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
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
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
 * A change of [covered] composes only the handlers again, and only on Android's older dispatcher; nothing in [content] is disposed. A dialog
 * that has a dispatcher of its own (Android's) keeps it.
 * - The navigation event dispatcher (iOS, the desktop, the web, Android from activity 1.12 on): [content] always has a child of the one
 *   around it, which is turned off and on. The handlers stay registered, in their order among all others. A back gesture that one of
 *   them follows when the content is covered ends with it.
 *   If the dispatcher around it changes, the old child is disposed: a handler that never changes its dispatcher gets no back from then on.
 * - Android's `OnBackPressedDispatcher` has no children: [content] is given one that nothing dispatches to while it is covered, and what
 *   was there before, usually nothing, while it is not ([coveredPlatformBack]). So the handlers are added again, as the newest, when it is
 *   on show. A back gesture that one of them follows when the content is covered is cancelled for it.
 * - A back that comes from neither (an app shown in [content] on iOS has a swipe of its own) reads [LocalBackCovered].
 */
@RedwoodCodegenApi
@Composable
public fun CoveredBack(covered: Boolean, content: @Composable () -> Unit) {
  val provided = listOfNotNull(
    LocalBackCovered provides (covered || LocalBackCovered.current),
    coveredNavigationEvents(covered),
    coveredPlatformBack(covered),
  ).toTypedArray()
  CompositionLocalProvider(*provided, content = content)
}

/** Whether a [CoveredBack] around this, however far out, is covered. */
@RedwoodCodegenApi
public val LocalBackCovered: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/** The platform's back dispatcher where it is not the navigation event one (Android), null where there is none. */
@Composable
internal expect fun coveredPlatformBack(covered: Boolean): ProvidedValue<*>?

@Composable
private fun coveredNavigationEvents(covered: Boolean): ProvidedValue<*>? {
  val parent = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return null
  val owner = remember(parent) { ChildOwner(parent, enabled = !covered) }
  SideEffect { ifNotDisposed { owner.navigationEventDispatcher.isEnabled = !covered } }
  DisposableEffect(owner) { onDispose { ifNotDisposed { owner.navigationEventDispatcher.dispose() } } }
  // The child also while nothing is covered: most handlers stay on the dispatcher they were first composed with, so it must not change.
  return provideInThisWindow(owner)
}

/** [owner] for the content and, unless they find one of their own (Android's), for the windows it opens. */
@Composable
internal expect fun provideInThisWindow(owner: ChildOwner): ProvidedValue<*>

/** The local behind an owner's `Local…Owner` object: it can be given a null or a computed value, which the object itself does not offer. */
internal fun <T : Any> ProvidedValue<T?>.nullableLocal(): ProvidableCompositionLocal<T?> {
  @Suppress("UNCHECKED_CAST") // What makes a ProvidedValue is a ProvidableCompositionLocal of its type.
  return compositionLocal as ProvidableCompositionLocal<T?>
}

/** A dispatcher is disposed with its parent, which the platform may do before the content leaves, and then throws whatever it is asked. */
private inline fun ifNotDisposed(block: () -> Unit) {
  try {
    block()
  } catch (_: IllegalStateException) {
  }
}

internal class ChildOwner(parent: NavigationEventDispatcher, enabled: Boolean) : NavigationEventDispatcherOwner {
  override val navigationEventDispatcher = NavigationEventDispatcher(parent).also { it.isEnabled = enabled }

  /** The owner of the window whose content this one covers, where windows have one each: another window keeps its own ([provideInThisWindow]). */
  var windowOwner: NavigationEventDispatcherOwner? = null
}
