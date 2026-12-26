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
@file:OptIn(EngineApi::class, ExperimentalCoroutinesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EngineApi
import app.cash.zipline.Zipline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

class FirstGcTest {
  @Test
  fun anAppStartDoesNotCollectBefore16MiB() = runTest {
    val zipline = Zipline.create(StandardTestDispatcher(testScheduler))
    try {
      var seen: Long? = null
      created(zipline) { seen = it.quickJs.gcThreshold }
      assertEquals(16L * 1024 * 1024, seen)
      assertEquals(16L * 1024 * 1024, zipline.quickJs.gcThreshold)
    } finally {
      zipline.close()
    }
  }

  @Test
  fun anAppsOwnValueStays() = runTest {
    val zipline = Zipline.create(StandardTestDispatcher(testScheduler))
    try {
      created(zipline) { it.quickJs.gcThreshold = 4L * 1024 * 1024 }
      assertEquals(4L * 1024 * 1024, zipline.quickJs.gcThreshold)
    } finally {
      zipline.close()
    }
  }

  private fun created(zipline: Zipline, app: (Zipline) -> Unit) {
    val listener = object : EventListener() {
      override fun ziplineCreated(zipline: Zipline) = app(zipline)
    }
    RealEventPublisher(listener).ziplineEventListener.ziplineCreated(zipline)
  }
}
