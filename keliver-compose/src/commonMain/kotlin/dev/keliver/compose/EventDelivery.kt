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
package dev.keliver.compose

import dev.keliver.RedwoodCodegenApi

/**
 * The delivery of one host event to a widget, as the widget's own code sees it while its event lambda runs
 * (docs/COMPOSE_GENERATOR_DESIGN.md §57.1). A Treehouse guest sets [current] around each delivery. Everywhere else (a test, the
 * editor's canvas) it is null, and every event is handled at once.
 *
 * The widget's code knows what its event means, and the runtime knows what else is waiting. So the widget asks, before it calls
 * the app's handler, and returns without calling it when the answer is true: the runtime then keeps the event as it came and
 * delivers it again later, or drops it for a newer one.
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public interface EventDelivery {
  /**
   * For an event that carries the whole new value of a control, of which only the newest matters (a slider's position).
   * True: do not handle it now.
   */
  public fun newestIsEnough(): Boolean

  /**
   * For an event that carries the whole text of a field, typed on the text the host had. True while the app's state holds a change
   * that the host has not been sent: do not handle it now.
   */
  public fun textIsAhead(): Boolean

  /** The event says what the host measured, placed, loaded or finished, and not what the user did: it is not one of the [touches]. */
  public fun isAReport()

  /** @suppress For generated code usage only. */
  @RedwoodCodegenApi
  public companion object {
    public var current: EventDelivery? = null

    /** How many events of the user the runtime has delivered: work that can wait leaves a frame to them (§37.6). */
    public var touches: Int = 0
  }
}
