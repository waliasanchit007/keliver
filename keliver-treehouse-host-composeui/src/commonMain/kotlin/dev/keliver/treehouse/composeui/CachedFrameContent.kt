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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class, RedwoodCodegenApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import dev.keliver.RedwoodCodegenApi
import dev.keliver.composeui.CoveredBack
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.UiChange
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameRead
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.StoredFrame
import dev.keliver.treehouse.TreeWeightLimit
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.WidgetSystem
import dev.keliver.widget.compose.ComposeWidgetChildren
import dev.keliver.widget.compose.LocalContentShown
import dev.keliver.widget.compose.LocalFrameReplay
import kotlinx.serialization.json.Json

/**
 * The store's answer for [key], read once per composition of the caller's `remember`, or null (docs/
 * SHOW_BEFORE_COMPUTE.md 2.10, I1): nothing for a restored binding (a non-null [stateSnapshotId]
 * means the guest may restore a screen other than the one first drawn). A miss says why in the
 * [FrameRead.Miss] (the host's telemetry reports the reason, never content); a [FrameRead.Hit] carries
 * the frame for [CachedFrameContent]. The store has already checked the whole key and the frame's age
 * before it decodes.
 */
@KeliverFrameFoldApi
public fun readCachedFrameResult(
  store: FrameStore,
  cacheName: String,
  key: FrameKey,
  stateSnapshotId: StateSnapshot.Id,
): FrameRead? = if (stateSnapshotId.value != null) null else store.read(cacheName, key)

/**
 * NF5 A4b: draws a stored frame (docs/SHOW_BEFORE_COMPUTE.md 2.5, 2.6; invariants I3, I5, I11).
 *
 * - **Replayed through a fresh adapter** with [widgetSystem], which must be built over an image loader
 *   that can only read the disk cache (the host builds it; nothing here can make a request). The
 *   frame's widgets read [LocalFrameReplay] (true), and [LocalContentShown] is false.
 * - **Inert** (I3). An overlay above the frame consumes every pointer press, move and wheel event
 *   (nothing reaches the frame's widgets, so nothing reaches any guest: ids differ across runs) and
 *   shows the [indicator] at the first touch or scroll. The container is unfocusable (no keyboard
 *   opens; a text field is never replayed), its events go nowhere, and its semantics are one node,
 *   [loadingLabel], a polite live region, with no actions.
 * - **Never throws on a bad frame.** An unknown widget, modifier, property or children tag, or a
 *   failure while applying, discards the frame: nothing is drawn and [handOff] (when given) says
 *   [HandOffReason.Discarded].
 * - **Bounded** (I12): [handOff] starts its frame limit at the first draw of this frame.
 *
 * Draws nothing when [frame] is null. Compose it only while [FrameHandOff.isFrameUp].
 */
@KeliverFrameFoldApi
@Composable
public fun CachedFrameContent(
  frame: StoredFrame?,
  widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
  hostProtocolFactory: HostProtocol.Factory,
  guestVersion: RedwoodVersion,
  modifier: Modifier = Modifier,
  json: Json = Json { ignoreUnknownKeys = true },
  handOff: FrameHandOff? = null,
  loadingLabel: String = "Loading",
  indicator: @Composable () -> Unit = { FrameIndicator() },
) {
  if (frame == null) {
    // Nothing to draw: the live tree is not held hidden for it (M4); the hand-off ends at once.
    LaunchedEffect(Unit) { handOff?.discarded() }
    return
  }
  val prepared = remember(frame, widgetSystem, hostProtocolFactory) {
    PreparedFrame.prepare(frame, widgetSystem, hostProtocolFactory, guestVersion, json)
  }
  DisposableEffect(prepared) { onDispose { prepared?.close() } }
  if (prepared == null) {
    LaunchedEffect(Unit) { handOff?.discarded() }
    return
  }
  var indicatorShown by remember(prepared) { mutableStateOf(false) }
  LaunchedEffect(prepared) {
    // Drawn once the first frame after this composition has been produced.
    androidx.compose.runtime.withFrameNanos { }
    handOff?.frameDrawn()
  }
  Box(
    modifier
      .focusProperties { canFocus = false }
      .clearAndSetSemantics {
        contentDescription = loadingLabel
        liveRegion = LiveRegionMode.Polite
      },
  ) {
    CompositionLocalProvider(
      LocalFrameReplay provides true,
      LocalContentShown provides false,
    ) {
      // A picture takes no back: Material's handler in a drawer that was open when it was taken would.
      CoveredBack(covered = true) { prepared.children.Render() }
    }
    // Last child: hit tests reach it first and stop there, so the frame's widgets get no input.
    Box(
      Modifier
        .matchParentSize()
        .pointerInput(prepared) {
          awaitPointerEventScope {
            while (true) {
              val event = awaitPointerEvent(PointerEventPass.Initial)
              when (event.type) {
                PointerEventType.Press, PointerEventType.Scroll -> indicatorShown = true
                else -> Unit
              }
              event.changes.forEach { it.consume() }
            }
          }
        },
    )
    if (indicatorShown) Box(Modifier.align(Alignment.TopCenter)) { indicator() }
  }
}

/** A frame decoded into a host tree, or the reason it could not be ([prepare] returns null). */
private class PreparedFrame(
  val children: ComposeWidgetChildren,
  private val adapter: HostProtocolAdapter<*>,
) {
  fun close() = adapter.close()

  companion object {
    /** Applies [frame] to a new container; null when anything about it is unknown to this host. */
    fun prepare(
      frame: StoredFrame,
      widgetSystem: WidgetSystem<@Composable (Modifier) -> Unit>,
      factory: HostProtocol.Factory,
      guestVersion: RedwoodVersion,
      json: Json,
    ): PreparedFrame? {
      var unknown = false
      // Any unknown tag discards the frame; it never throws (I1).
      val handler = object : ProtocolMismatchHandler {
        override fun onUnknownWidget(tag: WidgetTag) {
          unknown = true
        }
        override fun onUnknownModifier(tag: ModifierTag) {
          unknown = true
        }
        override fun onUnknownChildren(widgetTag: WidgetTag, tag: ChildrenTag) {
          unknown = true
        }
        override fun onUnknownProperty(widgetTag: WidgetTag, tag: PropertyTag) {
          unknown = true
        }
      }
      val protocol = factory.create(json, handler)
      val container = ComposeWidgetChildren()
      // No guest listens: every event the frame's widgets send (a lazy list's viewport report) is dropped.
      val adapter = HostProtocolAdapter(
        guestVersion = guestVersion,
        container = container,
        protocol = protocol,
        widgetSystem = widgetSystem,
        eventSink = { },
        leakDetector = LeakDetector.none(),
        // The process's one limit, the fold's too. Before it is fixed (prepared off the UI thread) this is 559: a frame recorded
        // under more is refused here and the live screen draws instead.
        maxTreeWeight = TreeWeightLimit.current(),
      )
      val applied = try {
        val changes = frame.snapshot.changes.map { UiChange.fromProtocol(protocol, it) }
        if (changes.any { it == null }) unknown = true
        adapter.sendChanges(changes.filterNotNull())
        !unknown
      } catch (_: Exception) {
        false
      }
      if (!applied) {
        adapter.close()
        return null
      }
      return PreparedFrame(container, adapter)
    }
  }
}

/** The default indicator (2.6): a thin indeterminate bar along the top edge. */
@Composable
internal fun FrameIndicator(modifier: Modifier = Modifier, color: Color = Color(0xFF6750A4)) {
  var phase by remember { mutableLongStateOf(0L) }
  LaunchedEffect(Unit) {
    while (true) androidx.compose.runtime.withFrameNanos { phase = it / 1_000_000 }
  }
  Canvas(modifier.fillMaxWidth().height(3.dp)) {
    val barWidth = size.width * 0.3f
    val left = ((size.width + barWidth) * ((phase % 1_400) / 1_400f) - barWidth).coerceAtLeast(0f)
    val width = minOf(barWidth, size.width - left).coerceAtLeast(0f)
    drawRect(color, Offset(left, 0f), Size(width, size.height))
  }
}
