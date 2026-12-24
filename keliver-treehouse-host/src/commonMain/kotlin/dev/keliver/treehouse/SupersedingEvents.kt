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
 * report of one widget's event replaces the undelivered one in that slot, so at most one report of it waits. A report never
 * moves past another event: an event that cannot be replaced (a click) closes every slot, so what was reported before the click
 * is delivered before it, and the click waits behind at most one report per state (the newest there was when it was
 * clicked), never behind a backlog. A command's `done`, `failed` and `cancelled` are never replaced
 * ([UiEvent.superseding] answers null for them).
 *
 * [event] runs on the UI dispatcher only; the slot is what the two threads share.
 */
internal class SupersedingEvents(
  private val post: (deliver: () -> Unit) -> Unit,
  private val send: (UiEvent) -> Unit,
) {
  private val open = HashMap<Any, AtomicReference<UiEvent?>>()

  /** How many slots are kept before the delivered ones are let go (a long scroll reports for an element per row, and no click). */
  private var pruneAt = MIN_PRUNE

  /** Tests: the slots kept. */
  internal val kept: Int get() = open.size

  fun event(uiEvent: UiEvent) {
    val key = uiEvent.supersedeKey
    if (key == null) {
      seal()
    } else {
      val slot = open[key]
      val older = slot?.load()
      if (older != null) {
        val merged = uiEvent.superseding(older)
        // Not set: the guest's thread took it meanwhile, so this one is a task of its own.
        if (merged != null && slot.compareAndSet(older, merged)) return
      }
    }
    val slot = AtomicReference<UiEvent?>(uiEvent)
    if (key != null) {
      if (open.size >= pruneAt) {
        open.values.removeAll { it.load() == null }
        pruneAt = maxOf(MIN_PRUNE, open.size * 2)
      }
      open[key] = slot
    }
    post { slot.exchange(null)?.let(send) }
  }

  /** Nothing already waiting is replaced any more (another event has been sent after it). */
  fun seal() {
    open.clear()
  }

  private companion object {
    const val MIN_PRUNE = 64
  }
}
