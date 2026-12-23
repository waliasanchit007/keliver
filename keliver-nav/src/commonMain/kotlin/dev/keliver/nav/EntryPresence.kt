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
@file:OptIn(ExperimentalKeliverBackApi::class, ExperimentalKeliverNavApi::class)

package dev.keliver.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalKeliverScreenPresence

/**
 * A retained entry's presence: seen while its lifecycle is Visible and, when the stack is nested in another screen's entry
 * ([enclosing], a kind's included), while that one is seen; its visit and its end are the enclosing screen's too.
 */
internal class EntryPresence(
  private val lifecycle: State<KeliverNavEntryLifecycle>,
  private val enclosing: KeliverScreenPresence? = null,
) : KeliverScreenPresence {
  private var gone by mutableStateOf(false)
  override val isSeen: Boolean get() = lifecycle.value == KeliverNavEntryLifecycle.Visible && enclosing?.isSeen != false
  override val visit: Int get() = enclosing?.visit ?: 0
  override val isGone: Boolean get() = gone || enclosing?.isGone == true

  fun leave() {
    gone = true
  }
}

@Composable
internal fun rememberEntryPresence(lifecycle: State<KeliverNavEntryLifecycle>): EntryPresence {
  val enclosing = LocalKeliverScreenPresence.current
  val presence = remember(lifecycle, enclosing) { EntryPresence(lifecycle, enclosing) }
  DisposableEffect(presence) { onDispose { presence.leave() } }
  return presence
}
