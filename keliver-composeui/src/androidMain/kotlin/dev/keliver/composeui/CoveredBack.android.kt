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
import androidx.lifecycle.LifecycleOwner

/**
 * androidx cancels the gesture of a callback that is removed, and gives its end to the newest one that is enabled then. Activity 1.12 and
 * later look for a navigation event dispatcher first, which [CoveredBack] covers too.
 */
@Composable
internal actual fun coveredPlatformBack(covered: Boolean): ProvidedValue<*>? {
  val owner = LocalOnBackPressedDispatcherOwner.current ?: return null
  val nowhere = remember(owner) { lazy(LazyThreadSafetyMode.NONE) { UndispatchedOwner(owner) } }
  return LocalOnBackPressedDispatcherOwner provides if (covered) nowhere.value else owner
}

/** Nothing sends a back to its dispatcher. */
private class UndispatchedOwner(owner: OnBackPressedDispatcherOwner) :
  OnBackPressedDispatcherOwner,
  LifecycleOwner by owner {
  override val onBackPressedDispatcher = OnBackPressedDispatcher()
}
