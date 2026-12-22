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
package dev.keliver.widget

import dev.keliver.RedwoodCodegenApi

/**
 * Events a widget sends while [together] runs go to the guest as ONE unit, in the order they were sent (NF5 B4c, docs/SHOW_BEFORE_COMPUTE.md
 * 3.2): a host reveals a prepared screen and then sends the click that opens it, and no guest frame may run between the two.
 *
 * Main thread only, like every widget call. A sink that can send several events in one task calls [take] from its `sendEvent`; one
 * that cannot never does, and its events go out one by one as always, in the same order, so a batch is never needed for correctness
 * of the order, only for the task.
 */
@RedwoodCodegenApi
public object EventBatch {
  private class Group(val owner: Any, val flush: (List<Any>) -> Unit) {
    val events = ArrayList<Any>()
  }

  private var open: ArrayList<Group>? = null

  /** Whether [together] is running on this thread. */
  internal val isOpen: Boolean get() = open != null

  /**
   * Takes [event] into the open batch for [owner] (a sink's identity) and returns true; false when no batch is open, and the
   * sink sends the event itself. When the batch ends, [flush] is called once per owner with that owner's events in order.
   */
  public fun take(owner: Any, event: Any, flush: (List<Any>) -> Unit): Boolean {
    val groups = open ?: return false
    val group = groups.firstOrNull { it.owner === owner } ?: Group(owner, flush).also { groups += it }
    group.events += event
    return true
  }

  /** Runs [block]; what it sends goes out when it returns (or throws), one task per sink. Nested calls join the outer batch. */
  public fun together(block: () -> Unit) {
    if (open != null) {
      block()
      return
    }
    val groups = ArrayList<Group>()
    open = groups
    try {
      block()
    } finally {
      open = null
      for (group in groups) group.flush(group.events)
    }
  }
}
