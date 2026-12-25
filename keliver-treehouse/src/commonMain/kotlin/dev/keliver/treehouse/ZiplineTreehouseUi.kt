/*
 * Copyright (C) 2022 Square, Inc.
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

import app.cash.zipline.ZiplineService
import dev.keliver.protocol.EventSink
import dev.keliver.ui.UiConfiguration
import kotlin.native.ObjCName
import kotlinx.coroutines.flow.StateFlow

/**
 * Adapt TreehouseComposition to conform the limitations of Zipline interfaces.
 *
 * Most callers shouldn't use this directly; instead use `TreehouseUi`.
 */
@ObjCName("ZiplineTreehouseUi", exact = true)
public interface ZiplineTreehouseUi :
  ZiplineService,
  EventSink {
  public fun start(host: Host)

  public fun snapshotState(): StateSnapshot? = null

  /** Access to the host that presents this UI. */
  public interface Host :
    ZiplineService,
    ChangesSinkService {
    public val uiConfigurations: StateFlow<UiConfiguration>
    public val stateSnapshot: StateSnapshot?

    public fun addOnBackPressedCallback(onBackPressedCallbackService: OnBackPressedCallbackService): CancellableService

    /**
     * [addOnBackPressedCallback] for a guest that also wants the gesture's progress, to move a screen with the finger. At most one
     * progress event waits for the guest's thread, always the newest. Once the guest cancels the registration no call comes, not even
     * the gesture's end. **A guest calls it only on a host that declares
     * `keliver.backGesture@1`**: a host older than 0.5.0 fails the call. No 0.5.0 guest calls it; it is here so that a later
     * bundle can, on a host already installed.
     */
    public fun addOnBackGestureCallback(onBackGestureCallbackService: OnBackGestureCallbackService): CancellableService =
      addOnBackPressedCallback(onBackGestureCallbackService)
  }
}
