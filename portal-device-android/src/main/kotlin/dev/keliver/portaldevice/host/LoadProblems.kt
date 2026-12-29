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
package dev.keliver.portaldevice.host

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What keeps the app from being shown, and trying again: [retry] calls [loadAgain], once however often it is asked, until
 * that load has ended. What an earlier load, or the code it brought, still reports by then is not told.
 */
internal class LoadProblems(private val loadAgain: () -> Unit) {
  /** [problem] is on the screen; [retrying]: a load that may clear it is under way. */
  data class Shown(val problem: HostProblem, val retrying: Boolean)

  private val mutableShown = MutableStateFlow<Shown?>(null)

  /** Null: nothing keeps the app from being shown. */
  val shown: StateFlow<Shown?> = mutableShown.asStateFlow()

  private val lock = Any()
  private var newest = 0

  /** Where the load that starts now tells how it ends. */
  fun attempt(): Attempt = synchronized(lock) { Attempt(newest) }

  /** Loads again, unless nothing is wrong or it is already doing so. */
  fun retry() {
    synchronized(lock) {
      val now = mutableShown.value
      if (now == null || now.retrying) return
      newest++
      mutableShown.value = now.copy(retrying = true)
    }
    loadAgain()
  }

  inner class Attempt(private val number: Int) {
    fun loaded() = synchronized(lock) {
      if (number == newest) mutableShown.value = null
    }

    /** The load failed, or the code it brought did. The first is the cause: closing crashed code reports more after it. */
    fun failed(problem: HostProblem) = synchronized(lock) {
      if (number == newest && mutableShown.value?.retrying != false) mutableShown.value = Shown(problem, retrying = false)
    }
  }
}
