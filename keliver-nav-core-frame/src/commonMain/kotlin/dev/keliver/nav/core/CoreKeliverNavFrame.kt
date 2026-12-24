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
@file:OptIn(ExperimentalKeliverNavApi::class, KeliverExperimentalApi::class, RedwoodCodegenApi::class, KeliverGeneratedApi::class)

package dev.keliver.nav.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.RedwoodComposeContent
import dev.keliver.compose.RedwoodComposeNode
import dev.keliver.compose.WidgetNode
import dev.keliver.compose.core.compose.ExtraContentEpoch
import dev.keliver.compose.core.compose.ExtraRetainedEntry
import dev.keliver.compose.core.widget.ExtraRetained as ExtraRetainedWidget
import dev.keliver.compose.core.widget.ExtraRetainedEntry as ExtraRetainedEntryWidget
import dev.keliver.compose.core.widget.KeliverComposeCoreWidgetFactoryOwner
import dev.keliver.compose.extras.entryKindWire
import dev.keliver.compose.foundation.LocalContentVisit
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.semantics.paneTitle
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavEntryState
import dev.keliver.nav.KeliverNavRevealEvents
import dev.keliver.nav.KeliverNavRevealFrame
import dev.keliver.nav.KeliverNavRevealStackParams
import dev.keliver.nav.KeliverNavRevealWire

/**
 * The stock frame of keliver-nav's prepared screens on the **core** schema (NF5 B2, docs/nf5-b2/DESIGN.md 5.4): the
 * retained container `ExtraRetained` and its entries, the entries' declared state and epoch (retained container 2, I14)
 * and the content root `ExtraContentEpoch`. Provide it to keliver-nav as the host frame of the app's defaults:
 *
 * ```
 * CompositionLocalProvider(
 *   LocalKeliverNavDefaults provides KeliverNavDefaults(hostFrame = CoreKeliverNavFrame),
 * ) { … }
 * ```
 *
 * The defaults choose this frame on a host that declares `retainedContainer@2` (every 0.5 host template) or `@1`: the app names no
 * host feature.
 *
 * A host renders it only if it declares `keliver.nav.retainedContainer@2` (keliver-nav checks the feature before it
 * emits an entry through the kind hooks); with `@1` alone it is a plain host frame, as any other.
 */
@ExperimentalKeliverNavApi
public object CoreKeliverNavFrame : KeliverNavRevealFrame {
  @Composable
  override fun HostStack(backHandled: Int, onBack: (entryId: String) -> Unit, content: @Composable () -> Unit) {
    // Not the generated `ExtraRetained(...)`: since extras level 6 it sets the reveal's five members too, defaults included,
    // and an app without reveals must send what it always sent (a golden in core-composeui holds that).
    RetainedStack(backHandled, onBack, null, null, content)
  }

  @Composable
  override fun RevealStack(
    backHandled: Int,
    onBack: (entryId: String) -> Unit,
    reveal: KeliverNavRevealStackParams,
    content: @Composable () -> Unit,
  ) {
    // Not started (no row marked yet): the reveal's members stay unset, as in HostStack, on the very same node.
    RetainedStack(backHandled, onBack, if (reveal.started) reveal.wire else null, if (reveal.started) reveal.events else null, content)
  }

  @Composable
  override fun HostEntry(entryId: String, hostBack: Boolean, content: @Composable () -> Unit) {
    ExtraRetainedEntry(key = entryId, hostBack = hostBack, modifier = Modifier.fillMaxSize()) { content() }
  }

  @Composable
  override fun Stack(content: @Composable () -> Unit) {
    HostStack(0, {}, content)
  }

  @Composable
  override fun Entry(visible: Boolean, content: @Composable () -> Unit) {
    HostEntry("", false, content)
  }

  @Composable
  override fun KindEntry(
    entryId: String,
    state: KeliverNavEntryState,
    epoch: Int,
    hostBack: Boolean,
    kind: String,
    onNode: (Any) -> Unit,
  ) {
    SubcomposedEntry(entryId, hostBack, state.code(), epoch, kind, onNode)
  }

  @Composable
  override fun DeclaredEntry(
    entryId: String,
    state: KeliverNavEntryState,
    epoch: Int,
    hostBack: Boolean,
    content: @Composable () -> Unit,
  ) {
    ExtraRetainedEntry(
      key = entryId,
      hostBack = hostBack,
      state = state.code(),
      epoch = epoch,
      modifier = Modifier.fillMaxSize(),
    ) {
      ExtraContentEpoch(epoch = epoch, modifier = Modifier.fillMaxSize()) { content() }
    }
  }

  @Composable
  override fun EntryContent(content: @Composable () -> Unit) {
    EntryChildren(content)
  }

  @Composable
  override fun EpochRoot(epoch: Int, paneTitle: String?, content: @Composable () -> Unit) {
    // A kind with no title sends exactly what it always did (the same modifier; a golden holds that). A title is a semantics
    // modifier on the root: Compose announces a pane when its title appears, so TalkBack and VoiceOver say the screen's name once
    // per visit. Remembered by title, so the same title is the same modifier and nothing is resent for it.
    val modifier = remember(paneTitle) {
      if (paneTitle == null) Modifier.fillMaxSize() else Modifier.fillMaxSize().semantics { this.paneTitle = paneTitle }
    }
    ExtraContentEpoch(epoch = epoch, modifier = modifier) {
      // One instance serves item after item: prepared at 1, then two epochs a visit (bound at 2, parked at 3, bound at 4, ...).
      // The number changes at the park, so the states remembered by it are made anew while nobody waits, not at the open (a tap so
      // quick after the back that the content was not told of the park yet brings both at once).
      CompositionLocalProvider(LocalContentVisit provides (epoch - 1) / 2, content = content)
    }
  }
}

/** The core schema's `ENTRY_STATE_*` (`ExtraRetainedEntry.state`). */
private fun KeliverNavEntryState.code(): Int = when (this) {
  KeliverNavEntryState.Shown -> 1
  KeliverNavEntryState.Retained -> 2
  KeliverNavEntryState.Prepared -> 3
}

/**
 * An entry of the core container whose CONTENT another composition supplies: the main composition emits the node (its
 * [state] and [epoch] declared) with no children, and hands it to [onNode] when it is applied. The composition that
 * supplies the content roots itself under the node with [EntryChildren].
 */
@OptIn(RedwoodCodegenApi::class)
@Composable
private fun SubcomposedEntry(
  key: String,
  hostBack: Boolean,
  state: Int,
  epoch: Int,
  kind: String,
  onNode: (Any) -> Unit,
) {
  // Level 7: the kind's id travels as a modifier of the entry, only where the host reveals (kind is "" elsewhere), so an entry of
  // no kind, and every guest that declares none, sends the bytes it always did.
  val modifier = remember(kind) { if (kind.isEmpty()) Modifier.fillMaxSize() else Modifier.fillMaxSize().entryKindWire(kind) }
  RedwoodComposeNode<KeliverComposeCoreWidgetFactoryOwner<Any>, ExtraRetainedEntryWidget<Any>, Any>(
    factory = { it.KeliverComposeCore.ExtraRetainedEntry() },
    update = {
      set(key) {
        recordChanged()
        widget.key(it)
      }
      set(hostBack) {
        recordChanged()
        widget.hostBack(it)
      }
      set(state) {
        recordChanged()
        widget.state(it)
      }
      set(epoch) {
        recordChanged()
        widget.epoch(it)
      }
      set(modifier, WidgetNode.SetModifiers)
      set(onNode) { it(this) }
    },
    content = {},
  )
}

/**
 * The retained container, as the generated `ExtraRetained` composable emits it up to extras level 5: the two properties, the
 * modifier and the entries. With [wire] and [events] it sets the reveal's members as well (level 6): the guest's two texts, and
 * the three events forwarded to keliver-nav. Without them it sets none, so the container's node is exactly what it was.
 */
@OptIn(RedwoodCodegenApi::class)
@Composable
private fun RetainedStack(
  backHandled: Int,
  onBack: (String) -> Unit,
  wire: KeliverNavRevealWire?,
  events: KeliverNavRevealEvents?,
  content: @Composable () -> Unit,
) {
  val modifier = remember { Modifier.fillMaxSize() }
  val reveal = remember(events) { events?.let { e -> { token: Int, key: String -> e.reveal(token, key) } } }
  val cancel = remember(events) { events?.let { e -> { token: Int -> e.cancelReveal(token) } } }
  val live = remember(events) { events?.let { e -> { token: Int -> e.revealLive(token) } } }
  RedwoodComposeNode<KeliverComposeCoreWidgetFactoryOwner<Any>, ExtraRetainedWidget<Any>, Any>(
    factory = { it.KeliverComposeCore.ExtraRetained() },
    update = {
      set(backHandled) {
        recordChanged()
        widget.backHandled(it)
      }
      set(onBack) {
        recordChanged()
        widget.onBack(it)
      }
      // The reveal's five members: always the same five `set` calls (the slots of an update must not change with a condition), but
      // each does nothing while its value is null, so a stack whose reveal has not started sends what a plain one sends, and the
      // first marked row sets all five on the same node.
      set(wire?.answers) {
        if (it != null) {
          recordChanged()
          widget.revealAnswers(it)
        }
      }
      set(wire?.ack) {
        if (it != null) {
          recordChanged()
          widget.revealAck(it)
        }
      }
      set(reveal) {
        if (it != null) {
          recordChanged()
          widget.reveal(it)
        }
      }
      set(cancel) {
        if (it != null) {
          recordChanged()
          widget.cancelReveal(it)
        }
      }
      set(live) {
        if (it != null) {
          recordChanged()
          widget.revealLive(it)
        }
      }
      set(modifier, WidgetNode.SetModifiers)
    },
    content = {
      Children(ExtraRetainedWidget<Any>::entries) { content() }
    },
  )
}

/** The entry's content children, as the generated `ExtraRetainedEntry` emits them. */
@OptIn(RedwoodCodegenApi::class)
@Composable
private fun EntryChildren(content: @Composable () -> Unit) {
  RedwoodComposeContent.Instance.Children(ExtraRetainedEntryWidget<Any>::content, content)
}
