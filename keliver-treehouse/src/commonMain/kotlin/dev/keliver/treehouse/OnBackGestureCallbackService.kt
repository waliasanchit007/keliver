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

import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.OnBackPressedCallback
import kotlin.native.ObjCName

/**
 * An [OnBackPressedCallbackService] that is told of the back gesture too, as [OnBackPressedCallback]'s hooks of the same names are:
 * started, progressed any number of times, then cancelled or [handleOnBackPressed]. **A guest that cancels its registration during
 * the gesture hears no end of it**: no call comes after that, so it puts its screen back itself. One that only turns [isEnabled]
 * off is told: cancelled, if the gesture still moves or ends. Added in 0.5.0 ([ZiplineTreehouseUi.Host.addOnBackGestureCallback]).
 */
@ObjCName("OnBackGestureCallbackService", exact = true)
public interface OnBackGestureCallbackService : OnBackPressedCallbackService {
  public fun handleOnBackStarted(event: BackGestureEvent)

  public fun handleOnBackProgressed(event: BackGestureEvent)

  public fun handleOnBackCancelled()
}
