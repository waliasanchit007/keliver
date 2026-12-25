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
package dev.keliver.nav

/**
 * Decides, call by call, whether a kind's preparation may spend the next frame (NF5 B2, docs/nf5-b2/DESIGN.md 3.2
 * and 3.4). Set it as [KeliverNavController.preparationGate]; the default is a gate that is always open, so without
 * one a kind is prepared as soon as [KeliverNavPrepare] is composed. B3's idle policy is the real implementation
 * (closed from a touch-down until the finger is up and the screen has been quiet for a while).
 *
 * **What the driver does with it.**
 * - A preparation is a list of **calls** (a simple kind has two: the entry's start, then its content). The driver
 *   runs **one call per frame, never two, even with time left**, and asks the gate **before every call** (with the
 *   kind and the call's index, from 0), never while one is running. A call cannot be interrupted, so "the gate
 *   is closed" means exactly "no call is *started*".
 * - The driver asks for the **first** entry that has a call left, in the order the kinds were prepared: a closed
 *   gate for that kind holds the kinds behind it too.
 * - [maySpendCall] may be asked more than once for the same call: after it answered false the driver also asks it
 *   from a snapshot observer, to learn when to try again. It must be cheap and free of side effects.
 *
 * **How a closed gate wakes the driver.** A closed gate does **not** make the driver poll frames: nothing runs
 * until something the gate's answer depends on changes. That is (1) **snapshot state read inside [maySpendCall]**
 * (a `mutableStateOf` the gate's owner writes when the finger lifts or the quiet period ends: the driver is
 * woken by the write, with no recomposition needed), or (2) assigning a different [KeliverNavController.preparationGate]
 * (which is itself snapshot state). A gate that answers from anything else (a clock, a plain `var`) is **not
 * asked again** until one of those happens: put what it waits for in snapshot state and write it.
 *
 * Gates are asked on the guest's main thread, inside a frame or a snapshot read; they must not block.
 */
@ExperimentalKeliverNavApi
public fun interface KeliverNavPreparationGate {
  /**
   * True: the driver may run call [callIndex] of [kind]'s preparation in this frame. False: this frame runs no call,
   * and the driver waits until state this function read changes.
   */
  public fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean
}

/** Why an app drops every prepared kind ([KeliverNavController.discardAll]): the only reasons a caller may give. */
@ExperimentalKeliverNavApi
public enum class KeliverNavDiscardReason {
  /** The system warned about memory. Reported as [KeliverNavDropReason.MemoryPressure]. */
  MemoryPressure,

  /** The app went to the background. Reported as [KeliverNavDropReason.Background]. */
  Background,
}

/**
 * Why a prepared or parked kind entry was dropped ([KeliverNavListener.preparedDropped]).
 *
 * **More reasons may be added in a later release**, so a `when` over this enum needs an `else` branch.
 */
@ExperimentalKeliverNavApi
public enum class KeliverNavDropReason {
  /**
   * A tap arrived during the preparation: the route was composed fresh, inline. (A tap right after a back is none of these: the
   * kept entry is bound. It is dropped at the tap only when the one who calls `navigate` is a coroutine of the visit before,
   * which is still running and so cannot be told from a leaked one, or when its content throws as it goes back to the shell:
   * that is an error of the screen like any other thrown while composing, which a host ends the session for. Such a
   * coroutine is not reported as a leak, so a visit that navigates this way is prepared again, and dropped again, every time.)
   */
  Tap,

  /** [KeliverNavController.discard]. */
  Discarded,

  /** [KeliverNavController.discardAll] on a memory warning ([KeliverNavDiscardReason.MemoryPressure]). */
  MemoryPressure,

  /** [KeliverNavController.discardAll] when the app went to the background ([KeliverNavDiscardReason.Background]). */
  Background,

  /** A call took more than twice the limit ([KeliverNavListener.prepareTooSlow]); a second preparation in a row that does so marks the kind. */
  TooSlow,

  /** The park check found a coroutine of the visit still running, so the parked entry was not kept. */
  LeakedPark,

  /** A prepared or parked entry left the host's retained entries (its slot left the composition). */
  NotKept,

  /** The host left the composition: every prepared or parked entry it still held was dropped. */
  HostLeft,
}

/**
 * What the controller reports about prepared kinds, for B3's policy, for counters and for tests. Set it as
 * [KeliverNavController.listener]. Every method has an empty default, so an implementation overrides what it wants,
 * and a method added later breaks nobody. Called on the guest's main thread, once per event.
 */
@ExperimentalKeliverNavApi
public interface KeliverNavListener {
  /** A call of [kind]'s preparation ran, number [callIndex] (from 0), taking [millis] ms by the controller's clock. */
  public fun prepareCall(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long) {}

  /**
   * [kind]'s prepared (or parked) entry was dropped for [reason]. [callIndex] is the number of the next call it had
   * left, that is, how many had run: the call a tap landed before, and the plan's length (2 for a simple kind) for a
   * complete entry.
   */
  public fun preparedDropped(kind: KeliverNavKind<*, *>, reason: KeliverNavDropReason, callIndex: Int) {}

  /**
   * Call [callIndex] of [kind] took [millis] ms, more than twice the limit. Reported for EVERY such call. One slow
   * preparation does not stop the kind: its unfinished entry is dropped (a finished one is kept) and the kind is
   * prepared again under the usual policy (at the next quiet period); only two preparations in a row with a slow call
   * mark it. [marked] is true for the call that completes the mark: two preparations of [kind] in a row had a call over
   * twice the limit, so [kind] is opened inline from now on. The mark does not have to last: under [KeliverNavIdle], on a
   * host that sends its signals, the app's next return to the front removes it (otherwise it stays as long as the
   * controller). True once per mark; a call with [marked] false is "slow once".
   */
  public fun prepareTooSlow(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long, marked: Boolean) {}

  /** [kind]'s entry was popped and kept, ready to be bound again. */
  public fun parked(kind: KeliverNavKind<*, *>) {}

  /** [kind]'s entry was disposed (for whatever reason); [leaked]: because the park check found a coroutine of the visit alive. */
  public fun disposed(kind: KeliverNavKind<*, *>, leaked: Boolean) {}

  /** The idle policy ([KeliverNavIdle]) prepares [kind] again, the [count]th time in a row (from 1). */
  public fun preparedAgain(kind: KeliverNavKind<*, *>, count: Int) {}

  /** [kind] was dropped again after [count] preparations in a row: the idle policy leaves it to open inline from now on. */
  public fun reprepareStopped(kind: KeliverNavKind<*, *>, count: Int) {}
}

/** The listener nobody set. */
@OptIn(ExperimentalKeliverNavApi::class)
internal object NoKeliverNavListener : KeliverNavListener

/** The gate nobody set: always open. */
@OptIn(ExperimentalKeliverNavApi::class)
internal object OpenKeliverNavGate : KeliverNavPreparationGate {
  override fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean = true
}
