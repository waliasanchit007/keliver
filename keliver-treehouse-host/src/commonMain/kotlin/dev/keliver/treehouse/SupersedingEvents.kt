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
 * Each event is a task for the guest's thread ([post]), which sends ([send]) whatever the task's slot holds when it runs. A newer
 * report of one key ([UiEvent.supersedeKey]: a widget's event, by kind) empties the slot of the undelivered one and waits in a task
 * of its own, at the end. So the guest gets the events in the order they were sent, less the reports that a later one said
 * again; no report overtakes one of another key (a list's viewport and its fields). A task whose slot is empty does nothing.
 *
 * An event that cannot be replaced (a click) closes every slot: what was reported before the click is delivered before it, and
 * what is reported after it, after it. It waits behind at most one report per key (the newest there was when it was clicked),
 * never behind a backlog. A command's `done`, `failed` and `cancelled` are never replaced ([UiEvent.superseding] answers null
 * for them).
 *
 * [event] runs on the UI dispatcher only; the slot is what the two threads share.
 */
internal class SupersedingEvents(
  private val post: (deliver: () -> Unit) -> Unit,
  private val send: (UiEvent) -> Unit,
) {
  private val open = HashMap<Any, AtomicReference<UiEvent?>>()

  fun event(uiEvent: UiEvent) {
    val key = uiEvent.supersedeKey
    var newest = uiEvent
    if (key == null) {
      seal()
    } else {
      val olderSlot = open[key]
      val older = olderSlot?.load()
      if (older != null) {
        val merged = uiEvent.superseding(older)
        // Not emptied: the guest's thread took it meanwhile, so there is nothing to merge with.
        if (merged != null && olderSlot.compareAndSet(older, null)) newest = merged
      }
    }
    val slot = AtomicReference<UiEvent?>(newest)
    if (key != null) open[key] = slot
    post { slot.exchange(null)?.let(send) }
  }

  /** Nothing already waiting is replaced any more (another event has been sent after it). */
  fun seal() {
    open.clear()
  }
}
