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

import kotlin.test.Ignore
import kotlin.test.Test
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSThread
import platform.posix.pthread_get_stacksize_np
import platform.posix.pthread_self

/**
 * StackBudgetTest's measurement on the iOS simulator, on the thread the tests run on. An overflow ends the process here, so each try
 * is larger than the one before and printed first: the last line printed is the size that did not fit. A measurement, not a check:
 * remove [Ignore], pass a large `maxTreeWeight` to the adapter (the host refuses the tree at the limit otherwise) and run one method per
 * Gradle call. HostProtocolAdapter's KDoc holds the numbers of a release test binary (the build plugin links none by default).
 */
@Ignore
@OptIn(ExperimentalForeignApi::class)
class StackBudgetIosTest {
  private fun steps(from: Int, to: Int): List<Int> = generateSequence(from) { (it * 5 / 4).coerceAtLeast(it + 1) }.takeWhile { it <= to }.toList() + to

  private fun header(what: String) {
    println("stack-budget: $what; main thread ${NSThread.isMainThread}, stack ${pthread_get_stacksize_np(pthread_self())} bytes")
  }

  @Test fun oneWidget() {
    header("one widget, paddings")
    for (n in steps(500, 400_000)) {
      println("stack-budget: trying $n")
      DeepModifiers.draw(0, n)
      println("stack-budget: fits $n")
    }
  }

  @Test fun path0() = path(0)

  @Test fun path1() = path(1)

  @Test fun path4() = path(4)

  @Test fun path16() = path(16)

  @Test fun path64() = path(64)

  private fun path(perNode: Int) {
    header("path, $perNode paddings each")
    for (d in steps(32, 50_000)) {
      println("stack-budget: trying $d")
      val refused = DeepModifiers.draw(d, perNode)
      println("stack-budget: fits $d" + if (refused != null) " (refused: ${refused.message})" else "")
    }
  }
}
