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
package dev.keliver.treehouse.composeui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** The process's [GuestSaves]; a test provides its own, with its own time. */
internal val LocalGuestSaves: ProvidableCompositionLocal<GuestSaves> = staticCompositionLocalOf { processSaves }

private val processSaves = GuestSaves()

/**
 * Saves the contents that leave the screen together, because they share what is scarce then: the main thread's time and the platform's
 * room. The first of them that is asked for its state settles them all. Main thread only.
 */
internal class GuestSaves(
  private val time: TimeSource = TimeSource.Monotonic,
  /** Waits for a job at most that long, and returns whether it ended. */
  private val waitFor: (Job, Duration) -> Boolean = ::blockFor,
) {
  private val savers = mutableListOf<GuestStateSaver>()

  fun add(saver: GuestStateSaver) {
    savers += saver
  }

  fun remove(saver: GuestStateSaver) {
    savers -= saver
  }

  /** Decides what [saver] saves, and what every content does that is saved with it. */
  fun settle(saver: GuestStateSaver) {
    val together = savers.filter { it !== saver && !it.isSettled && it.savesWith(saver) } + saver
    // All asked before the first wait: their guests answer side by side.
    together.forEach { it.ask() }
    val started = time.markNow()
    together.forEach { each -> each.settle { waitFor(it, ANSWER_LIMIT - started.elapsedNow()) } }

    var size = together.sumOf { it.settledSize }
    for (largest in together.sortedByDescending { it.settledSize }) {
      if (size <= ALL_CONTENTS_LIMIT_BYTES) break
      size -= largest.settledSize
      largest.dropSettled(
        "the contents on screen hold ${size + largest.settledSize} bytes together, over the limit of $ALL_CONTENTS_LIMIT_BYTES, " +
          "and this one is the largest of them (${largest.settledSize})",
      )
    }
  }

  companion object {
    /**
     * The longest the main thread waits for its guests' answers, all of them together. They are asked at ON_PAUSE, so there is nothing to
     * wait for unless a guest is in the middle of something long, or the activity is made again at once (a rotation), where an answer takes
     * a few milliseconds. 200 ms is what a person takes for a slow response and not for a hang: far below 700 ms, from where Android counts
     * a frame as frozen.
     */
    val ANSWER_LIMIT: Duration = 200.milliseconds

    /**
     * The most all contents of an activity save together. Android passes the whole activity's saved state in one one-way Binder
     * transaction, which gets 512 KB at most (half of the process's buffer); past it the process crashes (`TransactionTooLargeException`).
     * The other half is for the app's own native screens.
     */
    const val ALL_CONTENTS_LIMIT_BYTES: Int = 256 * 1024
  }
}

private fun blockFor(job: Job, limit: Duration): Boolean = job.isCompleted || runBlocking { withTimeoutOrNull(limit) { job.join() } } != null
