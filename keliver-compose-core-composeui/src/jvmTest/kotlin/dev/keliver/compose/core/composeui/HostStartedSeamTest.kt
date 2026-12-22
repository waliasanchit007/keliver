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
package dev.keliver.compose.core.composeui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NF5 B4b: Android's seam from `androidx.lifecycle`'s events to the reveal's started signal (3.2, "In the background"). */
class AndroidHostStartedSeamTest {
  @Test
  fun stopStopsAndStartStartsAndEveryOtherEventChangesNothing() {
    val started = HostStarted()
    assertTrue(started.started, "a host is started until told otherwise")
    started.onAndroidLifecycleEvent(AndroidLifecycleEvent.OnStop)
    assertFalse(started.started)
    started.onAndroidLifecycleEvent(AndroidLifecycleEvent.Other) // ON_RESUME and the rest: frames did not change with them
    assertFalse(started.started)
    started.onAndroidLifecycleEvent(AndroidLifecycleEvent.OnStart)
    assertTrue(started.started)
    started.onAndroidLifecycleEvent(AndroidLifecycleEvent.Other) // ON_PAUSE over a started activity: it still draws
    assertTrue(started.started)
  }
}

/** NF5 B4b: iOS's seam from the scene's activation state: there is no `ON_STOP`, so the foreground (active or inactive) is started. */
class IosHostStartedSeamTest {
  @Test
  fun aSceneIsStartedInTheForegroundActiveOrInactiveAndStoppedInTheBackgroundOrUnattached() {
    val started = HostStarted()
    started.onIosSceneState(IosSceneState.Background)
    assertFalse(started.started)
    started.onIosSceneState(IosSceneState.ForegroundInactive)
    assertTrue(started.started, "an inactive scene (a system sheet over it) still draws frames: the limits go on counting")
    started.onIosSceneState(IosSceneState.Unattached)
    assertFalse(started.started)
    started.onIosSceneState(IosSceneState.ForegroundActive)
    assertTrue(started.started)
  }
}
