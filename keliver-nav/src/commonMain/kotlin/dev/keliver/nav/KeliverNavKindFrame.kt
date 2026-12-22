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
package dev.keliver.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.coroutines.CoroutineContext

/**
 * An entry's state as a kind's frame declares it to the host (the container's `Shown`, `Retained`, `Prepared`; I14).
 * New values may be added in any release while the API is experimental (B4's reveal is one), so a frame's `when` over
 * it must expect that.
 */
@ExperimentalKeliverNavKindApi
public enum class KeliverNavEntryState {
  /** The entry on screen. */
  Shown,

  /** Composed below the shown one; a back target. */
  Retained,

  /** Composed ahead of use: never placed or drawn, never a back target. */
  Prepared,
}

/**
 * A [KeliverNavHostFrame] whose container applies a guest-declared entry state and epoch (the host
 * feature `keliver.nav.retainedContainer@2`, NF5 B0, I14) and whose entries' content another
 * composition can supply. keliver-nav knows no widgets; the frame, from code that knows its schema
 * ([dev.keliver.nav.core.CoreKeliverNavFrame] for the core schema), emits them.
 *
 * keliver-nav uses these hooks instead of [HostEntry], and only when the host declares
 * `keliver.nav.retainedContainer@2`; [HostStack] is the container, as for any host frame. An entry
 * declares its [state] and [epoch] on its node; the content under it carries the same epoch in its
 * [EpochRoot], and the host takes the state into effect only when both agree (the epoch rule, I14).
 *
 * A frame that implements the plain [KeliverNavHostFrame] stays valid and is never asked for these.
 */
@ExperimentalKeliverNavKindApi
@OptIn(ExperimentalKeliverNavRetentionApi::class)
@Stable
public interface KeliverNavKindFrame : KeliverNavHostFrame {
  /**
   * The node of a prepared kind's entry, with **no content**: another composition supplies it, through
   * [EntryContent]. [onNode] is called with the node (at apply, possibly again later) so that composition
   * can be rooted under it.
   */
  @Composable
  public fun KindEntry(
    entryId: String,
    state: KeliverNavEntryState,
    epoch: Int,
    hostBack: Boolean,
    /** The id of the entry's kind where the host declares `keliver.nav.reveal@1` (NF5 B4c), so a row marked `revealsPrepared(kind)` finds it; "" otherwise. */
    kind: String,
    onNode: (Any) -> Unit,
  )

  /**
   * An entry whose content the main composition supplies (an ordinary screen, in a host that has kinds): its node declaring
   * [state] and [epoch], and [content] under an [EpochRoot] of [epoch]. Every entry of such a container declares, or the
   * container's order rule would apply to the whole.
   */
  @Composable
  public fun DeclaredEntry(
    entryId: String,
    state: KeliverNavEntryState,
    epoch: Int,
    hostBack: Boolean,
    content: @Composable () -> Unit,
  )

  /**
   * The entry's slot for child widgets, which an entry's own composition wraps around its content: its root is the node
   * of [KindEntry]. The slot belongs to the schema, so keliver-nav cannot emit it.
   */
  @Composable
  public fun EntryContent(content: @Composable () -> Unit)

  /**
   * The content's only root: it carries the [epoch] the content below it was composed for, and [paneTitle], the screen's name
   * for a screen reader ([KeliverNavKind.paneTitle]) while a route is BOUND to the entry; null for the shell, a parked entry and
   * a kind with no title. A frame that can put a pane title on its root does so here, and sends nothing more for a null one.
   */
  @Composable
  public fun EpochRoot(epoch: Int, paneTitle: String?, content: @Composable () -> Unit)
}

/**
 * Where an entry composition's recomposer loop runs, as a factory called once per composition (so a
 * harness can give each its own frame clock and drive the compositions in any order, as the epoch rule
 * is tested). Null (the default): the context of the host's composition, so the entries share the
 * guest's frame clock. For harnesses only (hence the opt-in): an app has no use for it.
 */
@KeliverNavTestingApi
public val LocalKeliverNavEntryLoopContext: ProvidableCompositionLocal<(() -> CoroutineContext)?> =
  staticCompositionLocalOf { null }
