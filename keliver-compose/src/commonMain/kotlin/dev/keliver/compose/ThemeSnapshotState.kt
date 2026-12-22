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
 * The host's theme snapshot as the guest reads it (docs/COMPOSE_GENERATOR_DESIGN.md §44). Each [RedwoodComposition] is a
 * [Source] that records the latest snapshot its host sent; [current] is the snapshot of the source that wrote most
 * recently among the LIVE ones (last writer wins), and only when the last source closes does a read fall back to the
 * baseline. So one composition closing (a hidden content of the same guest, a retained screen) never resets another's
 * theme. A read of [current] is a Compose state read: the scope that reads it, and no other, recomposes when the value
 * changes.
 *
 * One holder per guest runtime, shared by all its compositions: reads are not composable (`Color.luminance()` is a plain
 * function), so they cannot ask "which composition am I in". Compositions of one guest share one host, hence one theme;
 * where they do not (two hosts' themes in one runtime) the last writer decides. Sources are touched on the guest's own
 * thread only.
 *
 * Host-side plumbing, behind [ExperimentalKeliverHostFeaturesApi] like the other host features: an app author reads
 * a theme value through Compose's own API (`MaterialTheme`, `Color.luminance()`), never through this object.
 */
@ExperimentalKeliverHostFeaturesApi
public object ThemeSnapshotState {
  private var snapshot: ThemeSnapshot? by mutableStateOf(null)

  /** The live sources, the one that wrote last at the end. */
  private val sources = mutableListOf<Source>()

  /** The host's snapshot, or [ThemeSnapshot.Baseline] while no live composition has been sent one. */
  public val current: ThemeSnapshot get() = snapshot ?: ThemeSnapshot.Baseline

  /** One composition's view of its host's theme. */
  internal class Source {
    private var theme: ThemeSnapshot? = null

    /** A null [value] is "unchanged" (the host sends the theme only when it changed): the last one is kept. */
    fun update(value: ThemeSnapshot?) {
      if (value == null) return
      theme = value
      // The newest writer last, so closing another source falls back to the most recent of those that remain.
      sources.remove(this)
      sources.add(this)
      publish()
    }

    fun close() {
      sources.remove(this)
      publish()
    }

    internal val latest: ThemeSnapshot? get() = theme
  }

  internal fun open(): Source = Source().also { sources.add(it) }

  private fun publish() {
    val next = sources.lastOrNull { it.latest != null }?.latest
    if (snapshot != next) snapshot = next
  }
}
