/*
 * Copyright (C) 2023 Square, Inc.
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

public abstract class OnBackPressedCallback(enabled: Boolean) {
  public var isEnabled: Boolean = enabled
    set(value) {
      field = value
      enabledChangedCallback?.invoke()
    }

  public var enabledChangedCallback: (() -> Unit)? = null

  public abstract fun handleOnBackPressed()

  /**
   * A back gesture began over this callback, and it moves ([handleOnBackProgressed]) until it ends, in one of [handleOnBackPressed] and
   * [handleOnBackCancelled], once. **But a callback that is removed during the gesture may hear neither**: whoever removes one puts its
   * screen back in place itself. (A callback that is only disabled during it is told: cancelled.) Only where the platform tells
   * (Android 14 and later, iOS); every other back is [handleOnBackPressed] alone. Main thread, as the two below, but for a
   * [handleOnBackCancelled] caused by the removal, which can come on the thread that removes. Added in 0.5.0.
   */
  public open fun handleOnBackStarted(event: BackGestureEvent) {}

  public open fun handleOnBackProgressed(event: BackGestureEvent) {}

  /** The gesture ended with no back. */
  public open fun handleOnBackCancelled() {}
}
