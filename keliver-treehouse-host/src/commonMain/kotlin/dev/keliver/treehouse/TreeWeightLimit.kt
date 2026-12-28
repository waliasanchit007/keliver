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
 * so a frame that was recorded is never refused when it is replayed, nor a screen drawn live refused in a picture of it.
 *
 * The first call fixes it for the process, and every later call returns the same value:
 * - an app's `TreehouseApp.Spec.maxTreeWeight`, when an app that names one was created before;
 * - otherwise `TreeWeights.forStackBytes` of the stack of the thread it is called on, when that is the UI thread (1,134 on an
 *   Android main thread and on an iPhone linked with an 8 MB main stack, 559 on an iPhone's default 1,032,192 bytes);
 * - otherwise (called on another thread, or on the JVM) that of a stack that cannot be read: 559.
 *
 * So call it on the UI thread: Treehouse does, when it makes an adapter and when the recorder applies its first batch.
 */
public object TreeWeightLimit {
  /** 0 until fixed. */
  private val fixed = AtomicInt(0)

  /** The limit of this process; see [TreeWeightLimit]. Call it on the UI thread. */
  public fun current(): Int {
    val now = fixed.load()
    if (now != 0) return now
    val read = TreeWeights.forStackBytes(uiThreadStackBytes())
    return if (fixed.compareAndSet(0, read)) read else fixed.load()
  }

  /**
   * An app's `Spec.maxTreeWeight`, when the app is created: refused when it is not positive, or when the process already uses
   * another value (read from the stack before this app was created, or named by another app).
   */
  internal fun setFromSpec(value: Int, appName: String) {
    require(value > 0) {
      "TreehouseApp.Spec.maxTreeWeight of $appName is $value; it must be positive (leave it null for the limit the UI thread's " +
        "stack holds)"
    }
    if (fixed.compareAndSet(0, value)) return
    val was = fixed.load()
    check(was == value) {
      "TreehouseApp.Spec.maxTreeWeight of $appName is $value, but this process already draws with $was (read from the UI " +
        "thread's stack, or named by another app's Spec): a recorded frame must be replayed under the limit it was recorded " +
        "under. Create the app before any screen or cached frame is drawn, and give every app the same value"
    }
  }

  /** Tests only: forget the fixed value. */
  internal fun resetForTest() {
    fixed.store(0)
  }
}
