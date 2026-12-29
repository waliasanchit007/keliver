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
 * What one level of each widget kind costs the iOS main thread's stack: [NestedLevels] nests more and more levels until the process
 * ends (an overflow ends it here), each try printed first, so the last "trying" line is the size that did not fit. A measurement,
 * not a check: remove [Ignore], run one method per process, in a release test binary (the build plugin links none by default:
 * HostProtocolAdapter's KDoc and TreeWeights hold the numbers).
 */
@Ignore
@OptIn(ExperimentalForeignApi::class)
class StackLevelsIosTest {
  private fun steps(): List<Int> = generateSequence(16) { (it * 21 / 20).coerceAtLeast(it + 1) }.takeWhile { it <= 20_000 }.toList()

  private fun measure(kind: String) {
    println("stack-levels: $kind; main thread ${NSThread.isMainThread}, stack ${pthread_get_stacksize_np(pthread_self())} bytes")
    for (levels in steps()) {
      println("stack-levels: trying $levels")
      val drawn = NestedLevels.draw(kind, levels)
      check(drawn.refused == null && drawn.markerShown) { "$kind at $levels: ${drawn.refused}, shown ${drawn.markerShown}" }
      println("stack-levels: fits $levels (${drawn.nodesPerLevel} nodes, ${drawn.elementsPerLevel} elements per level)")
    }
  }

  @Test fun box() = measure("box")

  @Test fun card() = measure("card")

  @Test fun surface() = measure("surface")

  @Test fun scaffold() = measure("scaffold")

  @Test fun lazyColumn() = measure("lazyColumn")

  @Test fun boxWithConstraints() = measure("boxWithConstraints")

  @Test fun pager() = measure("pager")

  @Test fun animatedVisibility() = measure("animatedVisibility")

  @Test fun animatedContent() = measure("animatedContent")

  @Test fun verticalScroll() = measure("verticalScroll")

  @Test fun clickable() = measure("clickable")

  @Test fun graphicsLayer() = measure("graphicsLayer")

  @Test fun honest() = measure("honest")
}
