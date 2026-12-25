/*
 * Copyright (C) 2021 Square, Inc.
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

import androidx.collection.MutableIntObjectMap
import androidx.collection.mutableIntObjectMapOf
import androidx.collection.mutableScatterSetOf
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange.Add
import dev.keliver.protocol.ChildrenChange.Move
import dev.keliver.protocol.ChildrenChange.Remove
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.widget.ChangeListener
import dev.keliver.widget.GuestContainer
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlin.native.ObjCName

/**
 * Runs the host side of the protocol.
 *
 * This type receives [Change]s from the guest and applies them to the widget tree as children of
 * the provided container.
 *
 * It sends events from widgets to the guest via [eventSink].
 */
@OptIn(RedwoodCodegenApi::class)
@ObjCName("HostProtocolAdapter", exact = true)
public class HostProtocolAdapter<W : Any>(
  @Suppress("UNUSED_PARAMETER")
  guestVersion: RedwoodVersion,
  container: Widget.Children<W>,
  protocol: HostProtocol,
  widgetSystem: WidgetSystem<W>,
  eventSink: UiEventSink,
  private val leakDetector: LeakDetector,
) : UiChangesSink {
  private val eventSink: UiEventSink = ReportingUiEventSink(eventSink)

  private val protocol = when (protocol) {
    is GeneratedHostProtocol -> protocol
  }

  private val nodes =
    mutableIntObjectMapOf<ProtocolNode<W>>(Id.Root.value, RootProtocolNode(container))

  private val removeNodeById = IdVisitor { nodes.remove(it.value) }

  private val changedWidgets = mutableScatterSetOf<ChangeListener>()

  /** Nodes available for reuse. */
  private val pool = ArrayDeque<ProtocolNode<W>>()

  /**
   * P2-10: node ids whose CREATE was skipped because this host doesn't know the
   * widget tag (host widget system older than the guest bundle). Kept so later
   * references fail with a self-diagnosing message instead of a bare
   * "Unknown widget ID N" (which reads like a protocol bug, not a version skew).
   */
  private val skippedByUnknownTag = mutableIntObjectMapOf<Int>()

  /**
   * Cleared by [close] to break the reference to platform widget factories (on iOS, Swift objects
   * held across the Kotlin/Swift boundary). Upstream Redwood #2899.
   */
  private var widgetSystem: WidgetSystem<W>? = widgetSystem

  private var closed = false

  /** The container, until this guest's first changes: an adapter is one guest, however that one came to replace another. */
  private var startsIn: GuestContainer? = container as? GuestContainer

  override fun sendChanges(changes: List<UiChange>) {
    check(!closed)
    // With the changes, not when this adapter is made: until then the guest before it may still be on screen.
    startsIn?.guestStarting()
    startsIn = null

    @Suppress("NAME_SHADOWING")
    val changes = applyReuse(changes)

    for (i in changes.indices) {
      val change = changes[i]
      val id = change.id
      when (change) {
        is UiCreate -> {
          val widgetProtocol = protocol.widget(change.tag)
          if (widgetProtocol == null) {
            skippedByUnknownTag.put(change.id.value, change.tag.value)
            println(
              "keliver: host widget system has no widget for tag ${change.tag.value} — " +
                "skipping node ${change.id.value}. The host library predates the guest " +
                "bundle; update the host (republish + rebuild) or gate the bundle's widgetVersion.",
            )
            continue
          }
          val widgetSystem = this.widgetSystem ?: return
          val node = widgetProtocol.createNode(id, widgetSystem)
          val old = nodes.put(change.id.value, node)
          require(old == null) {
            "Insert attempted to replace existing widget with ID ${change.id.value}"
          }
        }

        is UiChildrenChange -> {
          val change = change.change
          val node = node(id)
          val children = node.children(change.tag) ?: continue
          when (change) {
            is Add -> {
              val child = node(change.childId)
              children.insert(change.index, child)
            }

            is Move -> {
              children.move(change.fromIndex, change.toIndex, change.count)
            }

            is Remove ->
              @Suppress("DEPRECATION") // For compatibility with old guests.
              {
                if (!change.detach) {
                  for (childIndex in change.index until change.index + change.count) {
                    val child = children.nodes[childIndex]
                    child.visitIds(removeNodeById)
                    poolOrDetach(child)
                  }
                }
                children.remove(change.index, change.count)
              }
          }

          val widget = node.widget
          if (widget is ChangeListener) {
            changedWidgets += widget
          }
        }

        is UiModifierChange -> {
          val node = node(id)
          node.reuse = change.reuse

          val widgetSystem = this.widgetSystem ?: return
          change.modifier.forEachUnscoped { element ->
            widgetSystem.apply(node.widget.value, element)
          }

          node.updateModifier(change.modifier)

          val widget = node.widget
          if (widget is ChangeListener) {
            changedWidgets += widget
          }
        }

        is UiPropertyChange -> {
          val node = node(change.id)
          node.apply(change, eventSink)

          val widget = node.widget
          if (widget is ChangeListener) {
            changedWidgets += widget
          }
        }
      }
    }

    if (changedWidgets.isNotEmpty()) {
      changedWidgets.forEach { widget ->
        widget.onEndChanges()
      }
      changedWidgets.clear()
    }
  }

  internal fun node(id: Id): ProtocolNode<W> {
    return checkNotNull(nodes[id.value]) {
      val tag = skippedByUnknownTag[id.value]
      if (tag != null) {
        "Widget tag $tag (node ${id.value}) is unknown to this host — the host widget " +
          "system is older than the guest bundle. Update the host library or gate the " +
          "bundle's widgetVersion."
      } else {
        "Unknown widget ID ${id.value}"
      }
    }
  }

  /**
   * The host widgets of the node [id] and everything under it, the node's own first, then each
   * descendant in the order the tree visits them. A node the adapter did not create (an unknown widget
   * tag it skipped) is absent. Empty when [id] is not a node of this adapter. It is what NF5's
   * recorder asks at the `ready` edge: which scrollers are at their origin and how each text laid out
   * (docs/SHOW_BEFORE_COMPUTE.md 2.3, 5.2). It reads, and changes nothing.
   */
  @KeliverFrameMarksApi
  public fun widgetsUnder(id: Id): List<HostedWidget<W>> {
    if (closed) return emptyList()
    val top = nodes[id.value] ?: return emptyList()
    val out = mutableListOf<HostedWidget<W>>()
    top.visitIds { visited ->
      val node = nodes[visited.value]
      if (node != null) out += HostedWidget(visited, node.widgetTag, node.widget)
    }
    return out
  }

  /**
   * Proactively clear held widgets. (This avoids problems when mixing garbage-collected Kotlin
   * objects with reference-counted Swift objects.)
   */
  public fun close() {
    closed = true

    nodes.forEachValue { node ->
      node.detach()
    }
    nodes.clear()

    for (node in pool) {
      node.detach()
    }
    pool.clear()

    // Break the reference to the widget system (Swift objects on iOS). Upstream Redwood #2899.
    widgetSystem = null
    startsIn = null
  }

  private fun poolOrDetach(removedNode: ProtocolNode<W>) {
    if (removedNode.reuse) {
      setEventGateEnabledRecursively(removedNode, enabled = false)
      removedNode.shapeHash = shapeHash(protocol, removedNode)
      pool.addFirst(removedNode)
      if (pool.size > POOL_SIZE) {
        val evicted = pool.removeLast() // Evict the least-recently added element.
        watchForLeaksAndDetach(evicted, "evicted from reuse pool")
      }
    } else {
      watchForLeaksAndDetach(removedNode, "not eligible for reuse")
    }
  }

  private fun watchForLeaksAndDetach(node: ProtocolNode<W>, note: String) {
    leakDetector.watchReference(node.widget.value, note)
    leakDetector.watchReference(node.widget, note)
    leakDetector.watchReference(node, note)

    // Detaching frees the node's reference to the widget, so this must be done last.
    node.detach()
  }

  /**
   * Implements widget reuse (view recycling).
   *
   * When a widget is eligible from reuse:
   *
   *  * It is removed from [pool].
   *  * It is added to [nodes], alongside its descendant nodes.
   *
   * Returns the updated set of changes that omits any changes that were implemented with reuse.
   */
  private fun applyReuse(changes: List<UiChange>): List<UiChange> {
    if (pool.isEmpty()) return changes // Short circuit reuse.

    // Find nodes that have Modifier.reuse
    val idToNode = mutableIntObjectMapOf<ReuseNode<W>>()
    var lastCreatedId = Id.Root
    for (change in changes) {
      if (change is UiCreate) {
        lastCreatedId = change.id
        continue
      }
      if (change !is UiModifierChange) continue

      // Must have a reuse modifier.
      if (!change.reuse) continue

      // Must have a Create node that precedes it.
      if (lastCreatedId != change.id) continue

      idToNode[lastCreatedId.value] = ReuseNode(
        widgetId = lastCreatedId,
        // This is the root of the reuse tree, so it will never have a children tag from a parent.
        childrenTag = ChildrenTag(-1),
      )
    }

    // Return early if there's no widgets to attempt to reuse for this set of changes.
    if (idToNode.isEmpty()) return changes

    // Collect node information in rounds, eventually terminating when we loop through all of the
    // changes without encountering an 'Add' change that we hadn't seen in a prior round.
    while (putNodesForChildrenOfNodes(idToNode, changes)) {
      // Keep going.
    }

    // We know the shape of each subtree. Process the Create and ChildrenChange objects.
    populateCreateIndexAndEligibleForReuse(idToNode, changes)

    // If the _shape_ of a reuse candidate matches a pooled node, remove the corresponding changes
    // and use the pooled node.
    val changesAndNulls: Array<UiChange?> = changes.toTypedArray()
    idToNode.forEachValue { reuseNode ->
      // Only look for reuse roots.
      if (reuseNode.changeIndexForAdd != -1) return@forEachValue

      // Find a pooled node with the same shape hash.
      val shapeHash = shapeHash(protocol, reuseNode)
      if (shapeHash == 0L) return@forEachValue // Ineligible for pooling.
      val pooledNodeIndex = pool.indexOfFirst { it.shapeHash == shapeHash }
      if (pooledNodeIndex == -1) return@forEachValue // No shape match.

      // Confirm the reuse node has the same shape. (This defends against hash collisions.)
      val pooledNode = pool[pooledNodeIndex]
      if (!shapesEqual(protocol, reuseNode, pooledNode)) return@forEachValue

      // Success! Take the pooled node.
      pool.removeAt(pooledNodeIndex)
      reuseNode.assignPooledNodeRecursive(nodes, changesAndNulls, pooledNode)
      setEventGateEnabledRecursively(pooledNode, enabled = true)
      pooledNode.shapeHash = 0L // An updated hash will be computed if it's pooled again.
    }

    // Build a new changes list that omits the events we no longer need.
    return changesAndNulls.filterNotNull()
  }

  private fun setEventGateEnabledRecursively(node: ProtocolNode<W>, enabled: Boolean) {
    node.setEventGateEnabled(enabled)
    val childrenTags = protocol.widget(node.widgetTag)?.childrenTags ?: return
    for (tag in childrenTags) {
      node.children(ChildrenTag(tag))?.nodes?.forEach { child ->
        setEventGateEnabledRecursively(child, enabled)
      }
    }
  }

  /**
   * Populate [idToNode] with the immediate children of the elements of [idToNode]. Call this
   * function in rounds until the entire tree is constructed.
   *
   * Returns true if new child nodes were found and added.
   */
  private fun putNodesForChildrenOfNodes(
    idToNode: MutableIntObjectMap<ReuseNode<W>>,
    uiChanges: List<UiChange>,
  ): Boolean {
    var nodesAddedToMap = false
    for ((index, uiChange) in uiChanges.withIndex()) {
      val change = (uiChange as? UiChildrenChange)?.change as? Add?
      if (change == null) continue
      val parent = idToNode[change.id.value] ?: continue // Parent isn't reused.
      if (change.childId.value in idToNode) continue // Child already created.

      val child = ReuseNode<W>(
        widgetId = change.childId,
        childrenTag = change.tag,
        indexInParent = change.index,
        changeIndexForAdd = index,
      )
      idToNode[change.childId.value] = child
      parent.children += child
      nodesAddedToMap = true
    }

    return nodesAddedToMap
  }

  /** Returns true if any nodes were added to the map. */
  private fun populateCreateIndexAndEligibleForReuse(
    idToNode: MutableIntObjectMap<ReuseNode<W>>,
    uiChanges: List<UiChange>,
  ) {
    for ((index, change) in uiChanges.withIndex()) {
      when {
        // Track the Create for each node in the reuse nodes.
        change is UiCreate -> {
          val node = idToNode[change.id.value]
          if (node != null) {
            node.changeIndexForCreate = index
            node.widgetTag = change.tag
          }
        }

        // Any other children change disqualifies this node from reuse.
        change is UiChildrenChange && change.change !is Add -> {
          val node = idToNode[change.id.value] ?: continue
          node.eligibleForReuse = false
        }
      }
    }
  }

  internal class ReuseNode<W : Any>(
    val widgetId: Id,
    /** Which of its parent's slots this node is added to. */
    val childrenTag: ChildrenTag,
    /** Where this node goes in that slot. */
    val indexInParent: Int = -1,
    /**
     * The index in the changes list to remove if the reuse is performed. This is -1 if this node
     * is the root of the reuse subtree.
     */
    var changeIndexForAdd: Int = -1,
  ) {
    /** Another index in the changes list to clear if the reuse is performed. */
    var changeIndexForCreate: Int = -1

    val children = mutableListOf<ReuseNode<W>>()
    var eligibleForReuse = true
    var widgetTag: WidgetTag = UnknownWidgetTag

    /**
     * When a reused node matches a newly-created node, this puts the reused node and its
     * descendants into the nodes map.
     */
    fun assignPooledNodeRecursive(
      nodes: MutableIntObjectMap<ProtocolNode<W>>,
      changesAndNulls: Array<UiChange?>,
      pooled: ProtocolNode<W>,
    ) {
      // Reuse the node.
      pooled.id = widgetId
      val old = nodes.put(widgetId.value, pooled)
      require(old == null) {
        "Insert attempted to replace existing widget with ID ${widgetId.value}"
      }

      // Remove the corresponding changes that we avoided by node reuse. We don't clear the 'Add'
      // that adds the node to its new parent.
      changesAndNulls[changeIndexForCreate] = null
      if (changeIndexForAdd != -1) {
        changesAndNulls[changeIndexForAdd] = null
      }

      for (child in children) {
        child.assignPooledNodeRecursive(
          nodes = nodes,
          pooled = pooled.children(child.childrenTag)!!.nodes[child.indexInParent],
          changesAndNulls = changesAndNulls,
        )
      }
    }
  }
}

@OptIn(RedwoodCodegenApi::class)
private class RootProtocolNode<W : Any>(
  children: Widget.Children<W>,
) : ProtocolNode<W>(Id.Root),
  Widget<W> {
  override val widgetTag: WidgetTag get() = UnknownWidgetTag

  override val widgetName: String get() = "RootProtocolNode"

  private val children = ProtocolChildren(children)

  override fun apply(change: UiPropertyChange, eventSink: UiEventSink) {
    throw AssertionError("unexpected: $change")
  }

  override fun children(tag: ChildrenTag) = when (tag) {
    ChildrenTag.Root -> children

    // This is the old value of ChildrenTag.Root
    // TODO Remove support for this once 0.18.0 (or newer) is the oldest Redwood supported.
    ChildrenTag(1) -> children

    else -> throw AssertionError("unexpected: $tag")
  }

  override fun visitIds(visitor: IdVisitor) {
    children.visitIds(visitor)
  }

  override val widget: Widget<W> get() = this

  override val value: W get() = throw AssertionError()

  override var modifier: Modifier
    get() = throw AssertionError()
    set(_) {
      throw AssertionError()
    }

  override fun detach() {
    // Do nothing because 'children' is owned by the host's RedwoodView.
  }
}

/** A node's id and widget tag with the host widget it drew, as [HostProtocolAdapter.widgetsUnder] returns it. */
@KeliverFrameMarksApi
public class HostedWidget<W : Any>(
  public val id: Id,
  public val widgetTag: WidgetTag,
  public val widget: Widget<W>,
)

/**
 * Cache a fixed number of recently removed widgets with the 'reuse' modifier. This number balances
 * the number of cache hits against the memory cost of the pool, and the cost of searching the pool
 * for a match.
 */
internal const val POOL_SIZE = 16
