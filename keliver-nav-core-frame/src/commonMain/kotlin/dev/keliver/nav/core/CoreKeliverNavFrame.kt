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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.RedwoodComposeContent
import dev.keliver.compose.RedwoodComposeNode
import dev.keliver.compose.WidgetNode
import dev.keliver.compose.core.compose.ExtraContentEpoch
import dev.keliver.compose.core.compose.ExtraRetained
import dev.keliver.compose.core.compose.ExtraRetainedEntry
import dev.keliver.compose.core.widget.ExtraRetainedEntry as ExtraRetainedEntryWidget
import dev.keliver.compose.core.widget.KeliverComposeCoreWidgetFactoryOwner
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.ui.Modifier
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavEntryState
import dev.keliver.nav.KeliverNavKindFrame

/**
 * The stock frame of keliver-nav's prepared screens on the **core** schema (NF5 B2, docs/nf5-b2/DESIGN.md 5.4): the
 * retained container `ExtraRetained` and its entries, the entries' declared state and epoch (retained container 2, I14)
 * and the content root `ExtraContentEpoch`. Provide it to keliver-nav as the host frame of the app's defaults:
 *
 * ```
 * CompositionLocalProvider(
 *   LocalKeliverNavDefaults provides KeliverNavDefaults(
 *     hostFrame = CoreKeliverNavFrame,
 *     hostFrameFeature = KeliverHostFeatures.NAV_RETAINED_CONTAINER_2,
 *   ),
 * ) { … }
 * ```
 *
 * `hostFrameFeature` matters: the defaults look for `retainedContainer@1` (the host-back wiring) unless told otherwise, and the 0.5
 * host templates declare `@2` only, so without it this frame is never chosen on them.
 *
 * A host renders it only if it declares `keliver.nav.retainedContainer@2` (keliver-nav checks the feature before it
 * emits an entry through the kind hooks); with `@1` alone it is a plain host frame, as any other.
 */
@ExperimentalKeliverNavKindApi
@OptIn(ExperimentalKeliverNavRetentionApi::class)
public object CoreKeliverNavFrame : KeliverNavKindFrame {
  @Composable
  override fun HostStack(backHandled: Int, onBack: (entryId: String) -> Unit, content: @Composable () -> Unit) {
    ExtraRetained(backHandled = backHandled, onBack = onBack, modifier = Modifier.fillMaxSize()) { content() }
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
    onNode: (Any) -> Unit,
  ) {
    SubcomposedEntry(entryId, hostBack, state.code(), epoch, onNode)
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
  override fun EpochRoot(epoch: Int, content: @Composable () -> Unit) {
    ExtraContentEpoch(epoch = epoch, modifier = Modifier.fillMaxSize()) { content() }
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
  onNode: (Any) -> Unit,
) {
  val modifier = remember { Modifier.fillMaxSize() }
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

/** The entry's content children, as the generated `ExtraRetainedEntry` emits them. */
@OptIn(RedwoodCodegenApi::class)
@Composable
private fun EntryChildren(content: @Composable () -> Unit) {
  RedwoodComposeContent.Instance.Children(ExtraRetainedEntryWidget<Any>::content, content)
}
