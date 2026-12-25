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
package dev.keliver.widget

import dev.keliver.RedwoodCodegenApi

/**
 * A [Widget.Children] that a guest's root widgets go in, and that keeps something for the guest on screen (its shared states, by ids that
 * every guest counts from the same start). One container shows many guests in its life: an update in place, a reload, another try after a
 * crash.
 */
@RedwoodCodegenApi
public interface GuestContainer {
  /**
   * Another guest's first changes come next, in this same call on the UI thread. What was kept for the guest before must not be given to
   * this one. The host's protocol adapter calls it, once per guest.
   */
  public fun guestStarting()
}
