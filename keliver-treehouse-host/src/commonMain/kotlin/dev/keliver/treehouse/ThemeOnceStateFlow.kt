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
package dev.keliver.treehouse

import dev.keliver.ui.ThemeSnapshot
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow

/**
 * The configurations a guest collects, with the theme snapshot (docs/COMPOSE_GENERATOR_DESIGN.md §42) sent only when it
 * changed. Zipline's bridge encodes every field of every emission, so a configuration that changes for another reason (the
 * keyboard's insets change every frame while it animates) would otherwise carry the whole theme each time.
 *
 * Per collector: the first configuration a collector receives carries the theme (a guest that starts, or restarts, always
 * gets it); a later one carries it only when it differs from the last one sent to that collector, else `theme` is null,
 * which a guest reads as "unchanged" (`ThemeSnapshotState`). A host that sends no theme (one that does not declare
 * `keliver.themeSnapshot@1`) sends null throughout: nothing changes for it.
 *
 * Why "null means unchanged" cannot lose a theme: the only place a value can be skipped is this collect, where the upstream
 * StateFlow conflates while an `emit` is suspended in the bridge, and the comparison below runs on what survived, against what
 * was actually SENT. Past it Zipline's bridge delivers in order: its guest-side StateFlow (`StateFlowSerializer.toStateFlow`)
 * collects a `channelFlow` whose `send` suspends the bridge call when the buffer is full and never drops.
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class ThemeOnceStateFlow(
  private val delegate: StateFlow<UiConfiguration>,
) : StateFlow<UiConfiguration> {
  override val replayCache: List<UiConfiguration> get() = delegate.replayCache

  /** The full current configuration, theme included: a reader of [value] is the host, not a bridge. */
  override val value: UiConfiguration get() = delegate.value

  override suspend fun collect(collector: FlowCollector<UiConfiguration>): Nothing {
    var lastSent: ThemeSnapshot? = null
    delegate.collect { configuration ->
      val theme = configuration.theme
      if (theme != null && theme == lastSent) {
        collector.emit(configuration.copy(theme = null))
      } else {
        if (theme != null) lastSent = theme
        collector.emit(configuration)
      }
    }
  }
}
