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
package dev.keliver.nav.entry

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/**
 * The park check (docs/nf5-b2/DESIGN.md 4.2). A leak is a coroutine that already existed when the content
 * was told of its park and is still active once every composition has composed the park; coroutines
 * created after that are the park composition's own relaunches and never count.
 *
 * The content is told in the pop's task (the record is then the one taken at the hold), or one frame later, or at the tap that
 * comes before that ([KindEntry.untold]): the record is then taken AGAIN just before it is told, because until then the content
 * can recompose with the visit's route, and an effect created there is the visit's too
 * ([KindController.tellParks]).
 *
 * It is taken from the JOB TREE, not from what the dispatchers saw, so a coroutine started
 * UNDISPATCHED (a flow collector under `launch(start = UNDISPATCHED)`) is in it whether or not it ever
 * reached the dispatcher: no classification by start, which cannot work for such a start.
 *
 * Coroutines, not bare jobs: `rememberCoroutineScope()` makes a scope whose own `Job` stays active until
 * its composition forgets it, whether or not anything runs in it; a section that keeps a click scope
 * would be a false leak. Only the builders' coroutines (`AbstractCoroutine`, which is a
 * [CoroutineScope]) are recorded; plain `Job()`s are skipped (the coroutines launched in such a scope
 * are children of it, and counted).
 *
 * What it cannot see, by design: a coroutine launched detached from the job tree (`launch(Job())`), work
 * in an app-wide scope, and `NonCancellable` work still running after its coroutine was cancelled (no
 * longer active).
 */
internal class ParkRecord(roots: List<Job>) {
  private val recorded: List<Job> = roots.flatMap { coroutinesUnder(it) }

  /** The coroutines recorded. */
  val recordedCount: Int get() = recorded.size

  /** The recorded coroutines that are still active: the leak count. */
  fun leaked(): Int = recorded.count { it.isActive }

  /** As [leaked], without the coroutines that are [besides] or wait for one of them as its parent. */
  fun leaked(besides: List<Job>): Int = recorded.count { job -> job.isActive && besides.none { job.holds(it) } }

  private fun Job.holds(other: Job): Boolean = this === other || children.any { it.holds(other) }

  companion object {
    /** The active coroutines (not bare jobs) in [job]'s tree, below it. */
    fun coroutinesUnder(job: Job): List<Job> {
      val found = ArrayList<Job>()
      fun walk(parent: Job) {
        for (child in parent.children) {
          if (child is CoroutineScope && child.isActive) found += child
          walk(child)
        }
      }
      walk(job)
      return found
    }
  }
}
