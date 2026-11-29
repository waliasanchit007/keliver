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

import dev.keliver.protocol.Change
import dev.keliver.protocol.Id
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.widget.Widget

/**
 * Where NF5's cached first frame listens to one content's traffic (docs/SHOW_BEFORE_COMPUTE.md 2.3,
 * 2.7). A [TreehouseView] may carry one ([TreehouseView.frameTap]); the content's binding then calls it,
 * on the UI thread, in the order a batch travels:
 *
 * 1. [batchReceived] with the guest's raw batch, before the host adapter gets it;
 * 2. the adapter applies it;
 * 3. [batchApplied].
 *
 * and passes the sink it hands the host adapter (the one that reaches the guest) through [eventSink],
 * so every event a widget sends, whatever window it was sent from, is seen. [adapterCreated] says,
 * once per binding, how to reach the host widgets of a node.
 *
 * Every function has a do-nothing default, so a tap implements what it needs. A content with no tap
 * pays one null check per batch.
 */
@KeliverFrameFoldApi
public interface FrameTap {
  public fun batchReceived(changes: List<Change>) {}

  public fun batchApplied() {}

  public fun adapterCreated(widgets: HostedWidgets) {}

  /** [delegate] wrapped; the default does not wrap. */
  public fun eventSink(delegate: UiEventSink): UiEventSink = delegate
}

/** Several taps as one, called in order. */
@KeliverFrameFoldApi
public class CompositeFrameTap(private val taps: List<FrameTap>) : FrameTap {
  public constructor(vararg taps: FrameTap) : this(taps.toList())

  override fun batchReceived(changes: List<Change>) {
    for (tap in taps) tap.batchReceived(changes)
  }

  override fun batchApplied() {
    for (tap in taps) tap.batchApplied()
  }

  override fun adapterCreated(widgets: HostedWidgets) {
    for (tap in taps) tap.adapterCreated(widgets)
  }

  override fun eventSink(delegate: UiEventSink): UiEventSink =
    taps.fold(delegate) { sink, tap -> tap.eventSink(sink) }
}

/**
 * A [HostedWidgets] whose answer comes from the adapter the content creates later: a
 * [FrameRecorder] is built before its content's adapter exists, so it is given this, and
 * [RecordingFrameTap] fills it in. Until then, and after [clear], nothing has a widget.
 */
@KeliverFrameFoldApi
public class LateHostedWidgets : HostedWidgets {
  private var delegate: HostedWidgets? = null

  public fun set(widgets: HostedWidgets) {
    delegate = widgets
  }

  public fun clear() {
    delegate = null
  }

  override fun widgetsUnder(id: Id): Map<Int, Widget<*>> = delegate?.widgetsUnder(id) ?: emptyMap()
}

/**
 * [recorder] as a tap: its batches, and its event sink around the content's, which is what makes an
 * accessibility action (a TalkBack double-tap calls the widget's handler directly, no pointer event) and
 * a tap inside a dialog or popup window (a separate window the root's input observer never sees) count
 * as input before the `ready` edge. [widgets] is the [LateHostedWidgets] the recorder was built with.
 */
@KeliverFrameFoldApi
public class RecordingFrameTap(
  private val recorder: FrameRecorder,
  private val widgets: LateHostedWidgets,
) : FrameTap {
  override fun batchReceived(changes: List<Change>) {
    recorder.batchReceived(changes)
  }

  override fun batchApplied() {
    recorder.batchApplied()
  }

  override fun adapterCreated(widgets: HostedWidgets) {
    this.widgets.set(widgets)
  }

  override fun eventSink(delegate: UiEventSink): UiEventSink = recorder.eventSink(delegate)
}
