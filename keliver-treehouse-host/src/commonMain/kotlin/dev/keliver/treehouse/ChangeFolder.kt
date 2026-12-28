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
package dev.keliver.treehouse

import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.FrameMarks
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.SnapshotChangeList
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.TreeWeights
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.PlaceholderText
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * NF5 A3a: folds the raw [Change] batches a content receives (before `HostProtocolAdapter`) into one
 * snapshot that recreates the tree the host drew for the subtree under the `Modifier.cachedFrame`
 * marker, and only that (docs/SHOW_BEFORE_COMPUTE.md 2.3, 2.4, 5.2, I2 and I11).
 *
 * Feed every batch, in order, to [apply]; call [fold] at the `ready` edge. The fold keeps its own
 * tree (Create, properties, modifiers, Add, Move, Remove with and without `detach`), so a node
 * removed and re-added, or moved, is where the host has it. It then writes the subtree, in an order a
 * fresh host can apply (a node's Create, its modifier and properties, then each child followed by its
 * Add), applying these rules:
 *
 * - **Pruning.** Children the entry policy calls hidden (NF1's retained entries below the top, (B)'s
 *   prepared entries) are dropped with their subtrees. So are `notCached()` subtrees, in both
 *   levels. Detached nodes are not attached, so they never appear.
 * - **Only what is shown.** A lazy list's rows the host did not lay out ([LaidOutRows]) are dropped
 *   with their subtrees, in both levels; the list's counts of rows before and after its window are
 *   kept, so the replayed list is at its origin with the same rows in view.
 * - **Replayable only.** A widget or modifier that the rules do not list blocks the fold
 *   ([FoldResult.Blocked]); nothing is replayable by default. The framework markers and the reuse
 *   modifier are not written.
 * - **`@NeverCached`** values are never written, in either level.
 * - **Position keys:** lazy item keys are replaced by the node's position, in both levels.
 * - **[FrameFoldContent.Shell]:** every string of a text property (at its text paths, if it has them) is
 *   replaced by a placeholder with the same line count, and a `@Url` property is written as null (not
 *   left out: a widget without a required value draws nothing), unless its node is `cached()`. A modifier whose value is not an
 *   object blocks (`nonObjectModifier:<tag>`) when the rules name properties of its tag, and also when
 *   the known-property lists have no entry for the tag at all. For a
 *   structured value (a `RichText`'s spans) each string inside is replaced and the rest kept, so the
 *   widget keeps its height. Every property the lists do not name is kept as it is, `@StyleToken`
 *   ones included.
 *
 * A batch the fold cannot follow (an unknown id, an index out of range) never throws: the fold is
 * marked inconsistent and [fold] blocks from then on, because a stored frame must be the drawn tree.
 *
 * The snapshot keeps the guest's node ids. The marked node must be a direct child of the root and
 * the only marked one in what is shown; the recorder (A3c) holds the other conditions of 2.3.
 *
 * Limit: the keys of a JSON object inside a structured text value are kept (they are the value
 * class's field names). A `Map<String, String>` typed text value would keep its keys.
 */
@KeliverFrameFoldApi
@OptIn(KeliverFrameMarksApi::class)
public class ChangeFolder internal constructor(
  private val rules: FrameFoldRules,
  private val entryPolicy: HiddenEntryPolicy,
  private val textShapes: TextLineShapes,
  private val laidOutRows: LaidOutRows,
  /**
   * The host adapter's `maxTreeWeight`, named by this module's tests only. Null: the process's one limit,
   * [TreeWeightLimit.current], read when the first batch is applied (on the UI thread), the one every adapter of the process
   * draws with, so the fold is never more lenient or stricter than the host that draws the batches.
   */
  private val treeWeightLimit: Int?,
) {
  public constructor(
    rules: FrameFoldRules,
    entryPolicy: HiddenEntryPolicy,
    textShapes: TextLineShapes,
    laidOutRows: LaidOutRows = LaidOutRows.All,
  ) : this(rules, entryPolicy, textShapes, laidOutRows, null)

  private val maxTreeWeight: Int by lazy(LazyThreadSafetyMode.NONE) {
    val limit = treeWeightLimit ?: TreeWeightLimit.current()
    require(limit > 0) { "maxTreeWeight is $limit; it must be positive" }
    limit
  }

  private val nodes = mutableMapOf<Int, Node>()
  private val root = Node(Id.Root, WidgetTag(-1), attached = true)
  private var inconsistent = false

  /** The parents a Remove of this batch took children from: their heights are lowered once, at the batch's end. */
  private val lowered = LinkedHashSet<Node>()

  init {
    nodes[Id.Root.value] = root
  }

  /** Applies one batch of the guest's changes, as the host does. */
  public fun apply(changes: List<Change>) {
    if (inconsistent) return
    for (change in changes) {
      if (!applyOne(change)) {
        inconsistent = true
        lowered.clear()
        return
      }
    }
    // A parent forgotten later in the batch is no node any more; its height does not matter.
    for (parent in lowered) if (parent === root || nodes[parent.id.value] === parent) lowerHeights(parent)
    lowered.clear()
  }

  private fun applyOne(change: Change): Boolean {
    when (change) {
      is Create -> {
        if (nodes.containsKey(change.id.value) || nodes.size > TreeWeights.MAX_NODES) return false
        nodes[change.id.value] = Node(change.id, change.tag, attached = false).also {
          it.weight = widgetWeight(change.tag.value)
          it.height = it.weight
        }
      }

      is PropertyChange -> {
        val node = nodes[change.id.value] ?: return false
        if (node === root) return false
        node.properties[change.propertyTag.value] = change.value
      }

      is ModifierChange -> {
        val node = nodes[change.id.value] ?: return false
        if (node === root) return false
        // The host adapter's weight rule (its refuseOrWeigh, with UiChange.fromProtocol's element weights): a path's nodes and
        // modifier elements, each by its drawing layers. Reserved tags never reach it; every other element is counted, an unknown
        // one too, as there.
        var elementsWeight = 0L
        for (element in change.elements) {
          if (!FrameCacheTags.isReserved(element.tag.value)) {
            elementsWeight += TreeWeights.elementWeight(rules.modifierLayers[element.tag.value] ?: 0)
          }
        }
        if (elementsWeight > maxTreeWeight) return false
        val weight = widgetWeight(node.widgetTag.value) + elementsWeight.toInt()
        var above = 0
        var at = node.parent
        while (at != null) {
          above += at.weight
          at = at.parent
        }
        var heaviestBelow = node.height - node.weight
        if (above + weight + heaviestBelow > maxTreeWeight) heaviestBelow = exactHeight(node) - node.weight
        if (above + weight + heaviestBelow > maxTreeWeight) return false
        val wasHeight = node.height
        node.weight = weight
        node.height = weight + heaviestBelow
        if (node.height > wasHeight) node.parent?.let { raiseHeights(it, node.height) }
        node.modifier = change.elements
      }

      is ChildrenChange.Add -> {
        val parent = nodes[change.id.value] ?: return false
        val child = nodes[change.childId.value] ?: return false
        if (child === root || child.attached) return false
        // A cycle, or a path heavier than the host draws, is refused by the host's adapter too; here it makes the fold
        // inconsistent before the walks below (which recurse) can meet it.
        var above = 0
        var at: Node? = parent
        while (at != null) {
          if (at === child) return false
          above += at.weight
          at = at.parent
        }
        if (above + child.height > maxTreeWeight && above + exactHeight(child) > maxTreeWeight) return false
        val list = parent.children.getOrPut(change.tag.value) { mutableListOf() }
        if (change.index !in 0..list.size || list.size >= TreeWeights.MAX_CHILDREN) return false
        list.add(change.index, child)
        child.attached = true
        child.parent = parent
        raiseHeights(parent, child.height)
      }

      is ChildrenChange.Move -> {
        val list = nodes[change.id.value]?.children?.get(change.tag.value) ?: return false
        val from = change.fromIndex
        val to = change.toIndex
        val count = change.count
        if (count < 1 || from < 0 || from + count > list.size || to < 0 || to > list.size) return false
        val dest = if (from > to) to else to - count
        if (dest < 0 || dest + count > list.size) return false
        move(list, from, to, count, dest)
      }

      is ChildrenChange.Remove -> {
        val parent = nodes[change.id.value] ?: return false
        val list = parent.children[change.tag.value] ?: return false

        @Suppress("DEPRECATION") // Old guests send counts above one.
        val count = change.count
        if (count < 0 || change.index < 0 || change.index + count > list.size) return false
        // A count of zero removes nothing, as on the host.
        if (count == 0) return true
        val removed = list.subList(change.index, change.index + count).toList()
        list.subList(change.index, change.index + count).clear()
        for (node in removed) {
          node.attached = false
          node.parent = null
          if (!change.detach) forget(node)
        }
        // Lowered once per parent at the end of the batch: one scan of its children per removal would make many removes quadratic.
        lowered += parent
      }
    }
    return true
  }

  /** What a widget of [tag] weighs by its drawing layers, as the host adapter weighs it (`TreeWeights.widgetWeight`). */
  private fun widgetWeight(tag: Int): Int = TreeWeights.widgetWeight(rules.widgetLayers[tag] ?: 0)

  /** The same moves `HostProtocolAdapter` makes (its `MutableList.move`), including the swap. */
  private fun move(list: MutableList<Node>, from: Int, to: Int, count: Int, dest: Int) {
    if (count == 1) {
      if (from == to + 1 || from == to - 1) {
        val fromEl = list[from]
        list[from] = list.set(to, fromEl)
      } else {
        val el = list.removeAt(from)
        list.add(dest, el)
      }
    } else {
      val view = list.subList(from, from + count)
      val copy = view.toMutableList()
      view.clear()
      list.addAll(dest, copy)
    }
  }

  /** A node removed without `detach` is gone, with everything under it. */
  private fun forget(node: Node) {
    // An explicit stack: what a guest sent must not decide how deep this thread's stack goes.
    val stack = ArrayDeque<Node>()
    stack.addLast(node)
    while (stack.isNotEmpty()) {
      val next = stack.removeLast()
      nodes.remove(next.id.value)
      for (list in next.children.values) stack.addAll(list)
    }
  }

  /** After a child of [height] went into [from]: [from] and its ancestors weigh at least their own and what they hold. */
  private fun raiseHeights(from: Node, height: Int) {
    var at: Node? = from
    var below = height
    while (at != null && at.height < below + at.weight) {
      at.height = below + at.weight
      below = at.height
      at = at.parent
    }
  }

  /** After children left [from]: its height and its ancestors' again, from the children each holds now. */
  private fun lowerHeights(from: Node) {
    var at: Node? = from
    while (at != null) {
      var tallest = 0
      for (list in at.children.values) for (child in list) if (child.height > tallest) tallest = child.height
      if (tallest + at.weight == at.height) return
      at.height = tallest + at.weight
      at = at.parent
    }
  }

  /**
   * The exact height of [top], stored on it and on every node under it: a height is an upper bound (a Remove lowers them at the
   * end of its batch, a lighter modifier not at all), so a check that would refuse asks this first, as the host adapter does.
   */
  private fun exactHeight(top: Node): Int {
    // Parents before their children; read backwards, children before their parents. An explicit list, not recursion.
    val order = ArrayList<Node>()
    order += top
    var i = 0
    while (i < order.size) {
      for (list in order[i].children.values) order.addAll(list)
      i++
    }
    for (j in order.indices.reversed()) {
      val node = order[j]
      var tallest = 0
      for (list in node.children.values) for (child in list) if (child.height > tallest) tallest = child.height
      node.height = node.weight + tallest
    }
    return top.height
  }

  /** True once a batch could not be followed: [fold] blocks from then on. */
  public val isInconsistent: Boolean get() = inconsistent

  /**
   * Every node that carries the `cachedFrame` marker in the tree the guest has attached, hidden entries included, in tree order. The recorder (A3c) reads the `ready` edge and the
   * "exactly one, and a direct child of the root" rule from it.
   */
  public fun marks(): List<MarkedNode> {
    val out = mutableListOf<MarkedNode>()
    collectMarks(root, shown = true, out)
    return out
  }

  /**
   * [id]'s node and every node under it that the fold would write, in the order the fold visits
   * them: hidden entries and `notCached` subtrees are left out. Empty when [id] is unknown.
   */
  public fun shownSubtree(id: Id): List<FoldNode> {
    val top = nodes[id.value] ?: return emptyList()
    val out = mutableListOf<FoldNode>()
    collectShown(top, out)
    return out
  }

  /** The widget tag of the node [id], or null when the fold has no such node. */
  public fun widgetTagOf(id: Id): WidgetTag? = nodes[id.value]?.widgetTag

  /** The modifier elements the guest last sent for the node [id], or null when the fold has no such node. */
  public fun modifierElementsOf(id: Id): List<ModifierElement>? = nodes[id.value]?.modifier

  private fun collectMarks(node: Node, shown: Boolean, into: MutableList<MarkedNode>) {
    for ((tag, list) in node.children) {
      for ((index, child) in list.withIndex()) {
        val childShown = shown && !entryPolicy.isHidden(node, tag, child, index)
        val marks = marksOf(child)
        val mark = marks?.cachedFrame
        if (mark != null) {
          into += MarkedNode(child.id, child.widgetTag, mark.ready, childShown, rootChild = node === root)
        }
        collectMarks(child, childShown, into)
      }
    }
  }

  private fun collectShown(node: Node, into: MutableList<FoldNode>) {
    into += node
    for ((tag, list) in node.children) {
      val laidOut = laidOutRows.laidOut(node.id, tag)
      for ((index, child) in list.withIndex()) {
        if (laidOut != null && index !in laidOut) continue
        if (entryPolicy.isHidden(node, tag, child, index)) continue
        if (marksOf(child)?.notCached == true) continue
        collectShown(child, into)
      }
    }
  }

  /** The marked subtree as a snapshot, or why nothing may be recorded. */
  public fun fold(): FoldResult {
    if (inconsistent) return FoldResult.Blocked("inconsistent")

    val marked = mutableListOf<Node>()
    collectMarked(root, marked)
    if (marked.isEmpty()) return FoldResult.Blocked("noMark")
    if (marked.size > 1) return FoldResult.Blocked("multipleMarks")
    val top = marked.single()
    if (!root.children.values.any { list -> list.any { it === top } }) {
      return FoldResult.Blocked("notRootChild")
    }
    val marks = marksOf(top)!!
    if (marks.notCached) return FoldResult.Blocked("notCachedRoot")
    val mark = marks.cachedFrame!!
    val content = if (mark.content == "shell") FrameFoldContent.Shell else FrameFoldContent.Whole

    val out = mutableListOf<Change>()
    try {
      Emitter(content, out).emit(top, position = 0)
    } catch (blocked: BlockedException) {
      return FoldResult.Blocked(blocked.reason)
    }
    out += ChildrenChange.Add(Id.Root, ChildrenTag.Root, top.id, 0)
    return FoldResult.Folded(SnapshotChangeList(out), content, mark.maxAgeMillis, mark.ready, mark.paneTitle)
  }

  private fun marksOf(node: Node): FrameMarks? = FrameMarks.read(node.modifier)

  private fun collectMarked(node: Node, into: MutableList<Node>) {
    if (node !== root && marksOf(node)?.cachedFrame != null) into += node
    for ((tag, list) in node.children) {
      for ((index, child) in list.withIndex()) {
        if (entryPolicy.isHidden(node, tag, child, index)) continue
        collectMarked(child, into)
      }
    }
  }

  private class BlockedException(val reason: String) : RuntimeException(reason)

  private inner class Emitter(
    content: FrameFoldContent,
    private val out: MutableList<Change>,
  ) {
    private val shell = content == FrameFoldContent.Shell

    fun emit(node: Node, position: Int) {
      val tag = node.widgetTag.value
      if (tag !in rules.replayableWidgets) throw BlockedException("notReplayable:widget:$tag")
      val cached = marksOf(node)?.cached == true
      out += Create(node.id, node.widgetTag)

      val modifier = modifierElements(node, position, cached)
      if (modifier.isNotEmpty()) out += ModifierChange(node.id, modifier)

      val never = rules.neverCachedWidgetProperties[tag].orEmpty()
      val text = rules.textWidgetProperties[tag].orEmpty()
      val urls = rules.urlWidgetProperties[tag].orEmpty()
      val keys = rules.positionKeyWidgetProperties[tag].orEmpty()
      val known = rules.knownWidgetProperties[tag].orEmpty()
      val textPaths = rules.textPathWidgetProperties[tag].orEmpty()
      for (propertyTag in node.properties.keys.sorted()) {
        // An allowlist: a property the lists were not made for is classified by nothing, so it is
        // neither stored nor skipped (the review of #341, Medium 2).
        if (propertyTag !in known) throw BlockedException("unknownProperty:$tag:$propertyTag")
        if (propertyTag in never) continue
        var value = node.properties.getValue(propertyTag)
        if (propertyTag in keys) {
          value = positionKey(value, position) ?: throw BlockedException("unsupportedKey:widget:$tag:$propertyTag")
        } else if (shell && !cached && propertyTag in urls) {
          // Null, not omitted: a generated widget leaves a left-out required parameter Unset and draws
          // nothing, which would move what is below it at the swap (the review of #341, M1).
          value = JsonNull
        } else if (shell && !cached && propertyTag in text) {
          var stringIndex = 0
          val replace = { string: String ->
            placeholder(string, textShapes.lineLengths(node.id, propertyTag, stringIndex++, string))
          }
          val paths = textPaths[propertyTag]
          if (isNestedTooDeep(value)) throw BlockedException("tooDeep:widget:$tag:$propertyTag")
          value = if (paths == null) replaceStrings(value, replace) else replaceStringsAt(value, paths, replace)
        }
        out += PropertyChange(node.id, node.widgetTag, PropertyTag(propertyTag), value)
      }

      for (childrenTag in node.children.keys.sorted()) {
        // Only what is shown: a lazy list's rows the host did not lay out were never on screen.
        val laidOut = laidOutRows.laidOut(node.id, childrenTag)
        val kept = node.children.getValue(childrenTag).withIndex()
          .filter { (index, _) -> laidOut == null || index in laidOut }
          .filter { (index, child) -> !entryPolicy.isHidden(node, childrenTag, child, index) }
          .map { it.value }
          .filter { marksOf(it)?.notCached != true }
        for ((index, child) in kept.withIndex()) {
          emit(child, index)
          out += ChildrenChange.Add(node.id, ChildrenTag(childrenTag), child.id, index)
        }
      }
    }

    private fun modifierElements(node: Node, position: Int, cached: Boolean): List<ModifierElement> {
      val kept = mutableListOf<ModifierElement>()
      for (element in node.modifier) {
        val tag = element.tag.value
        if (FrameCacheTags.isReserved(tag) || tag == REUSE_MODIFIER_TAG) continue
        if (tag !in rules.replayableModifiers) throw BlockedException("notReplayable:modifier:$tag")
        val value = element.value
        val never = rules.neverCachedModifierProperties[tag].orEmpty()
        val text = rules.textModifierProperties[tag].orEmpty()
        val urls = rules.urlModifierProperties[tag].orEmpty()
        val keys = rules.positionKeyModifierProperties[tag].orEmpty()
        val known = rules.knownModifierProperties[tag].orEmpty()
        val textPaths = rules.textPathModifierProperties[tag].orEmpty()
        if (value !is JsonObject) {
          // The rules name properties of this modifier, but the value has none to look at: it could
          // hold text the lists never get to replace, so nothing is stored.
          // A modifier the lists have no entry for is unknown, like a widget: it blocks too.
          if (tag !in rules.knownModifierProperties ||
            never.isNotEmpty() ||
            text.isNotEmpty() ||
            urls.isNotEmpty() ||
            keys.isNotEmpty() ||
            known.isNotEmpty()
          ) {
            throw BlockedException("nonObjectModifier:$tag")
          }
          kept += element
          continue
        }
        val entries = LinkedHashMap<String, JsonElement>()
        for ((name, v) in value) {
          if (name !in known) throw BlockedException("unknownModifierProperty:$tag:$name")
          if (name in never) continue
          entries[name] = when {
            name in keys -> positionKey(v, position) ?: throw BlockedException("unsupportedKey:modifier:$tag:$name")
            shell && !cached && name in urls -> JsonNull
            shell && !cached && name in text -> {
              if (isNestedTooDeep(v)) throw BlockedException("tooDeep:modifier:$tag:$name")
              val paths = textPaths[name]
              if (paths == null) {
                replaceStrings(v) { string -> placeholder(string, null) }
              } else {
                replaceStringsAt(v, paths) { string -> placeholder(string, null) }
              }
            }
            else -> v
          }
        }
        kept += ModifierElement(ModifierTag(tag), JsonObject(entries))
      }
      return kept
    }
  }

  private class Node(
    override val id: Id,
    override val widgetTag: WidgetTag,
    var attached: Boolean,
  ) : FoldNode {
    /** The node this one is a child of; null for the root and a node no Add has placed. */
    var parent: Node? = null

    /** What this node weighs on a path: its widget's weight and its modifier elements' (the host adapter's rule). */
    var weight: Int = FOLD_NODE_WEIGHT

    /** The weight of the heaviest path from this one down, itself included. */
    var height: Int = FOLD_NODE_WEIGHT
    val properties = mutableMapOf<Int, JsonElement>()
    var modifier: List<ModifierElement> = emptyList()
    val children = mutableMapOf<Int, MutableList<Node>>()

    override fun property(tag: Int): JsonElement? = properties[tag]

    override val modifierElements: List<ModifierElement> get() = modifier

    override val childrenTags: Set<Int> get() = children.filterValues { it.isNotEmpty() }.keys

    override fun children(tag: Int): List<FoldNode> = children[tag].orEmpty()
  }
}

/**
 * A limit of the heaviest path, the root included (a stack that cannot be read: 559), and what one node and one modifier element
 * weigh on it: the host adapter's ([TreeWeights]). Heavier, the adapter refuses the batch and ends the guest's session; the fold
 * marks itself inconsistent.
 */
internal val MAX_FOLD_PATH_WEIGHT: Int = TreeWeights.forStackBytes(null)
internal const val FOLD_NODE_WEIGHT = TreeWeights.WIDGET_WEIGHT
internal const val FOLD_ELEMENT_WEIGHT = TreeWeights.ELEMENT_WEIGHT

/** The host adapter's widget-reuse modifier; a recycling hint, not part of the drawn tree. */
private const val REUSE_MODIFIER_TAG = -4_543_827

private fun replaceStrings(value: JsonElement, replace: (String) -> String): JsonElement = when (value) {
  is JsonPrimitive -> if (value.isString) JsonPrimitive(replace(value.content)) else value
  is JsonArray -> JsonArray(value.map { replaceStrings(it, replace) })
  is JsonObject -> JsonObject(value.mapValues { (_, v) -> replaceStrings(v, replace) })
}

/**
 * [replaceStrings] for the strings at [paths] only (`a.b`, `items.[].label`; `[]` is every element of
 * a list or value of an object), in document order. Every other string stays.
 */
private fun replaceStringsAt(value: JsonElement, paths: Set<String>, replace: (String) -> String): JsonElement =
  if (paths.any { it.startsWith("@") }) {
    replaceInJsonText(value, paths, replace)
  } else {
    replaceStringsAt(value, paths.map { it.split('.') }, replace)
  }

/**
 * A String that holds JSON (`@TextPaths("@scope")` / `("@json:[].l")` on a `String`): parsed, its text
 * replaced, written back as JSON. A value that is not a JSON string of the expected shape, or is nested deeper
 * than [MAX_JSON_TEXT_DEPTH], has every string replaced instead, so nothing the lists meant to hide can stay (an
 * empty string stays empty).
 */
private fun replaceInJsonText(value: JsonElement, paths: Set<String>, replace: (String) -> String): JsonElement {
  val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return replaceStrings(value, replace)
  if (text.isEmpty()) return value
  if (isNestedTooDeep(text)) return replaceStrings(value, replace)
  val parsed = try {
    Json.parseToJsonElement(text)
  } catch (_: SerializationException) {
    return replaceStrings(value, replace)
  }
  var result: JsonElement = parsed
  if ("@scope" in paths) result = replaceScopeText(result, replace)
  val jsonPaths = paths.filter { it.startsWith("@json:") }.map { it.removePrefix("@json:").split('.') }
  if (jsonPaths.isNotEmpty()) result = replaceStringsAt(result, jsonPaths, replace)
  return JsonPrimitive(Json.encodeToString(JsonElement.serializer(), result))
}

/**
 * The most arrays and objects inside each other in a text the fold parses: the walks over it take a call for each. The renderers'
 * bound (`WireDepth.MAX` of keliver-compose-values, which this module does not depend on): what is deeper is not drawn either.
 */
private const val MAX_JSON_TEXT_DEPTH = 100

/**
 * Whether [value] has more than [MAX_JSON_TEXT_DEPTH] arrays and objects inside each other. The decoder let it through (its own
 * limit is 400 levels), but the replacing walks take a call or more for each level: a deeper value blocks the fold before them.
 * An explicit stack, so this check takes none.
 */
private fun isNestedTooDeep(value: JsonElement): Boolean {
  val stack = ArrayDeque<Pair<JsonElement, Int>>()
  stack.addLast(value to 0)
  while (stack.isNotEmpty()) {
    val (at, depth) = stack.removeLast()
    val children = when (at) {
      is JsonArray -> at
      is JsonObject -> at.values
      else -> continue
    }
    if (depth + 1 > MAX_JSON_TEXT_DEPTH) return true
    for (child in children) stack.addLast(child to depth + 1)
  }
  return false
}

/** Whether the JSON [text] has more than [MAX_JSON_TEXT_DEPTH] arrays and objects inside each other; a bracket in a string is none. */
private fun isNestedTooDeep(text: String): Boolean {
  var depth = 0
  var inString = false
  var i = 0
  while (i < text.length) {
    when (text[i]) {
      '"' -> inString = !inString
      '\\' -> if (inString) i++
      '[', '{' -> if (!inString && ++depth > MAX_JSON_TEXT_DEPTH) return true
      ']', '}' -> if (!inString) depth--
    }
    i++
  }
  return false
}

/**
 * The argument names, at any depth of a recorded scope block (the draw scopes', the graphics layer's and the
 * semantics receiver's), whose string is a CODE the host decodes, not text: an `addSvg` path's data, a font's
 * feature settings, a password mask's character. The fold KEEPS these and replaces every other string, so a text
 * argument a newer guest sends (bundles ship ahead of hosts) never reaches a `Shell` frame. A new code argument in
 * the recorder is a failure of `RecordedScopeTextArgsTest` until it is named here (or in its list of text names).
 * The number sentinels `"inf"`, `"-inf"` and `"NaN"` are kept as values ([recordedScopeCodeValues]).
 */
internal val recordedScopeCodeArgs: Set<String> = setOf("pathData", "fontFeatureSettings", "mask")

private val recordedScopeCodeValues = setOf("inf", "-inf", "NaN")

/**
 * The recorder's command for `semantics { progressBarRangeInfo = … }`. A progress fraction is held back from a
 * frame until the owner decides what a determinate progress value is (the open question of `ExtraProgressSemantics`,
 * #448): `Shell` drops the command. `RecordedScopeTextArgsTest` holds the tag to the generated replay's.
 */
internal const val PROGRESS_BAR_RANGE_INFO_COMMAND: Int = 935

/**
 * A recorded scope block: an array of `{"c": tag, "a": {arguments}, "b": {name: [commands]}}`. Every string of every
 * command at any depth is replaced (a string, or an annotated string's `{"call","args"}` wire) except the code
 * arguments; the progress command is dropped.
 */
private fun replaceScopeText(commands: JsonElement, replace: (String) -> String): JsonElement {
  if (commands !is JsonArray) return replaceStrings(commands, replace)
  return JsonArray(
    commands.filterNot { (it as? JsonObject)?.get("c")?.let { c -> (c as? JsonPrimitive)?.content == PROGRESS_BAR_RANGE_INFO_COMMAND.toString() } == true }
      .map { command ->
        if (command !is JsonObject) return@map replaceStrings(command, replace)
        JsonObject(
          command.mapValues { (key, v) ->
            when {
              key == "a" && v is JsonObject -> replaceKeepingCodes(v, replace)
              key == "b" && v is JsonObject -> JsonObject(v.mapValues { (_, block) -> replaceScopeText(block, replace) })
              else -> v
            }
          },
        )
      },
  )
}

private fun replaceKeepingCodes(value: JsonElement, replace: (String) -> String): JsonElement = when (value) {
  is JsonPrimitive ->
    if (value.isString && value.content !in recordedScopeCodeValues) JsonPrimitive(replace(value.content)) else value
  is JsonArray -> JsonArray(value.map { replaceKeepingCodes(it, replace) })
  is JsonObject -> JsonObject(value.mapValues { (name, v) -> if (name in recordedScopeCodeArgs) v else replaceKeepingCodes(v, replace) })
}

private fun replaceStringsAt(value: JsonElement, paths: List<List<String>>, replace: (String) -> String): JsonElement =
  when (value) {
    is JsonPrimitive -> if (value.isString && paths.any { it.isEmpty() }) JsonPrimitive(replace(value.content)) else value
    is JsonArray -> {
      val next = paths.filter { it.firstOrNull() == "[]" }.map { it.drop(1) }
      if (next.isEmpty()) value else JsonArray(value.map { replaceStringsAt(it, next, replace) })
    }
    is JsonObject -> JsonObject(
      value.mapValues { (key, v) ->
        val next = paths.filter { it.firstOrNull() == key || it.firstOrNull() == "[]" }.map { it.drop(1) }
        if (next.isEmpty()) v else replaceStringsAt(v, next, replace)
      },
    )
  }

/** The key as its position, in the kind it had (an integer or a string); null for any other kind. */
private fun positionKey(value: JsonElement, position: Int): JsonElement? = when {
  value is JsonNull -> value
  value is JsonPrimitive && value.isString -> JsonPrimitive(position.toString())
  value is JsonPrimitive && value.content.toLongOrNull() != null -> JsonPrimitive(position)
  else -> null // A Double, a boolean, an object or an array: stringifying it would not decode.
}

/**
 * A placeholder with the same lines as [text] (or [lineLengths]' count): each line is groups of four
 * figure spaces joined by spaces, with at most that line's own characters. Empty lines stay empty,
 * so the line count survives and nothing else of the text does.
 */
@OptIn(KeliverFrameWidgetApi::class)
private fun placeholder(text: String, lineLengths: List<Int>?): String {
  val lengths = lineLengths ?: text.split('\n').map { it.length }
  return lengths.joinToString("\n") { PlaceholderText.line(it) }
}
