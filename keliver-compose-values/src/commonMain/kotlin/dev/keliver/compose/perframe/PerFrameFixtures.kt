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
package dev.keliver.compose.perframe

import androidx.compose.runtime.State
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.ColorReadHandle
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * MS4-51b slice 2b (design §37.2): an animated input without a composition, for the QuickJS check of the probe
 * (`keliver-compose-bench`, `profileQuickJs perframe=1`), which runs the probe in the guest's real engine. It is
 * what `animateFloatAsState`'s `State` is to the probe: a value that reads as its target, and a read the probe hooks. Not for
 * screens.
 */
@KeliverGeneratedApi
public object PerFrameFixtures {
  /** A hooked animated float that reads as [target]; its reference carries [label]. */
  public fun animatedFloat(target: Float, label: String? = null): State<Float> {
    val handle = FloatReadHandle()
    handle.ref = AnimatedRef(handle.id, null, label = label)
    return LoggedState(target, handle)
  }

  /** One animated float at each target it is given: what `animateFloatAsState(target)` is to a drawing (docs/MOVING_DRAWINGS.md). */
  public fun movingFloat(label: String? = null): (target: Float) -> State<Float> {
    val handle = FloatReadHandle()
    handle.ref = AnimatedRef(handle.id, null, label = label)
    return moving(handle)
  }

  /** [movingFloat] for `animateColorAsState`. */
  public fun movingColor(label: String? = null): (target: Color) -> State<Color> {
    val handle = ColorReadHandle()
    handle.ref = AnimatedRef(handle.id, null, label = label)
    return moving(handle)
  }

  private fun <T> moving(handle: ReadHandle<T>): (T) -> State<T> {
    var state: LoggedState<T>? = null
    return { target -> state?.also { it.set(target) } ?: LoggedState(target, handle).also { state = it } }
  }
}
