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
package dev.keliver.compose.remote

import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * What the host has already run of a guest state's commands (`ScrollState`, `LazyListState`): the last
 * sequence number it ran, by the guest state's id. It lives beside the host's widgets, not beside the
 * host's state, so a host state made afresh under a live guest (a hoisted state across an `if`, a
 * modifier inserted before `verticalScroll`, a frame cache replaying a recorded property) is
 * handed the guest's last command again and does not run it a second time.
 *
 * Main thread only (the renderer's). Bounded: the oldest states are forgotten past [LIMIT].
 */
@KeliverGeneratedApi
public object CommandLedger {
  private const val LIMIT = 1024
  private val last = LinkedHashMap<Int, Int>()

  /**
   * True the first time [seq] of the guest state [stateId] is seen (and records it): the host runs the
   * command then. A command whose state has no id (0: a hand-built wire) is always new here; the caller
   * keeps its own record.
   */
  public fun claim(stateId: Int, seq: Int): Boolean {
    if (stateId == 0) return true
    if (last[stateId] == seq) return false
    last.remove(stateId)
    last[stateId] = seq
    if (last.size > LIMIT) last.remove(last.keys.first())
    return true
  }

  /** For tests: forget every state. */
  public fun reset() {
    last.clear()
  }
}
