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
package dev.keliver.protocol.host

/**
 * What a guest's widget tree may weigh on the UI thread's stack. A path from the root weighs [WIDGET_WEIGHT] per widget on it (the
 * root too) and [ELEMENT_WEIGHT] per modifier element of each of them. One unit is what one padding element took in a release build
 * on the iOS simulator's main thread (922 bytes: 9,082 fit in its 8,372,224). Bytes per level, measured there the same way (nesting
 * until the process ended, one kind per process; stack divided by the levels that fit):
 *
 * | Kind | Bytes per level | Units it is charged |
 * |---|---|---|
 * | Box | 5,615 | 14 |
 * | Card | 10,027 | 14 |
 * | Surface | 8,685 | 14 |
 * | Scaffold | 12,743 | 14 |
 * | BoxWithConstraints | 4,404 | 14 |
 * | AnimatedVisibility | 9,557 | 14 |
 * | AnimatedContent | 5,615 | 14 |
 * | Box + verticalScroll (3 elements) | 12,151 | 23 |
 * | Box + clickable, Box + graphicsLayer (1 element) | 5,615 | 17 |
 * | Box + padding (per element) | 922 | 3 |
 *
 * The protocol host sees a widget's and a modifier's tag, numbers each schema chooses, not its kind: every widget is charged as the
 * heaviest kind measured (Scaffold) and every element as the heaviest per element (verticalScroll's), the safe side for kinds not
 * measured. So no unit costs more than 922 bytes in any shape measured.
 */
public object TreeWeights {
  /** What a widget weighs: the heaviest kind measured, Scaffold's 12,743 bytes, in units of 922 bytes. */
  public const val WIDGET_WEIGHT: Int = 14

  /** What a modifier element weighs: verticalScroll's three elements took 6,536 bytes past their box. */
  public const val ELEMENT_WEIGHT: Int = 3

  /**
   * The heaviest path from the root on a UI thread with a small or unknown stack: 27 widgets without modifiers. At 922 bytes a unit
   * it takes 348,516 bytes, a third of a 1 MB stack, in a release build.
   */
  public const val SMALL_STACK_LIMIT: Int = 378

  /**
   * The heaviest path from the root on a UI thread with a large stack (4 MB or more; the main thread of iOS and Android has 8 MB):
   * 81 widgets without modifiers. In a release build it takes 1,045,548 bytes, a quarter of 4 MB; a debug build's frames are about
   * three times larger, so there it takes about 3.2 MB, under half of 8 MB.
   */
  public const val LARGE_STACK_LIMIT: Int = 1_134

  /** The stack from which [LARGE_STACK_LIMIT] applies. */
  public const val LARGE_STACK_BYTES: Long = 4L * 1024 * 1024

  /**
   * The most nodes one guest session may hold (created and not removed), and the most children one parent may hold under one
   * tag. Far above any honest screen (a lazy list holds its window, not its items); a change past either is refused like the other
   * shapes and ends the session, so that a faulty guest cannot make the UI thread hold or walk an unbounded tree.
   */
  public const val MAX_NODES: Int = 100_000

  /** See [MAX_NODES]. */
  public const val MAX_CHILDREN: Int = 10_000

  /** The limit for a UI thread whose stack has [stackBytes] bytes; unknown (null) is small. */
  public fun forStackBytes(stackBytes: Long?): Int =
    if (stackBytes != null && stackBytes >= LARGE_STACK_BYTES) LARGE_STACK_LIMIT else SMALL_STACK_LIMIT
}
