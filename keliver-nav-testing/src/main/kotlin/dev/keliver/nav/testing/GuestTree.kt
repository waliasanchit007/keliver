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
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.nav.testing

import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Create
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.PropertyChange
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A node of the tree the guest sent: its widget, its properties (by tag), its modifier, and its children (by children tag). */
internal class GuestNode(
  val id: Int,
  val widget: Int,
  val properties: Map<Int, JsonElement>,
  val modifier: List<ModifierElement>,
  val children: List<Pair<Int, List<GuestNode>>>,
) {
  val allChildren: List<GuestNode> get() = children.flatMap { it.second }

  /** Every node in this subtree, this one first. */
  fun descendants(): List<GuestNode> = listOf(this) + allChildren.flatMap { it.descendants() }

  /** The tree as text, **no ids**; [mask] says which `(path, property tag)` to leave out (texts the arguments feed). */
  fun dump(path: String = "", mask: Set<Pair<String, Int>> = emptySet()): String {
    val props = properties.entries.sortedBy { it.key }.filter { (path to it.key) !in mask }.joinToString(",") { "${it.key}=${it.value}" }
    val mods = modifier.joinToString(",") { "${it.tag.value}:${it.value}" }
    val kids = children.joinToString(",") { (tag, list) ->
      "$tag:" + list.withIndex().joinToString(",", "[", "]") { (i, c) -> c.dump("$path/$widget.$tag.$i", mask) }
    }
    return "$widget{$props|$mods|$kids}"
  }

  /** The `(path, property tag)` of every property of this tree that differs from [other]'s, same shape required. */
  fun differences(other: GuestNode, path: String = ""): List<Pair<String, Int>>? {
    if (widget != other.widget || modifier.map { it.tag.value to it.value } != other.modifier.map { it.tag.value to it.value }) return null
    val out = mutableListOf<Pair<String, Int>>()
    for (tag in properties.keys + other.properties.keys) {
      if (properties[tag] != other.properties[tag]) out += path to tag
    }
    if (children.map { it.first to it.second.size } != other.children.map { it.first to it.second.size }) return null
    for ((a, b) in children.zip(other.children)) {
      for ((i, pair) in a.second.zip(b.second).withIndex()) {
        out += pair.first.differences(pair.second, "$path/$widget.${a.first}.$i") ?: return null
      }
    }
    return out
  }
}

/** The whole tree at one moment: the root's children. */
internal class GuestTree(val root: List<GuestNode>) {
  /**
   * The kind's entry content: the container is the root's only node, its children the entries. A prepared kind is composed
   * under the others (the shell is the first entry; the host moves it to the top at the bind, so a bound kind is the last).
   * The content is what is **under the entry's content-epoch root**: the entry's own state, key and epoch are the frame's.
   */
  fun kindContent(bound: Boolean): List<GuestNode> {
    val container = root.singleOrNull() ?: return emptyList()
    val entries = container.allChildren
    if (entries.isEmpty()) return emptyList()
    // spike/bind-gap (`o`): the kind's entry is the last one, prepared or bound.
    val entry = entries.last()
    return entry.allChildren.flatMap { it.allChildren }
  }

  fun kindDump(bound: Boolean): String = kindContent(bound).joinToString(";") { it.dump() }

  /** Every string VALUE in the kind's content (a text property, at any depth of an object): not the dump, whose tag numbers a short string would match. */
  fun kindStrings(bound: Boolean): List<String> = kindContent(bound).flatMap { it.descendants() }.flatMap { node -> node.properties.values.flatMap { it.stringValues() } }

  /** The events the kind's content offers now, in tree order: a node's true-valued property that answers an event with no arguments. */
  fun kindEventCandidates(bound: Boolean): List<NodeEvent> = kindContent(bound).flatMap { it.descendants() }.flatMap { node ->
    node.properties.entries.sortedBy { it.key }.filter { (it.value as? JsonPrimitive)?.let { p -> !p.isString && p.content == "true" } == true }.flatMap { (tag, _) ->
      if (tag == MODIFIER_EVENT_TAG) node.modifierEvents() else listOf(NodeEvent(node.id, node.widget, tag))
    }
  }
}

/** The reserved property of every widget that carries modifier events (`clickable`, `onSizeChanged`, …): one Int event, the element's handle. */
private const val MODIFIER_EVENT_TAG = 1000

/** The modifier events a click-like element accepts with its handle alone (the others send payload words before the handle). */
private val HandleOnlyEvents = setOf("onClick", "onLongClick", "onDoubleClick")

/** One event per handle in the node's modifier: the value the host would echo for that element, which the element carries. */
private fun GuestNode.modifierEvents(): List<NodeEvent> = modifier.flatMap { element ->
  (element.value as? JsonObject).orEmpty().entries.filter { (key, v) ->
    key.length > 2 && key.startsWith("on") && (v as? JsonPrimitive)?.let { !it.isString && it.content.toIntOrNull() != null } == true
  }.map { (key, v) ->
    NodeEvent(id, widget, MODIFIER_EVENT_TAG, fixedArgs = listOf(v), label = "modifier event $key", notFiredBecause = if (key in HandleOnlyEvents) null else "it sends payload words the harness cannot make up")
  }
}

/**
 * A property that may be an event (events and boolean properties are both `true` in the tree: firing it tells which). [fixedArgs]
 * are the arguments known beforehand (a modifier event's handle); the harness makes up the rest from the event's type.
 */
internal data class NodeEvent(
  val id: Int,
  val widget: Int,
  val tag: Int,
  val fixedArgs: List<JsonElement> = emptyList(),
  val label: String? = null,
  val notFiredBecause: String? = null,
) {
  override fun toString(): String = "widget $widget ${label ?: "event $tag"}"
}

private fun JsonElement.stringValues(): List<String> = when (this) {
  is JsonPrimitive -> if (isString) listOf(content) else emptyList()
  is JsonObject -> values.flatMap { it.stringValues() }
  is JsonArray -> flatMap { it.stringValues() }
}

/** Folds the guest's batches into a tree, as the host would apply them. */
internal class TreeFolder {
  private class Mutable(val id: Int, val widget: Int) {
    val properties = mutableMapOf<Int, JsonElement>()
    var modifier: List<ModifierElement> = emptyList()
    val children = sortedMapOf<Int, MutableList<Mutable>>()

    fun freeze(): GuestNode = GuestNode(id, widget, properties.toMap(), modifier, children.map { (tag, list) -> tag to list.map { it.freeze() } })
  }

  private val nodes = mutableMapOf<Int, Mutable>()
  private val root = Mutable(Id.Root.value, -1)

  init {
    nodes[Id.Root.value] = root
  }

  fun apply(changes: List<Change>) {
    for (change in changes) {
      when (change) {
        is Create -> nodes[change.id.value] = Mutable(change.id.value, change.tag.value)
        is PropertyChange -> nodes.getValue(change.id.value).properties[change.propertyTag.value] = change.value
        is ModifierChange -> nodes.getValue(change.id.value).modifier = change.elements
        is ChildrenChange.Add -> {
          val list = nodes.getValue(change.id.value).children.getOrPut(change.tag.value) { mutableListOf() }
          list.add(change.index, nodes.getValue(change.childId.value))
        }
        is ChildrenChange.Move -> {
          val list = nodes.getValue(change.id.value).children.getValue(change.tag.value)
          val moved = list.subList(change.fromIndex, change.fromIndex + change.count).toList()
          repeat(change.count) { list.removeAt(change.fromIndex) }
          val dest = if (change.fromIndex > change.toIndex) change.toIndex else change.toIndex - change.count
          list.addAll(dest, moved)
        }
        is ChildrenChange.Remove -> {
          val list = nodes.getValue(change.id.value).children.getValue(change.tag.value)
          @Suppress("DEPRECATION")
          repeat(change.count) { list.removeAt(change.index) }
        }
      }
    }
  }

  fun snapshot(): GuestTree = GuestTree(root.freeze().allChildren)
}
