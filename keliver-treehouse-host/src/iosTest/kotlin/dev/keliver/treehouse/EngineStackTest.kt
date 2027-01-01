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

import app.cash.zipline.EngineApi
import app.cash.zipline.Zipline
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Tests are debug binaries, where one call of the engine takes about 30 times the stack of a release build. */
class EngineStackTest {
  @OptIn(EngineApi::class)
  @Test
  fun aDebugBuildHasRoomForDeepCalls() = runBlocking {
    val dispatchers = IosTreehouseDispatchers("stack")
    try {
      val depth = withContext(dispatchers.zipline) {
        val zipline = Zipline.create(dispatchers.zipline)
        try {
          RealEventPublisher(object : EventListener() {}).ziplineEventListener.ziplineCreated(zipline)
          zipline.quickJs.evaluate(
            "(function() { var n = 0; function down() { n++; down(); } try { down(); } catch (e) {} return n; })()",
          ) as Int
        } finally {
          zipline.close()
        }
      }
      assertTrue(depth > 2_000, "only $depth calls deep")
    } finally {
      dispatchers.close()
    }
  }
}
