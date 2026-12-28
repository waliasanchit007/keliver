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

import androidx.collection.MutableIntList
import androidx.collection.MutableIntObjectMap
import androidx.collection.MutableIntSet
import androidx.collection.mutableIntObjectMapOf
import androidx.collection.mutableIntSetOf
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
  /**
   * The heaviest path from the root this guest may build, in [TreeWeights] units: a change past it is refused and ends the
   * guest's session. Positive (0 or less is refused here). By default the limit of a stack that cannot be read,
   * `TreeWeights.forStackBytes(null)` (559); Treehouse passes the one limit of its process (`TreeWeightLimit`). A value past
   * what the UI thread's stack holds switches the protection off: the stack overflows and the process ends instead.
   */
  private val maxTreeWeight: Int = TreeWeights.forStackBytes(null),
) : UiChangesSink {
  init {
    require(maxTreeWeight > 0) { "maxTreeWeight is $maxTreeWeight; it must be positive (the root alone weighs $NODE_WEIGHT)" }
  }

  private val eventSink: UiEventSink = ReportingUiEventSink(eventSink)

  private val protocol = when (protocol) {
    is GeneratedHostProtocol -> protocol
  }

  private val nodes =
    mutableIntObjectMapOf<ProtocolNode<W>>(Id.Root.value, RootProtocolNode(container))

  private val removeNodeById = IdVisitor { nodes.remove(it.value) }

  private val changedWidgets = mutableScatterSetOf<ChangeListener>()

  /** The parents a Remove of this batch took children from: their heights are lowered once, at the batch's end. */
  private val lowered = mutableScatterSetOf<ProtocolNode<W>>()

  /** Children read by [lowerHeights] and [exactHeight], for the tests that hold them linear. */
  internal var heightSteps: Long = 0

  /** Nodes available for reuse. */
  private val pool = ArrayDeque<ProtocolNode<W>>()

  /**
   * P2-10: node ids whose CREATE was skipped because this host doesn't know the
   * widget tag (host widget system older than the guest bundle). Kept so later
   * references fail with a self-diagnosing message instead of a bare
   * "Unknown widget ID N" (which reads like a protocol bug, not a version skew).
   */
  private val skippedByUnknownTag = mutableIntObjectMapOf<Int>()

  /** The unknown widget tags already logged. */
  private val loggedUnknownTags = mutableIntSetOf()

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

    // Left by a batch that a refusal ended.
    lowered.clear()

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
            // Once per tag: a guest can send any number of such nodes, and each line is work on the UI thread.
            if (!loggedUnknownTags.add(change.tag.value)) continue
            println(
              "keliver: host widget system has no widget for tag ${change.tag.value} — " +
                "skipping node ${change.id.value}. The host library predates the guest " +
                "bundle; update the host (republish + rebuild) or gate the bundle's widgetVersion.",
            )
            continue
          }
          val widgetSystem = this.widgetSystem ?: return
          // The root is in [nodes] too.
          require(nodes.size <= TreeWeights.MAX_NODES) {
            "Insert attempted to hold more than ${TreeWeights.MAX_NODES} widgets (widget ${change.id.value})"
          }
          val node = widgetProtocol.createNode(id, widgetSystem)
          // A node weighs its own layers from the start (a pooled node is reused for the same tag, with the same weight).
          node.weight = TreeWeights.widgetWeight(protocol.widgetLayers(change.tag))
          node.height = node.weight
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
              refuseCycleOrDepth(node, child)
              require(children.nodes.size < TreeWeights.MAX_CHILDREN) {
                "Add attempted to give widget ${node.id.value} more than ${TreeWeights.MAX_CHILDREN} children under one tag"
              }
              children.insert(change.index, child)
              child.parent = node
              raiseHeights(node, child.height)
            }

            is Move -> {
              children.move(change.fromIndex, change.toIndex, change.count)
            }

            is Remove ->
              @Suppress("DEPRECATION") // For compatibility with old guests.
              {
                // A count of zero removes nothing: no node to lower.
                if (change.count == 0) continue
                for (childIndex in change.index until change.index + change.count) {
                  val child = children.nodes[childIndex]
                  child.parent = null
                  if (!change.detach) {
                    child.visitIds(removeNodeById)
                    poolOrDetach(child)
                  }
                }
                children.remove(change.index, change.count)
                // Lowered once per parent at the end of the batch: a scan of the children per Remove would make many removes
                // under one parent quadratic. Until then a height is an upper bound, which a check that would refuse makes exact.
                lowered += node
              }
          }

          val widget = node.widget
          if (widget is ChangeListener) {
            changedWidgets += widget
          }
        }

        is UiModifierChange -> {
          val node = node(id)
          refuseOrWeigh(node, change)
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

    if (lowered.isNotEmpty()) {
      // A parent removed later in the batch is no node of this tree any more; its height does not matter.
      lowered.forEach { parent -> if (nodes[parent.id.value] === parent) lowerHeights(parent) }
      lowered.clear()
    }

    if (changedWidgets.isNotEmpty()) {
      changedWidgets.forEach { widget ->
        widget.onEndChanges()
      }
      changedWidgets.clear()
    }
  }

  /**
   * Refuses an `Add` of [child] under [parent] that would make the tree a cycle (the root, a node already in some children, or
   * one of [parent]'s ancestors, [parent] itself included) or a path heavier than [maxTreeWeight]. Composition, measuring,
   * drawing, `visitIds` and `detach` recurse down the tree, and Compose recurses once more per modifier element: a cycle, or a
   * path of very many nodes and modifiers, would overflow the UI thread's stack and end the process. Only a faulty guest sends
   * such a change; the refusal throws as the adapter's other refusals do, which ends that guest's session.
   */
  private fun refuseCycleOrDepth(parent: ProtocolNode<W>, child: ProtocolNode<W>) {
    require(child !is RootProtocolNode<*>) { "Add attempted to insert the root (into ${parent.id.value})" }
    require(child.parent == null) {
      "Add attempted to insert widget ${child.id.value} into ${parent.id.value}, but it is already a child of ${child.parent?.id?.value}"
    }
    var above = 0
    var at: ProtocolNode<W>? = parent
    while (at != null) {
      require(at !== child) { "Add attempted to insert widget ${child.id.value} into its own descendant ${parent.id.value}" }
      above += at.weight
      at = at.parent
    }
    if (above + child.height <= maxTreeWeight) return
    val weight = above + exactHeight(child)
    require(weight <= maxTreeWeight) {
      "Add attempted to nest widget ${child.id.value} into ${parent.id.value}: its heaviest path would weigh $weight, " +
        "past this host's limit of $maxTreeWeight ($LIMIT_SETTING)"
    }
  }

  /**
   * Refuses a modifier change that would make a path through [node] heavier than [maxTreeWeight], before any element reaches a
   * widget; otherwise [node] weighs its new elements: each by its drawing layers ([UiModifierChange.elementsWeight]), above the
   * widget's own weight ([TreeWeights.widgetWeight]). The count walks the chain in a loop (`Modifier` walks it so), once: linear.
   */
  private fun refuseOrWeigh(node: ProtocolNode<W>, change: UiModifierChange) {
    var elements = 0
    change.modifier.forEach { elements++ }
    val elementsWeight = if (change.elementsWeight >= 0) change.elementsWeight.toLong() else elements.toLong() * ELEMENT_WEIGHT
    // Against the root, which holds no modifier, an element weight that no sum below could reach: so the sums cannot overflow.
    require(elementsWeight <= maxTreeWeight) {
      "Modifier change attempted to give widget ${node.id.value} $elements modifier elements, weighing " +
        "$elementsWeight, past this host's limit of $maxTreeWeight alone ($LIMIT_SETTING)"
    }
    val weight = TreeWeights.widgetWeight(protocol.widgetLayers(node.widgetTag)) + elementsWeight.toInt()
    var above = 0
    var at = node.parent
    while (at != null) {
      above += at.weight
      at = at.parent
    }
    var heaviestBelow = node.height - node.weight
    if (above + weight + heaviestBelow > maxTreeWeight) heaviestBelow = exactHeight(node) - node.weight
    require(above + weight + heaviestBelow <= maxTreeWeight) {
      "Modifier change attempted to give widget ${node.id.value} $elements modifier elements: its heaviest path would weigh " +
        "${above + weight + heaviestBelow}, past this host's limit of $maxTreeWeight ($LIMIT_SETTING)"
    }
    val wasHeight = node.height
    node.weight = weight
    node.height = weight + heaviestBelow
    // Taller: the ancestors are raised. Shorter: they keep their heights, never less than the truth, as after a Remove's last
    // step; a scan of each ancestor's children here would make a batch of such changes quadratic.
    if (node.height > wasHeight) node.parent?.let { raiseHeights(it, node.height) }
  }

  /** After a child of [height] went into [from]: [from] and its ancestors weigh at least their own and what they hold. */
  private fun raiseHeights(from: ProtocolNode<W>, height: Int) {
    var at: ProtocolNode<W>? = from
    var below = height
    while (at != null && at.height < below + at.weight) {
      at.height = below + at.weight
      below = at.height
      at = at.parent
    }
  }

  /** After children left [from]: its height and its ancestors' again, from the children each holds now. */
  private fun lowerHeights(from: ProtocolNode<W>) {
    var at: ProtocolNode<W>? = from
    while (at != null) {
      // The root's tag is no widget's (a protocol may throw on it), and nothing sits above it: it keeps its height, never
      // less than the truth. Every other node was made from its tag, so the protocol knows that tag.
      if (at is RootProtocolNode<*>) return
      val tallest = tallestChild(at)
      if (tallest + at.weight == at.height) return
      at.height = tallest + at.weight
      at = at.parent
    }
  }

  /** The greatest height among [node]'s children, 0 for none. */
  private fun tallestChild(node: ProtocolNode<W>): Int {
    var tallest = 0
    forEachChild(node) {
      heightSteps++
      if (it.height > tallest) tallest = it.height
    }
    return tallest
  }

  private inline fun forEachChild(node: ProtocolNode<W>, block: (ProtocolNode<W>) -> Unit) {
    if (node is RootProtocolNode<*>) {
      node.children(ChildrenTag.Root)?.nodes?.forEach(block)
      return
    }
    // Every node but the root was made from its tag, so the protocol knows that tag.
    val tags = protocol.widget(node.widgetTag)?.childrenTags ?: return
    for (tag in tags) node.children(ChildrenTag(tag))?.nodes?.forEach(block)
  }

  /**
   * The exact height of [top], stored on it and on every node under it. A height is an upper bound (a Remove lowers them at the
   * end of its batch, a lighter modifier never), so a check that would refuse asks this before it refuses: a path refused is one
   * that is really too heavy. It reads [top]'s subtree once, in a list rather than by recursion.
   */
  private fun exactHeight(top: ProtocolNode<W>): Int {
    // Parents before their children; read backwards, children before their parents.
    val order = ArrayList<ProtocolNode<W>>()
    order += top
    var i = 0
    while (i < order.size) {
      forEachChild(order[i]) { order += it }
      i++
    }
    for (j in order.indices.reversed()) {
      val node = order[j]
      node.height = node.weight + tallestChild(node)
    }
    return top.height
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

    // Collect the subtree under each reuse root.
    putReuseSubtrees(idToNode, changes)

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
   * Populates [idToNode] with the descendants of its reuse roots, each parent's children in the order of their `Add`s.
   *
   * One pass indexes the batch's `Add`s by parent, and one walk with an explicit stack visits each node and each `Add` once: time
   * linear in the batch. (It searched the whole batch once per level before, quadratic in a long chain.) The walks over a reuse
   * tree that follow (hash, compare, assign) recurse, so a node deeper than [MAX_TREE_DEPTH] is refused here, before any of them.
   */
  private fun putReuseSubtrees(
    idToNode: MutableIntObjectMap<ReuseNode<W>>,
    uiChanges: List<UiChange>,
  ) {
    val addsByParent = mutableIntObjectMapOf<MutableIntList>()
    val added = MutableIntSet()
    val addedTwice = MutableIntSet()
    for ((index, uiChange) in uiChanges.withIndex()) {
      val change = (uiChange as? UiChildrenChange)?.change as? Add ?: continue
      addsByParent.getOrPut(change.id.value) { MutableIntList() }.add(index)
      if (!added.add(change.childId.value)) addedTwice += change.childId.value
    }

    val stack = ArrayDeque<ReuseNode<W>>()
    idToNode.forEachValue { stack.addLast(it) }
    while (stack.isNotEmpty()) {
      val parent = stack.removeLast()
      val adds = addsByParent[parent.widgetId.value] ?: continue // No children in this batch.
      adds.forEach { index ->
        val change = (uiChanges[index] as UiChildrenChange).change as Add
        // A child added more than once in one batch (moved: added, detached, added elsewhere) belongs to no one shape: which
        // parent the walk credits it to depends on the order of the walk, and a pool match on the wrong one drops the Create the
        // other Add needs. Every parent that adds it is ineligible, and with it its reuse root (shapesEqual refuses a tree with
        // an ineligible node), so the batch runs as sent.
        if (change.childId.value in addedTwice) parent.eligibleForReuse = false
        if (change.childId.value in idToNode) return@forEach // Child already collected.
        require(parent.depth < maxTreeWeight / NODE_WEIGHT) {
          "Add attempted to nest widgets deeper than ${maxTreeWeight / NODE_WEIGHT}, what this host's limit of $maxTreeWeight " +
            "holds ($LIMIT_SETTING; widget ${change.childId.value} into ${change.id.value})"
        }
        val child = ReuseNode<W>(
          widgetId = change.childId,
          childrenTag = change.tag,
          indexInParent = change.index,
          changeIndexForAdd = index,
          depth = parent.depth + 1,
        )
        idToNode[change.childId.value] = child
        parent.children += child
        stack.addLast(child)
      }
    }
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
    /** The nodes from the reuse root down to this one; the root is 1. */
    val depth: Int = 1,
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

  // A guest reaches every refusal below by naming the root (id 0) in a change. Each is an IllegalArgumentException, as the
  // adapter's own refusals are, so the session ends through its handler the same way whichever node refused.
  override fun apply(change: UiPropertyChange, eventSink: UiEventSink) {
    throw IllegalArgumentException("The root takes no property (got property ${change.tag.value})")
  }

  override fun children(tag: ChildrenTag) = when (tag) {
    ChildrenTag.Root -> children

    // This is the old value of ChildrenTag.Root
    // TODO Remove support for this once 0.18.0 (or newer) is the oldest Redwood supported.
    ChildrenTag(1) -> children

    else -> throw IllegalArgumentException("The root has no children tag ${tag.value}")
  }

  override fun visitIds(visitor: IdVisitor) {
    children.visitIds(visitor)
  }

  override val widget: Widget<W> get() = this

  override val value: W get() = throw IllegalArgumentException("The root is no widget")

  override var modifier: Modifier
    get() = throw IllegalArgumentException("The root has no modifier")
    set(_) {
      throw IllegalArgumentException("The root takes no modifier")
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

/** Where an app sets the tree-weight limit, named by every refusal of a path. */
internal const val LIMIT_SETTING = "set by HostProtocolAdapter's maxTreeWeight, in Treehouse TreehouseApp.Spec.maxTreeWeight"

/** What one widget weighs on a path, the root too: [TreeWeights.WIDGET_WEIGHT], where the measurements are. */
internal const val NODE_WEIGHT = TreeWeights.WIDGET_WEIGHT

/** What one modifier element weighs on a path: [TreeWeights.ELEMENT_WEIGHT]. */
internal const val ELEMENT_WEIGHT = TreeWeights.ELEMENT_WEIGHT

/** The default limit of the heaviest path from the root (a stack that cannot be read: 559), the root's own weight included. */
internal val MAX_PATH_WEIGHT: Int = TreeWeights.forStackBytes(null)

/**
 * The deepest widget tree the default limit holds, in nodes from the root, the root included: 39. The reuse pass, which walks
 * subtrees before their weights are known, counts nodes against `maxTreeWeight / NODE_WEIGHT`.
 */
internal val MAX_TREE_DEPTH: Int = MAX_PATH_WEIGHT / NODE_WEIGHT
