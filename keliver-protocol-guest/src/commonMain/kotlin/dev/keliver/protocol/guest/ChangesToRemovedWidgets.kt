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
package dev.keliver.protocol.guest

import dev.keliver.RedwoodCodegenApi

/**
 * The order to send a frame's changes in, as their indices, or null for the order they were made in.
 *
 * Compose may remove a widget and then take a child out of it: `movableContentOf` content that leaves a `key(…)` group, when the group goes
 * and others beside it stay. To the host the child went with its parent, and the parent's id means nothing after its remove. So such a
 * change goes just before the remove that took its parent away. The changes between the two are about the children of other widgets, or
 * about what a widget is like, and hold in either order.
 *
 * @param count how many changes there are.
 * @param late the indices, ascending, of the removes and moves among the children of a widget that is gone at the end of the frame.
 * @param gone the widgets removed for good, without those that went with their parent.
 * @param parentId the id of the widget whose children the change at an index is about; called for [late] only.
 * @suppress For generated code use only.
 */
@RedwoodCodegenApi
public fun orderBeforeParentsAreRemoved(
  count: Int,
  late: List<Int>,
  gone: List<ProtocolWidget>,
  parentId: (index: Int) -> Int,
): List<Int>? {
  if (late.isEmpty()) return null

  // By widget, the remove that took it away, its own or an ancestor's.
  val removedAt = mutableMapOf<Int, Int>()
  for (widget in gone) {
    removedAt[widget.id.value] = widget.removeIndex
    widget.depthFirstWalk { _, _, children ->
      for (child in children.widgets) removedAt[child.id.value] = widget.removeIndex
    }
  }

  val before = mutableMapOf<Int, MutableList<Int>>()
  val moved = mutableSetOf<Int>()
  for (index in late) {
    val removal = removedAt[parentId(index)] ?: continue
    if (removal < index) {
      before.getOrPut(removal) { mutableListOf() } += index
      moved += index
    }
  }
  if (moved.isEmpty()) return null

  val order = ArrayList<Int>(count)
  fun add(index: Int) {
    // What goes before this one can be a remove too, with changes of its own to go before it.
    before[index]?.forEach(::add)
    order += index
  }
  for (index in 0 until count) {
    if (index !in moved) add(index)
  }
  return order
}
