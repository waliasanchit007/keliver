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

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.LifecycleOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner

/**
 * androidx cancels the gesture of a callback that is removed, and gives its end to the newest one that is enabled then. Activity 1.12 and
 * later look for a navigation event dispatcher first, which [CoveredBack] covers too.
 *
 * While nothing is covered the content gets the value that was there before. It is null when nobody provided one: each window then looks
 * for its owner from its own view, and a dialog finds the dialog.
 */
@Composable
internal actual fun coveredPlatformBack(covered: Boolean): ProvidedValue<*>? {
  val owner = LocalOnBackPressedDispatcherOwner.current ?: return null
  val nowhere = remember(owner) { UndispatchedOwner(owner) }
  val local = (LocalOnBackPressedDispatcherOwner provides nowhere).nullableLocal()
  val provided = local.current
  return local provides if (covered) nowhere else provided
}

/** Nothing sends a back to its dispatcher. */
private class UndispatchedOwner(owner: OnBackPressedDispatcherOwner) :
  OnBackPressedDispatcherOwner,
  LifecycleOwner by owner {
  override val onBackPressedDispatcher by lazy(LazyThreadSafetyMode.NONE) { OnBackPressedDispatcher() }
}

/**
 * Who reads the local gets the owner of the window it is in, if that is another one than this content's (a dialog's), else [owner]. An
 * owner that an app provided itself, which its dialogs get too, is replaced in all of them.
 */
@Composable
internal actual fun provideInThisWindow(owner: ChildOwner): ProvidedValue<*> {
  val around = LocalNavigationEventDispatcherOwner.current
  val view = LocalView.current
  return remember(owner) {
    owner.windowOwner = if (around is ChildOwner) around.windowOwner else around?.takeIf { it === view.findViewTreeNavigationEventDispatcherOwner() }
    (LocalNavigationEventDispatcherOwner provides owner).nullableLocal().providesComputed {
      val windowOwner = owner.windowOwner?.let { LocalView.currentValue.findViewTreeNavigationEventDispatcherOwner() }
      if (windowOwner == null || windowOwner === owner.windowOwner) owner else windowOwner
    }
  }
}
