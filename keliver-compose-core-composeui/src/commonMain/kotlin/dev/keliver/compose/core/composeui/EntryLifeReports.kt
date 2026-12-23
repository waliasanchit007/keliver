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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.snapshotFlow

/**
 * NF5 B2 (docs/SHOW_BEFORE_COMPUTE.md 3.3 and 3.5, M6; gate B-9): the container counts what becomes of every entry it keeps, as
 * `(name, kind, detail)` reports on the host's [LocalRevealReports] (the seam the reveal's counts already use; null: nothing
 * is watched and nothing costs).
 *
 * - `nav.parked` (`kind`, no detail): a kind's entry went from `Shown` or `Retained` back to `Prepared`: the guest popped it and
 *   kept it, so the next open composes nothing.
 * - `nav.disposed` (`kind`, `detail`): an entry left the container. `detail` says how it was last seen:
 *   - `removedShown`: a kind's entry removed while it was `Shown` or `Retained`: what the host SAW. Usually the guest disposed it
 *     instead of parking it (the park check found a coroutine of the visit still alive, so the next open composes inline), but the
 *     wire carries no dispose reason (no schema or lock change was made for this), so a `replaceAll` or a pop-to that disposes a
 *     shown kind's entry reads the same: the host cannot say "leaked". The guest's `KeliverNavListener.disposed(kind, leaked)` is
 *     the exact flag, and B-9 reads that one; this is the count a release build has.
 *   - `dropped`: a kind's entry removed while it was `Prepared` (prepared or parked, then dropped: memory, background, `discard`).
 *   - `popped`: an entry of no kind. Such an entry is never parked, so every pop of an ordinary screen is one of these; the count
 *     is what a screen without a kind costs, and the ratio against `nav.parked` is the dashboard's.
 *
 * `kind` is the kind's id, "" for an entry of none. Entries are compared between snapshots of the container's state, so a change that
 * is made and undone inside one frame, or an entry added and removed inside one frame, is not seen.
 */
internal suspend fun ComposeUiExtraRetained.watchEntryLife(report: (name: String, kind: String, detail: String?) -> Unit) {
  var seen = emptyList<SeenEntry>()
  var first = true
  snapshotFlow {
    entries.widgets.mapNotNull { (it as? ComposeUiExtraRetainedEntry)?.let { entry -> SeenEntry(entry, entry.state, entry.kind) } }
  }.collect { now ->
    // The entries present when the watch starts are the baseline: nothing is reported about what the container already held.
    if (!first) {
      for (before in seen) {
        val after = now.firstOrNull { it.entry === before.entry }
        if (after == null) {
          report("nav.disposed", before.kind, disposalDetail(before))
        } else if (after.kind.isNotEmpty() && after.state == ENTRY_STATE_PREPARED &&
          (before.state == ENTRY_STATE_SHOWN || before.state == ENTRY_STATE_RETAINED)
        ) {
          report("nav.parked", after.kind, null)
        }
      }
    }
    first = false
    seen = now
  }
}

private fun disposalDetail(last: SeenEntry): String = when {
  last.kind.isEmpty() -> "popped"
  last.state == ENTRY_STATE_PREPARED -> "dropped"
  else -> "removedShown"
}

/** An entry as one snapshot saw it: equal only to itself with the same state and kind, so a change is an emission. */
private data class SeenEntry(val entry: ComposeUiExtraRetainedEntry, val state: Int, val kind: String)
