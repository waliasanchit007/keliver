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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.ui.ThemeSnapshot

/**
 * The host's theme snapshot as the guest reads it (docs/COMPOSE_GENERATOR_DESIGN.md §42). [RedwoodComposition] writes it
 * from each `UiConfiguration` the host sends (before the first composition, then on a change); a read of [current]
 * is a Compose state read, so the scope that reads it, and no other, recomposes when the theme changes. One per
 * guest runtime (a guest has one composition); a JVM that runs several guests shares it.
 */
public object ThemeSnapshotState {
  private var snapshot: ThemeSnapshot? by mutableStateOf(null)

  /** The host's snapshot, or [ThemeSnapshot.Baseline] while the host has sent none. */
  public val current: ThemeSnapshot get() = snapshot ?: ThemeSnapshot.Baseline

  /** True once a host has sent a snapshot. */
  public val isFromHost: Boolean get() = snapshot != null

  /** Called by the composition; also resets it with null. */
  public fun update(theme: ThemeSnapshot?) {
    if (snapshot != theme) snapshot = theme
  }
}
