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

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the user sees the screen this part of the composition belongs to. Provided by navigation that composes screens
 * ahead of, or behind, the one on screen (keliver-nav); null elsewhere, which means seen. A guest's platform commands
 * (haptics, the keyboard, links, the clipboard, focus) from a screen that is not seen wait until it is.
 */
@ExperimentalKeliverBackApi
public interface KeliverScreenPresence {
  /** Snapshot state: whether the screen is on screen now. */
  public val isSeen: Boolean

  /** The visit the screen is in; a change means the visit held commands were sent in has ended. */
  public val visit: Int

  /** Snapshot state: the screen left composition. */
  public val isGone: Boolean
}

@ExperimentalKeliverBackApi
public val LocalKeliverScreenPresence: ProvidableCompositionLocal<KeliverScreenPresence?> = staticCompositionLocalOf { null }
