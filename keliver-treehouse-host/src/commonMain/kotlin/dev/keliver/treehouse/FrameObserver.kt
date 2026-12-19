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

/**
 * What `TreehouseContent` (keliver-treehouse-host-composeui) feeds from the Compose UI side while a
 * content may still be recorded as a cached first frame (docs/SHOW_BEFORE_COMPUTE.md 2.3). It is the
 * part of `FrameRecorder` the UI layer calls, so the UI layer needs no opt-in to the recorder's API.
 * All calls are on the UI thread.
 *
 * Experimental with the rest of NF5's recorder ([KeliverFrameFoldApi]): `TreehouseContent`'s overload
 * that takes one is experimental already.
 */
@KeliverFrameFoldApi
public interface FrameObserver {
  /** True once the observer needs nothing more: the UI layer may stop feeding it. */
  public val finished: Boolean

  /** A touch, scroll, focus or key event reached the content (condition 4, input before take-over). */
  public fun inputSeen()

  /**
   * The layout pass after a batch the observer saw ready has finished. Safe to call at any time:
   * it does nothing unless a ready edge is waiting for a layout, or while a received batch is still
   * unapplied.
   */
  public fun laidOut()

  /**
   * Set by the UI layer: the observer calls it, on the UI thread, whenever a ready edge starts to wait
   * for a layout pass, so the UI layer calls [laidOut] after the frames that follow. Null when nothing
   * is listening.
   */
  public var layoutWanted: (() -> Unit)?

  /**
   * Set by the UI layer: the observer calls it, once, on the UI thread, when it has decided (written,
   * skipped, or handed the write to its executor) and needs nothing from the widgets any more, so the
   * UI layer can drop what it kept for the observer (the text layouts).
   */
  public var onFinished: (() -> Unit)?

  /**
   * The UI layer gave up waiting for a quiet layout: a guest that sends a batch every frame or two
   * restarts the wait for ever. The observer ends its recording with the reason `layoutStarved`
   * (it never decided, and nothing is stored). Does nothing when no ready edge is waiting.
   */
  public fun layoutStarved()

  /**
   * The UI layer provides the content's texts a listening (`LocalFrameListening`), so they hook their
   * layouts for this observer. Called once, on the UI thread, before the content composes. An observer
   * that is never told cannot have been measured by any text: `FrameRecorder` then records no frame
   * with a text in it (`notMeasured:noListening`), because a text that was not hooked would otherwise
   * look like one that was never drawn. A UI layer that wires an observer without `TreehouseContent`
   * calls this when it provides the listening itself.
   */
  public fun listeningProvided() {}
}
