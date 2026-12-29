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
import kotlin.test.assertTrue

/**
 * How many modifiers a stack of iOS's main thread (1 MB) holds while the host takes, composes, measures, places and draws them: on one
 * widget, and along a path of widgets. Each try runs on a thread of its own with that stack, so an overflow ends the try and not the
 * test run.
 */
class StackBudgetTest {
  private var lastOverflow: StackOverflowError? = null

  /**
   * The heaviest trees the host keeps (it refuses the rest of each batch) draw in a third of 1 MB, cold. The JVM's frames are smaller
   * than a release iOS build's (StackBudgetIosTest), so this holds the margin against a change that makes the JVM's grow, not the
   * margin on iOS itself.
   */
  @Test fun theHeaviestTreesTheHostKeepsDrawInAThirdOfOneMegabyte() {
    val third = (1L shl 20) / 3
    for ((depth, perNode) in listOf(1_000 to 0, 0 to 100_000, 1_000 to 1, 1_000 to 16, 1_000 to 64)) {
      var refused: Throwable? = null
      assertTrue(fits(third) { refused = DeepModifiers.draw(depth, perNode) }, "$depth widgets with $perNode paddings each")
      assertTrue(refused is IllegalArgumentException, "$depth widgets with $perNode paddings each: refused, $refused")
    }
  }

  /** A measurement, not a check (it takes minutes): remove [Ignore] and pass a large `maxTreeWeight` to the adapter to run it. */
  @Ignore
  @Test
  fun measure() {
    val stack = 1L shl 20
    // The JIT's frames are smaller than the interpreter's: the same tree is measured once warm, as an app's UI thread is.
    repeat(3) {
      DeepModifiers.draw(0, 300)
      DeepModifiers.draw(100, 2)
      DeepModifiers.draw(300, 0)
    }
    for (round in 1..2) {
      println("stack-budget: round $round")
      println("stack-budget: one widget, paddings: overflows above ${largestFitting(stack, 1, 400_000) { n -> DeepModifiers.draw(0, n) }}")
      println("stack-budget:   repeating frames: ${repeating(lastOverflow)}")
      println("stack-budget: path without modifiers: overflows above ${largestFitting(stack, 1, 505) { d -> DeepModifiers.draw(d, 0) }} nodes")
      println("stack-budget:   repeating frames: ${repeating(lastOverflow)}")
      for (perNode in listOf(1, 4, 16, 64)) {
        println("stack-budget: path, $perNode paddings each: overflows above ${largestFitting(stack, 1, 505) { d -> DeepModifiers.draw(d, perNode) }} nodes")
      }
    }
  }

  /** The methods that repeat most in [overflow]'s trace, with how often: what recursed. */
  private fun repeating(overflow: StackOverflowError?): String {
    val frames = overflow?.stackTrace ?: return "none"
    return frames.groupingBy { "${it.className.substringAfterLast('.')}.${it.methodName}" }.eachCount()
      .entries.sortedByDescending { it.value }.take(8).joinToString { "${it.key} x${it.value}" } + " (of ${frames.size} frames)"
  }

  /** The largest n in [low]..[high] for which [draw] fits in [stack] bytes (low when none does; high when all do). */
  private fun largestFitting(stack: Long, low: Int, high: Int, draw: (Int) -> Throwable?): Int {
    lastOverflow = null
    // The host's refusal is returned, not thrown: an overflow while it takes the batch is one too, and any other refusal spoils the
    // measurement.
    fun tryIt(n: Int) = fits(stack, { lastOverflow = it }) { draw(n)?.let { throw it } }
    if (tryIt(high)) return high
    var fit = low
    var over = high
    while (over - fit > maxOf(1, fit / 100)) {
      val mid = fit + (over - fit) / 2
      if (tryIt(mid)) fit = mid else over = mid
    }
    return fit
  }
}

/**
 * Whether [block] runs in a thread with a stack of [bytes] without overflowing it ([overflowed] is told the overflow). Any other
 * failure is thrown. The overflow is caught in that thread, so it cannot end the test run.
 */
internal fun fits(bytes: Long, overflowed: (StackOverflowError) -> Unit = {}, block: () -> Unit): Boolean {
  var failure: Throwable? = null
  val thread = Thread(null, { failure = runCatching(block).exceptionOrNull() }, "stack-budget", bytes)
  thread.start()
  thread.join()
  val thrown = failure ?: return true
  var at: Throwable? = thrown
  while (at != null) {
    if (at is StackOverflowError) {
      overflowed(at)
      return false
    }
    at = at.cause
  }
  throw thrown
}
