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
package dev.keliver.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.RedwoodCodegenApi

/**
 * How a screen that is not always at the same place in the composition finds what it saved at another one: keliver-nav provides it around
 * the screen of a prepared kind, for the registries within the screen. By default a registry is itself.
 */
@RedwoodCodegenApi
public val LocalMovedSavedState: ProvidableCompositionLocal<(SaveableStateRegistry) -> SaveableStateRegistry> =
  staticCompositionLocalOf { { it } }

/**
 * The [content] of a `SaveableStateHolder.SaveableStateProvider` of Keliver's own (a lazy list's row, a back stack's entry), so that what
 * it saves is found wherever its screen is composed ([LocalMovedSavedState]). An app's own holder needs it only in a prepared kind.
 */
@RedwoodCodegenApi
@Composable
public fun NestedSavedState(content: @Composable () -> Unit) {
  val registry = LocalSaveableStateRegistry.current
  val moved = LocalMovedSavedState.current
  // Always composed, moved or not: the keys of what is below depend on it.
  CompositionLocalProvider(
    LocalSaveableStateRegistry provides remember(registry, moved) { registry?.let(moved) },
    content = content,
  )
}
