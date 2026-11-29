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
package dev.keliver.widget.compose

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.widget.KeliverFrameWidgetApi

/**
 * Whether a recorder is listening to the content a widget renders in (NF5, docs/SHOW_BEFORE_COMPUTE.md
 * 5.2). A text hooks `onTextLayout` only while one is: a non-null `onTextLayout` takes Compose's
 * heavier text path, and an app that does not record must not pay for it on every `Text`.
 *
 * `TreehouseContent` provides one when it is given a frame observer; without it [LocalFrameListening]
 * is null and nothing is hooked. The listening ends when the recorder finishes ([isListening] turns
 * false and [releaseAll] runs every release a widget [track]ed), so the layouts it kept do not outlive
 * the recording.
 */
@KeliverFrameWidgetApi
public class FrameListening(private val listening: () -> Boolean) {
  private val releases = ArrayList<() -> Unit>()

  /**
   * True while the recorder still wants layouts. Read when a text composes, and when it lays out.
   * [listening] reads snapshot state, so a text that read this recomposes when the recorder finishes
   * and drops its `onTextLayout`.
   */
  public val isListening: Boolean get() = listening()

  /** [release] drops what a widget kept for the recorder; [releaseAll] runs it once. UI thread only. */
  public fun track(release: () -> Unit) {
    releases += release
  }

  /** A widget that left the composition takes its [release] back: the listening no longer holds it. */
  public fun untrack(release: () -> Unit) {
    releases.remove(release)
  }

  /** Drops everything the widgets kept for the recorder. Safe to call again. */
  public fun releaseAll() {
    val all = releases.toList()
    releases.clear()
    all.forEach { it() }
  }
}

/** The recorder listening to this content, or null. See [FrameListening]. */
@KeliverFrameWidgetApi
public val LocalFrameListening: ProvidableCompositionLocal<FrameListening?> = staticCompositionLocalOf { null }
