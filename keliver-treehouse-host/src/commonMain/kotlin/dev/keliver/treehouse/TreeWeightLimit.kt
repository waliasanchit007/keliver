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

import dev.keliver.protocol.host.TreeWeights
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The one limit of a widget tree's heaviest path in this process, in `TreeWeights` units: the live screen's adapter, a preloaded
 * screen's, the frame recorder's fold, a cached frame's replay (`CachedFrameContent`) and [ChangeListRenderer] all take it from here,
 * so a frame that was recorded is refused when it is replayed only in the two cases below, and a screen drawn live is not refused
 * in a picture of it.
 *
 * It is fixed once for the process, and from then on every call returns that value:
 * - an app's `TreehouseApp.Spec.maxTreeWeight`, when an app that names one is created before the value is fixed;
 * - otherwise, at the first call on the UI thread whose stack can be read, `TreeWeights.forStackBytes` of that stack (1,134 on
 *   an Android main thread and on an iPhone linked with an 8 MB main stack, 559 on an iPhone's default 1,032,192 bytes).
 *
 * Until then, a call on another thread, or where the stack cannot be read (the JVM), answers 559 and fixes nothing. Two frames
 * meet a smaller limit than they were recorded under: one prepared off the UI thread before the value is fixed (559), and one kept
 * from before an app update whose limit is lower (a smaller `maxTreeWeight`). Where it weighs more than that limit it is refused,
 * and the live screen draws instead.
 *
 * Call it on the UI thread: Treehouse does, when it makes an adapter and when the recorder applies its first batch.
 */
@KeliverFrameFoldApi
public object TreeWeightLimit {
  /** 0 until fixed. */
  private val fixed = AtomicInt(0)

  /** The limit of this process; see [TreeWeightLimit]. Call it on the UI thread. */
  public fun current(): Int {
    val now = fixed.load()
    if (now != 0) return now
    val bytes = uiThreadStackBytes() ?: return TreeWeights.forStackBytes(null)
    val read = TreeWeights.forStackBytes(bytes)
    return if (fixed.compareAndSet(0, read)) read else fixed.load()
  }

  /**
   * An app's `Spec.maxTreeWeight`, when the app is created. Refused when it is not positive. When the process already draws with
   * another value (read from the UI thread's stack before this app was created, or named by another app), that value stays, since
   * a recorded frame must be replayed under the limit it was recorded under, and the returned line says so for the log.
   */
  internal fun setFromSpec(value: Int, appName: String): String? {
    require(value > 0) {
      "TreehouseApp.Spec.maxTreeWeight of $appName is $value; it must be positive (leave it null for the limit the UI thread's " +
        "stack holds)"
    }
    if (fixed.compareAndSet(0, value)) return null
    val was = fixed.load()
    if (was == value) return null
    return "TreehouseApp.Spec.maxTreeWeight of $appName is $value, but this process already draws with $was (read from the UI " +
      "thread's stack, or named by another app's Spec) and keeps it. Create the app before any screen is drawn, and give every " +
      "app the same value"
  }

  /** Tests only: forget the fixed value. */
  internal fun resetForTest() {
    fixed.store(0)
  }
}
