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
 *
 * The limit ([forStackBytes]) lets the heaviest path take half of the UI thread's stack in a release build: one unit for every 1,844
 * bytes, at most [MAX_TREE_WEIGHT]. An iPhone's main thread has 1,032,192 bytes unless the app is linked with a larger stack
 * (`-Wl,-stack_size,0x800000` gives 8 MB): 559 there, and for a stack that cannot be read. From 2,091,096 bytes up the limit is
 * [MAX_TREE_WEIGHT]. The other half is for what the tree's frames do not count: the platform's and Compose's own frames below the
 * root, a text's layout at the deepest widget, a lazy list's prefetch (which starts from the frame loop, not inside the list). A
 * debug build's frames are about three times larger: there 559 units take about 1.5 MB, more than an iPhone's default stack.
 *
 * **Android's drawing thread.** A second stack ends a deep tree on Android, whatever the UI thread's: libhwui's RenderThread draws
 * the layers (RenderNodes) of a frame inside each other, one recursion per nested layer, on a stack of about 1 MB of its own.
 * Measured on Android 15 emulators (arm64), release and debug alike (it is native system code): 214 nested layers draw, 235 end the
 * process (a stack overflow in `RenderNodeDrawable::drawContent`), the same for `clip`, `graphicsLayer(rotationZ)`, Card and Surface
 * (one layer each); `verticalScroll` and AnimatedVisibility make two a level. 280 clip elements on one path weighed 1,064 units
 * at 3 each, under the old limit of 1,134, and ended the app. iOS replays layers on a drawing queue whose 536,576 bytes held at
 * least 804 of them (NestedLayersIosTest): no limit comes from there.
 *
 * So a member that makes layers weighs by them, in the same one limit: a layer weighs [LAYER_WEIGHT], 11, which lets a path of
 * [MAX_TREE_WEIGHT] hold 103 layers, half of the 214 that drew. The other half is for the layers no member declares: the window's
 * own and the platform's above the root, and a layer found later in a member that is weighed as plain (a weight is never raised
 * after 0.5.0, docs/COMPATIBILITY_RULES.md). The schema declares the layers (`@DrawingLayers`, keliver-schema) and its generated
 * host protocol answers them ([GeneratedHostProtocol.widgetLayers], [GeneratedHostProtocol.modifierLayers]); a schema that declares
 * none (an app's own widgets) weighs [WIDGET_WEIGHT] and [ELEMENT_WEIGHT] as before. The weights are the same on every platform.
 */
public object TreeWeights {
  /** What a widget weighs: the heaviest kind measured, Scaffold's 12,743 bytes, in units of 922 bytes. */
  public const val WIDGET_WEIGHT: Int = 14

  /** What a modifier element weighs: verticalScroll's three elements took 6,536 bytes past their box. */
  public const val ELEMENT_WEIGHT: Int = 3

  /** What one drawing layer weighs: [MAX_TREE_WEIGHT] / 11 is 103 layers, half of the 214 Android's drawing thread held. */
  public const val LAYER_WEIGHT: Int = 11

  /**
   * What a widget whose host code nests [layers] drawing layers around its content weighs: the larger of [WIDGET_WEIGHT] and
   * [LAYER_WEIGHT] per layer (a Card's one layer: 14; AnimatedVisibility's two: 22). [layers] is taken in 0..16.
   */
  public fun widgetWeight(layers: Int): Int = maxOf(WIDGET_WEIGHT, layers.coerceIn(0, MAX_LAYERS) * LAYER_WEIGHT)

  /**
   * What a modifier element that nests [layers] drawing layers weighs: [LAYER_WEIGHT] per layer (a clip: 11), [ELEMENT_WEIGHT] when
   * it makes none. [layers] is taken in 0..16.
   */
  public fun elementWeight(layers: Int): Int = if (layers <= 0) ELEMENT_WEIGHT else layers.coerceAtMost(MAX_LAYERS) * LAYER_WEIGHT

  /**
   * The highest limit [forStackBytes] gives, from a stack of 2,091,096 bytes up: 81 widgets without modifiers. In a release build it
   * takes 1,045,548 bytes, an eighth of 8 MB; in a debug build about 3.1 MB.
   */
  public const val MAX_TREE_WEIGHT: Int = 1_134

  /**
   * The most nodes one guest session may hold (created and not removed), and the most children one parent may hold under one
   * tag. Far above any honest screen (a lazy list holds its window, not its items); a change past either is refused like the other
   * shapes and ends the session, so that a faulty guest cannot make the UI thread hold or walk an unbounded tree.
   */
  public const val MAX_NODES: Int = 100_000

  /** See [MAX_NODES]. */
  public const val MAX_CHILDREN: Int = 10_000

  /**
   * The limit for a UI thread whose stack has [stackBytes] bytes: half of it in units of 922 bytes, at most [MAX_TREE_WEIGHT], never
   * below 1. Unknown (null) is taken as 1,032,192 bytes, an iPhone main thread's default: 559.
   */
  public fun forStackBytes(stackBytes: Long?): Int =
    ((stackBytes ?: UNKNOWN_STACK_BYTES) / STACK_BYTES_PER_UNIT).coerceIn(1L, MAX_TREE_WEIGHT.toLong()).toInt()

  /** The most layers one member declares (the schema parser refuses more). */
  private const val MAX_LAYERS = 16

  /** Twice the bytes of one unit in a release build: the tree takes at most half of the stack. */
  private const val STACK_BYTES_PER_UNIT: Long = 1_844

  /** The stack taken for a thread that cannot be read: an iPhone main thread's default, the smallest UI thread measured. */
  private const val UNKNOWN_STACK_BYTES: Long = 1_032_192
}
