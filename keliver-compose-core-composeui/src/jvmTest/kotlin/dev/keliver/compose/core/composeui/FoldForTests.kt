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
package dev.keliver.compose.core.composeui

import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.PropertyTag

/**
 * Folds change batches into the current tree, as one list a fresh host can apply: per live widget
 * its Create, its properties' last values (first-set order), its last modifier; then its children
 * (recursively) and their Adds, in order. Move and Remove are applied while folding (Move as the
 * Compose applier and [ScopedChildren.move] define it); a Remove that is not a detach drops the
 * subtree. A stand-in for NF5's fold (the bench's `CachedFrameReplayBenchmark` has the same one),
 * for `CachedFrameContentTest` and `CachedFramePixelGateTest`.
 */
internal fun fold(batches: List<List<Change>>): List<Change> {
  class Node(val create: Create?) {
    val properties = LinkedHashMap<PropertyTag, PropertyChange>()
    var modifier: ModifierChange? = null
    val children = LinkedHashMap<ChildrenTag, MutableList<Id>>()
  }
  val nodes = HashMap<Id, Node>()
  nodes[Id.Root] = Node(null)
  fun drop(id: Id) {
    val node = nodes.remove(id) ?: return
    node.children.values.forEach { it.forEach(::drop) }
  }
  for (batch in batches) {
    for (change in batch) {
      when (change) {
        is Create -> nodes[change.id] = Node(change)
        is PropertyChange -> nodes.getValue(change.id).properties[change.propertyTag] = change
        is ModifierChange -> nodes.getValue(change.id).modifier = change
        is ChildrenChange.Add -> nodes.getValue(change.id).children.getOrPut(change.tag) { ArrayList() }.add(change.index, change.childId)
        is ChildrenChange.Move -> {
          val list = nodes.getValue(change.id).children.getValue(change.tag)
          val moved = (0 until change.count).map { list.removeAt(change.fromIndex) }
          list.addAll(if (change.toIndex > change.fromIndex) change.toIndex - change.count else change.toIndex, moved)
        }
        is ChildrenChange.Remove -> {
          val list = nodes.getValue(change.id).children.getValue(change.tag)
          @Suppress("DEPRECATION")
          repeat(change.count) {
            val removed = list.removeAt(change.index)
            if (!change.detach) drop(removed)
          }
        }
      }
    }
  }
  val out = ArrayList<Change>()
  fun emit(id: Id) {
    val node = nodes.getValue(id)
    node.create?.let(out::add)
    out += node.properties.values
    node.modifier?.let(out::add)
    for ((tag, children) in node.children) {
      children.forEachIndexed { index, child ->
        emit(child)
        out += ChildrenChange.Add(id, tag, child, index)
      }
    }
  }
  emit(Id.Root)
  return out
}
