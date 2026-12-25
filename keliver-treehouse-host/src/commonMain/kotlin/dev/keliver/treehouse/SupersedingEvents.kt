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
@file:OptIn(ExperimentalAtomicApi::class)

package dev.keliver.treehouse

import dev.keliver.protocol.host.UiEvent
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The events a guest has not taken yet, so that a state report (a scroll position) never piles up behind a slow guest.
 *
 * The events wait in one list, and each has one task on the guest's thread ([post]). A task sends ([send]) the FIRST event that
 * waits, whichever it was posted for. A newer report of one key ([UiEvent.supersedeKey]: a widget's event, by kind) takes the
 * undelivered one off the list and stands last, and takes over its task: none is posted. So
 * - the guest gets the events in the order they were sent, less the reports that a later one said again; no report overtakes one of
 *   another key (a list's viewport and its fields);
 * - a report that is replaced again and again still has its place in the guest's queue: work of the guest's own posted after it (the
 *   frames of an animation) runs after it, so a guest that is never idle gets the newest report after each frame.
 *
 * An event that cannot be replaced (a click) closes the list: what was reported before the click is delivered before it, and
 * what is reported after it, after it. It waits behind at most one report per key (the newest there was when it was clicked),
 * never behind a backlog. A command's `done`, `failed` and `cancelled` are never replaced ([UiEvent.superseding] answers null
 * for them).
 *
 * [event] and [seal] run on the UI dispatcher only, the tasks on the guest's; [waiting] is what the two share. There are as many
 * tasks to run as events waiting, and the tasks run in the order they were posted, so a task always finds an event: the one that
 * stands where the event it was posted for would have.
 */
internal class SupersedingEvents(
  private val post: (deliver: () -> Unit) -> Unit,
  private val send: (UiEvent) -> Unit,
) {
  /** [event], waiting since the list was closed for the [closed]th time: only a report of the same number replaces it. */
  private class Waiting(val event: UiEvent, val key: Any?, val closed: Int)

  private val waiting = AtomicReference<List<Waiting>>(emptyList())
  private var closed = 0

  fun event(uiEvent: UiEvent) {
    val key = uiEvent.supersedeKey
    if (key == null) seal()
    while (true) {
      val now = waiting.load()
      val older = if (key == null) -1 else now.indexOfLast { it.closed == closed && it.key == key }
      val merged = if (older < 0) null else uiEvent.superseding(now[older].event)
      if (merged == null) {
        if (!waiting.compareAndSet(now, now + Waiting(uiEvent, key, closed))) continue
        post(::deliverFirst)
        return
      }
      // The guest's thread took an event meanwhile, perhaps the older report: look again.
      if (waiting.compareAndSet(now, now.filterIndexed { i, _ -> i != older } + Waiting(merged, key, closed))) return
    }
  }

  /** Nothing already waiting is replaced any more (another event has been sent after it). */
  fun seal() {
    closed++
  }

  private fun deliverFirst() {
    while (true) {
      val now = waiting.load()
      val first = now.firstOrNull() ?: return
      if (waiting.compareAndSet(now, now.drop(1))) {
        send(first.event)
        return
      }
    }
  }
}
