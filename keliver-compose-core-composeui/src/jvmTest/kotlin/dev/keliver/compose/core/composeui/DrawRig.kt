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

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.widget.Widget

/** A content widget that counts what the container does with it. */
internal class DrawProbe(initialText: String) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  var text by mutableStateOf(initialText)
  var measures = 0
  var placements = 0
  var lastConstraints: Constraints? = null
  var lastWidth = 0
  var lastHeight = 0

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    Layout(content = { BasicText(text) }, modifier = incoming) { measurables, constraints ->
      measures++
      lastConstraints = constraints
      val placeables = measurables.map { it.measure(constraints) }
      lastWidth = placeables.maxOf { it.width }
      lastHeight = placeables.maxOf { it.height }
      layout(lastWidth, lastHeight) {
        placements++
        placeables.forEach { it.place(0, 0) }
      }
    }
  }
}

internal class DrawBack : HostBackDispatcher {
  val callbacks = mutableListOf<OnBackPressedCallback>()

  override fun onBackPressed() {
    press()
  }

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    callbacks += onBackPressedCallback
    return object : Cancellable {
      override fun cancel() {
        callbacks -= onBackPressedCallback
      }
    }
  }

  fun press(): Boolean {
    val callback = callbacks.lastOrNull { it.isEnabled } ?: return false
    callback.handleOnBackPressed()
    return true
  }
}

/** The container as the host's protocol applier builds it, driven by hand: one call is one applied batch. */
internal class DrawHost {
  val container = ComposeUiExtraRetained()
  val back = DrawBack()
  val backsToGuest = mutableListOf<String>()
  val probes = mutableMapOf<String, DrawProbe>()
  private val entries = mutableMapOf<String, ComposeUiExtraRetainedEntry>()

  init {
    container.onBack { backsToGuest += it }
  }

  /** The batch that creates an entry on top of the stack, declaring [state] at [epoch] (state 0 declares nothing). */
  fun addEntry(key: String, state: Int = 0, epoch: Int = 0, hostBack: Boolean = true) {
    val entry = ComposeUiExtraRetainedEntry()
    entry.key(key)
    entry.hostBack(hostBack)
    if (state != ENTRY_STATE_UNDECLARED) {
      entry.state(state)
      entry.epoch(epoch)
    }
    entries[key] = entry
    container.entries.insert(container.entries.widgets.size, entry)
  }

  /** The batch that removes an entry. */
  fun removeEntry(key: String) {
    val entry = entries.remove(key) ?: return
    val index = container.entries.widgets.indexOf(entry)
    container.entries.remove(index, 1)
    probes.remove(key)
  }

  /** The batch that moves an entry: its newest declared `(state, epoch)`. */
  fun declare(key: String, state: Int, epoch: Int) {
    entries.getValue(key).state(state)
    entries.getValue(key).epoch(epoch)
  }

  /** The batch that applies an entry's content root `ContentEpoch(epoch)` holding [text]. */
  fun content(key: String, epoch: Int, text: String) {
    val entry = entries.getValue(key)
    val root = entry.content.widgets.firstOrNull() as? ComposeUiExtraContentEpoch
    if (root == null) {
      val newRoot = ComposeUiExtraContentEpoch()
      newRoot.epoch(epoch)
      val probe = DrawProbe(text)
      probes[key] = probe
      newRoot.content.insert(0, probe)
      entry.content.insert(0, newRoot)
    } else {
      root.epoch(epoch)
      probes.getValue(key).text = text
    }
  }

  fun entry(key: String): ComposeUiExtraRetainedEntry = entries.getValue(key)

  fun effectiveOf(key: String): EffectiveState = container.effectiveState(container.entries.widgets.indexOf(entries.getValue(key)))
}

/** One apply, then the host's frame. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.batch(change: () -> Unit) {
  runOnIdle { change() }
  Snapshot.sendApplyNotifications()
  waitForIdle()
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.startHost(host: DrawHost, extra: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
  setContent {
    CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
      extra { host.container.value(Modifier.size(200.dp)) }
    }
  }
}
