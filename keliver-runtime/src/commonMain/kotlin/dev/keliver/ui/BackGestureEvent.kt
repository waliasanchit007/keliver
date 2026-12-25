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
package dev.keliver.ui

import dev.drewhamilton.poko.Poko
import kotlinx.serialization.Serializable

/**
 * Where a back gesture is, while the finger is down (`androidx.activity.BackEventCompat`'s fields). Added in 0.5.0, for a
 * preview of the screen beneath that moves with the finger: hosts forward it ([OnBackPressedCallback.handleOnBackProgressed]),
 * and nothing in a 0.5.0 guest reads it yet.
 *
 * It crosses to the guest as JSON, which has no NaN: Android says NaN for the place of a back that is no touch, so here that is null.
 */
@Serializable
@Poko
public class BackGestureEvent(
  /** How far the gesture is, 0 to 1. Android's own number there; on iOS the distance over the content's width. */
  public val progress: Float,
  /** The edge it started from: [EDGE_LEFT], [EDGE_RIGHT], or [EDGE_NONE] for a back that is no touch. */
  public val swipeEdge: Int,
  /**
   * The finger, in dp from the left. **In the window on Android, in the view of the view controller that holds the Keliver screen on
   * iOS**: the Keliver screen's own corner is 0, 0 only where it fills that. Null, as [y] is, for a back that is no touch (a button or a key): ask `x == null`.
   */
  public val x: Float? = null,
  /** The finger, in dp from the top, of what [x] is measured in. */
  public val y: Float? = null,
) {
  init {
    require(progress in 0f..1f) { "progress is 0 to 1, not $progress" }
    require(x?.isNaN() != true && y?.isNaN() != true) { "no place is null, not NaN" }
  }

  public companion object {
    // Android's values (android.window.BackEvent).
    public const val EDGE_LEFT: Int = 0
    public const val EDGE_RIGHT: Int = 1
    public const val EDGE_NONE: Int = 2
  }
}
