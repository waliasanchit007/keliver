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
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

class FirstGcTest {
  @Test
  fun anAppStartDoesNotCollectBefore32MiB() = runTest {
    val zipline = Zipline.create(StandardTestDispatcher(testScheduler))
    try {
      var seen: Long? = null
      created(zipline) { seen = it.quickJs.gcThreshold }
      assertEquals(32L * 1024 * 1024, seen)
      assertEquals(32L * 1024 * 1024, zipline.quickJs.gcThreshold)
    } finally {
      zipline.close()
    }
  }

  /**
   * The engine has no count of collections, and Zipline's `gcThreshold` returns what was last set, not what the engine
   * holds now. Objects that hold each other show a collection: reference counting cannot free them, only a collection can.
   */
  @Test
  fun allocationCollectsOnlyPastTheThreshold() = runTest {
    val zipline = Zipline.create(StandardTestDispatcher(testScheduler))
    try {
      created(zipline) {}
      val quickJs = zipline.quickJs
      quickJs.evaluate("function cycles(n) { for (let i = 0; i < n; i++) { const a = { pad: new Array(16).fill(i) }; a.self = a; } }")
      val before = quickJs.memoryUsage.objectsCount

      // A few MiB: far under the threshold. Every object is still there.
      quickJs.evaluate("cycles($FEW)")
      val kept = quickJs.memoryUsage
      assertTrue(kept.memoryAllocatedSize < THRESHOLD, "allocated ${kept.memoryAllocatedSize}")
      assertTrue(kept.objectsCount - before >= 2 * FEW, "objects ${kept.objectsCount - before}")

      // Several times the threshold: it has collected, so most of those objects are gone.
      quickJs.evaluate("cycles($MANY)")
      val after = quickJs.memoryUsage
      assertTrue(after.objectsCount - before < MANY, "objects ${after.objectsCount - before}")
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

  private companion object {
    const val THRESHOLD = 32L * 1024 * 1024
    const val FEW = 10_000
    const val MANY = 500_000
  }
}
