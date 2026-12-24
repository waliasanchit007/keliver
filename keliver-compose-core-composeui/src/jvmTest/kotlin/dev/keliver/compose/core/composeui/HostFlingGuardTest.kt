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

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Review of #576 (item 6): a draggable's `fling` text runs in composition. One this host cannot read is reported once and the default fling
 * is used (null), never thrown; a readable one answers the guest's thresholds.
 */
class HostFlingGuardTest {
  private val reports = mutableListOf<String>()
  private val sinkBefore = GeneratedMismatches.sink

  @BeforeTest fun start() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun end() {
    GeneratedMismatches.sink = sinkBefore
    GeneratedMismatches.reset()
  }

  @Test fun noFlingTextIsTheDefaultFlingAndSaysNothing() {
    assertNull(hostFling(""))
    assertEquals(emptyList(), reports)
  }

  @Test fun textThatIsNotReadableIsReportedOnceAndTheDefaultFlingIsUsed() {
    for (bad in listOf("not json", "[1,2]", """{"pt":[[1]]}""", """{"pt":[["a","b"]]}""", """{"spec":7}""")) {
      assertNull(hostFling(bad), "the fling text `$bad` falls back to the default")
    }
    assertTrue(reports.isNotEmpty(), "the fall back is reported")
    val before = reports.size
    assertNull(hostFling("not json"))
    assertEquals(before, reports.size, "the same kind of failure is reported once")
  }

  @Test fun aReadableFlingAnswersTheGuestsThresholds() {
    val fling = assertNotNull(hostFling("""{"pt":[[100,40],[200,90]]}"""))
    assertEquals(40f, fling.positionalThreshold(100f))
    assertEquals(90f, fling.positionalThreshold(200f))
    assertEquals(75f, fling.positionalThreshold(150f), "no entry near 150: Compose's default, half of it")
    assertEquals(emptyList(), reports)
  }
}
