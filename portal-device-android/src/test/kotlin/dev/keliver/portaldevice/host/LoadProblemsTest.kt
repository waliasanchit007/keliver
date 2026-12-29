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
package dev.keliver.portaldevice.host

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The error screen's Retry: one load for each, and only that load's end counts. */
class LoadProblemsTest {
  private var loads = 0
  private val problems = LoadProblems { loads++ }
  private val silent = HostProblem("The app did not load", "Connection refused")
  private val crash = HostProblem("The app stopped with an error", "IllegalStateException")

  @Test
  fun aGoodLoadAfterARetryClearsTheError() {
    problems.attempt().failed(silent)
    assertEquals(LoadProblems.Shown(silent, retrying = false), problems.shown.value)

    problems.retry()
    assertEquals(1, loads)
    assertEquals(LoadProblems.Shown(silent, retrying = true), problems.shown.value, "the error stays until the load ends")

    problems.attempt().loaded()
    assertNull(problems.shown.value)
  }

  @Test
  fun twoQuickRetriesStartOneLoad() {
    problems.attempt().failed(silent)
    problems.retry()
    problems.retry()
    assertEquals(1, loads)
  }

  @Test
  fun aRetryThatFailsCanBeTriedAgain() {
    problems.attempt().failed(silent)
    problems.retry()
    problems.attempt().failed(crash)
    assertEquals(LoadProblems.Shown(crash, retrying = false), problems.shown.value)
    problems.retry()
    assertEquals(2, loads)
  }

  @Test
  fun whatAnEarlierLoadStillReportsIsNotTold() {
    val earlier = problems.attempt()
    earlier.failed(crash)
    problems.retry()
    earlier.failed(silent)
    earlier.loaded()
    assertEquals(LoadProblems.Shown(crash, retrying = true), problems.shown.value)

    problems.attempt().loaded()
    earlier.failed(crash)
    assertNull(problems.shown.value)
  }

  @Test
  fun theFirstErrorStaysWhenClosingTheAppReportsMore() {
    val load = problems.attempt()
    load.loaded()
    load.failed(crash)
    load.failed(HostProblem("The app stopped with an error", "CancellableService is closed"))
    assertEquals(LoadProblems.Shown(crash, retrying = false), problems.shown.value)
  }

  @Test
  fun withNothingWrongThereIsNothingToRetry() {
    problems.attempt().loaded()
    problems.retry()
    assertEquals(0, loads)
  }
}
