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

package dev.keliver.protocol.host

import assertk.Assert
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.isNotSameInstanceAs
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import assertk.assertions.message
import dev.keliver.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange.Add
import dev.keliver.protocol.ChildrenChange.Remove
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.widget.MutableListChildren
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json

/**
 * A guest's `Add` that would make the widget tree a cycle, or an `Add` or modifier change that would make a path heavier than
 * [MAX_PATH_WEIGHT] (its nodes and their modifier elements), is refused as the adapter's other refusals are (an ordinary exception,
 * which ends that guest's session), before any recursion over the tree, or over a modifier chain, can overflow the stack.
 */
class TreeShapeRefusalTest {
  private val host = newHost()

  private fun newHost(container: MutableListChildren<String> = MutableListChildren()) = HostProtocolAdapter(
    guestVersion = RedwoodVersion("0.5.0"),
    container = container,
    protocol = BoxProtocol,
    widgetSystem = object : WidgetSystem<String> {
      override fun apply(value: String, element: Modifier.UnscopedElement) = Unit
    },
    eventSink = UiEventSink { },
    leakDetector = LeakDetector.none(),
  )

  private fun create(id: Int) = UiCreate(Id(id), WidgetTag(1))

  private fun add(parent: Int, child: Int) = UiChildrenChange(Add(Id(parent), ChildrenTag(1), Id(child), 0))

  private fun addToRoot(child: Int) = UiChildrenChange(Add(Id.Root, ChildrenTag.Root, Id(child), 0))

  @Test fun aNodeAddedToItsOwnChildrenIsRefused() {
    host.sendChanges(listOf(create(1), addToRoot(1)))
    assertFailure { host.sendChanges(listOf(add(1, 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("already a child")
  }

  @Test fun aDetachedNodeAddedToItselfIsRefused() {
    host.sendChanges(listOf(create(1)))
    assertFailure { host.sendChanges(listOf(add(1, 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("its own descendant")
  }

  @Test fun anAncestorAddedUnderItsDescendantIsRefused() {
    host.sendChanges(listOf(create(1), create(2), create(3), add(1, 2), add(2, 3)))
    assertFailure { host.sendChanges(listOf(add(3, 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("its own descendant")
  }

  @Test fun theRootAddedAsAChildIsRefused() {
    host.sendChanges(listOf(create(1), addToRoot(1)))
    assertFailure { host.sendChanges(listOf(UiChildrenChange(Add(Id(1), ChildrenTag(1), Id.Root, 0)))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("the root")
  }

  @Test fun aNodeInTwoParentsIsRefused() {
    host.sendChanges(listOf(create(1), create(2), create(3), addToRoot(1), addToRoot(2), add(1, 3)))
    assertFailure { host.sendChanges(listOf(add(2, 3))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("already a child")
  }

  @Test fun aNodeMovedToAnotherParentIsAccepted() {
    // A move between parents is a Remove that keeps the node (detach) and an Add.
    host.sendChanges(listOf(create(1), create(2), create(3), addToRoot(1), addToRoot(2), add(1, 3)))
    host.sendChanges(listOf(UiChildrenChange(Remove(Id(1), ChildrenTag(1), 0, detach = true)), add(2, 3)))
  }

  @Test fun aTreeTooDeepBuiltTopDownIsRefused() {
    val changes = mutableListOf<UiChange>(create(1), addToRoot(1))
    for (id in 2..5_000) {
      changes += create(id)
      changes += add(id - 1, id)
    }
    assertFailure { host.sendChanges(changes) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    host.close()
  }

  @Test fun aTreeTooDeepBuiltBottomUpIsRefused() {
    val changes = mutableListOf<UiChange>(create(5_000))
    for (id in 4_999 downTo 1) {
      changes += create(id)
      changes += add(id, id + 1)
    }
    changes += addToRoot(1)
    assertFailure { host.sendChanges(changes) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    host.close()
  }

  @Test fun aTooDeepChainUnderAReuseRootIsRefusedQuicklyWithAFilledPool() {
    // A removed widget with the reuse modifier fills the pool, so the next batch goes through the reuse pass.
    host.sendChanges(listOf(create(1), UiModifierChange(Id(1), reuse = true, Modifier), addToRoot(1)))
    host.sendChanges(listOf(UiChildrenChange(Remove(Id.Root, ChildrenTag.Root, 0, detach = false))))

    // A reuse root over a chain listed bottom-up: one round per level, each over the whole batch, and a recursive hash.
    val deepest = 20_000
    val changes = mutableListOf<UiChange>(create(100), UiModifierChange(Id(100), reuse = true, Modifier))
    changes += create(100 + deepest)
    for (id in 100 + deepest - 1 downTo 101) {
      changes += create(id)
      changes += add(id, id + 1)
    }
    changes += add(100, 101)
    changes += addToRoot(100)

    // The same batch on a host with an empty pool skips the reuse pass and is refused by the Add's own check: the pass may cost a
    // few times that, not the 20,000 rounds over 40,000 changes it took before.
    val baselineHost = newHost()
    val baselineMark = TimeSource.Monotonic.markNow()
    assertFailure { baselineHost.sendChanges(changes) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    val baseline = baselineMark.elapsedNow()
    baselineHost.close()

    val mark = TimeSource.Monotonic.markNow()
    assertFailure { host.sendChanges(changes) }
      .isInstanceOf<IllegalArgumentException>().message().containing("deeper than $MAX_TREE_DEPTH")
    assertThat(mark.elapsedNow()).isLessThan(baseline * 5 + 1.seconds)
    host.close()
  }

  @Test fun aSubtreeShapedLikeAPooledOneStillTakesIt() {
    val container = MutableListChildren<String>()
    val host = newHost(container)
    host.sendChanges(
      listOf(create(1), UiModifierChange(Id(1), reuse = true, Modifier), create(2), add(1, 2), create(3), add(2, 3), addToRoot(1)),
    )
    val pooled = container.widgets.single()
    host.sendChanges(listOf(UiChildrenChange(Remove(Id.Root, ChildrenTag.Root, 0, detach = false))))

    // The same shape, its Adds listed bottom-up: the reuse pass collects it whole and takes the pooled widgets.
    host.sendChanges(
      listOf(create(10), UiModifierChange(Id(10), reuse = true, Modifier), create(11), create(12), add(11, 12), add(10, 11), addToRoot(10)),
    )
    assertThat(container.widgets.single()).isSameInstanceAs(pooled)
    host.close()
  }

  @Test fun theRootRefusesWhatItCannotTakeAsTheOtherNodesDo() {
    // A property, a modifier, or a children tag the root does not have: each an IllegalArgumentException (an Exception, which the
    // session's handler takes), not an AssertionError.
    assertFailure { host.sendChanges(listOf(UiPropertyChange(Id.Root, PropertyTag(1), "x"))) }.isInstanceOf<IllegalArgumentException>()
    assertFailure { host.sendChanges(listOf(UiModifierChange(Id.Root, reuse = false, Modifier))) }.isInstanceOf<IllegalArgumentException>()
    host.sendChanges(listOf(create(1)))
    assertFailure { host.sendChanges(listOf(UiChildrenChange(Add(Id.Root, ChildrenTag(5), Id(1), 0)))) }
      .isInstanceOf<IllegalArgumentException>()
  }

  @Test fun aChildAddedTwiceInOneBatchMakesItsReuseRootsIneligible() {
    // Both orders of the two reuse roots: which one the walk visits first depends on a map's order.
    for ((first, second) in listOf(10 to 20, 20 to 10)) {
      val container = MutableListChildren<String>()
      val host = newHost(container)
      host.sendChanges(
        listOf(create(1), UiModifierChange(Id(1), reuse = true, Modifier), create(2), add(1, 2), addToRoot(1)),
      )
      val pooled = container.widgets.single()
      host.sendChanges(listOf(UiChildrenChange(Remove(Id.Root, ChildrenTag.Root, 0, detach = false))))

      // Widget 12 is added under the first root, detached and added under the second, which then has the pooled shape. Run as
      // sent, the batch is valid; had the walk credited 12 to the second root and the pool taken it, the first Add would be
      // refused as adding a widget that already has a parent.
      host.sendChanges(
        listOf(
          create(first),
          UiModifierChange(Id(first), reuse = true, Modifier),
          create(second),
          UiModifierChange(Id(second), reuse = true, Modifier),
          create(12),
          add(first, 12),
          UiChildrenChange(Remove(Id(first), ChildrenTag(1), 0, detach = true)),
          add(second, 12),
          addToRoot(second),
        ),
      )
      assertThat(container.widgets.single()).isNotSameInstanceAs(pooled)
      host.close()
    }
  }

  @Test fun aTreeAtTheLimitIsAcceptedAndARemovalMakesRoomAgain() {
    // Widgets without modifiers each weigh NODE_WEIGHT, and the root is one of them: widgets 1 to MAX_TREE_DEPTH - 1 under it.
    val deepest = MAX_TREE_DEPTH - 1
    val changes = mutableListOf<UiChange>(create(1), addToRoot(1))
    for (id in 2..deepest) {
      changes += create(id)
      changes += add(id - 1, id)
    }
    host.sendChanges(changes)
    host.sendChanges(listOf(create(10_000)))
    assertFailure { host.sendChanges(listOf(add(deepest, 10_000))) }.isInstanceOf<IllegalArgumentException>()
    // Removing the deepest widget lowers every height on its path, and a new subtree of two fits in its place.
    host.sendChanges(listOf(UiChildrenChange(Remove(Id(deepest - 1), ChildrenTag(1), 0, detach = false))))
    host.sendChanges(listOf(create(10_001), add(10_000, 10_001)))
    assertFailure { host.sendChanges(listOf(add(deepest - 1, 10_000))) }.isInstanceOf<IllegalArgumentException>()
    host.sendChanges(listOf(UiChildrenChange(Remove(Id(10_000), ChildrenTag(1), 0, detach = false))))
    host.sendChanges(listOf(add(deepest - 1, 10_000)))
  }

  private var applied = 0

  private val countingHost = HostProtocolAdapter(
    guestVersion = RedwoodVersion("0.5.0"),
    container = MutableListChildren(),
    protocol = BoxProtocol,
    widgetSystem = object : WidgetSystem<String> {
      override fun apply(value: String, element: Modifier.UnscopedElement) {
        applied++
      }
    },
    eventSink = UiEventSink { },
    leakDetector = LeakDetector.none(),
  )

  private fun modifiers(id: Int, count: Int): UiChange {
    var modifier: Modifier = Modifier
    repeat(count) { modifier = modifier then Padding }
    return UiModifierChange(Id(id), reuse = false, modifier)
  }

  @Test fun oneModifierChangeWithVeryManyElementsIsRefusedBeforeAnyReachesTheWidget() {
    countingHost.sendChanges(listOf(create(1), addToRoot(1), create(2)))
    // On a widget in the tree, and on one in no tree yet: the element count alone is too heavy.
    for (id in listOf(1, 2)) {
      assertFailure { countingHost.sendChanges(listOf(modifiers(id, 100_000))) }
        .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    }
    assertThat(applied).isEqualTo(0)
    countingHost.sendChanges(listOf(modifiers(1, 3)))
    assertThat(applied).isEqualTo(3)
    countingHost.close()
  }

  @Test fun modifiersAddUpAlongAPathSentBeforeTheAdds() {
    // Each widget is light alone; their sum down one path is not. Sent as a guest sends a new subtree: Create, modifier, Add.
    val perNode = 50
    val changes = mutableListOf<UiChange>()
    var parent = 0
    for (id in 1..MAX_PATH_WEIGHT / (NODE_WEIGHT + perNode * ELEMENT_WEIGHT) + 1) {
      changes += create(id)
      changes += modifiers(id, perNode)
      changes += if (parent == 0) addToRoot(id) else add(parent, id)
      parent = id
    }
    assertFailure { host.sendChanges(changes) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    host.close()
  }

  @Test fun modifiersAddUpAlongAPathSentAfterTheAdds() {
    val nodes = 4
    val changes = mutableListOf<UiChange>(create(1), addToRoot(1))
    for (id in 2..nodes) {
      changes += create(id)
      changes += add(id - 1, id)
    }
    host.sendChanges(changes)
    // What is left for modifiers on this path, in elements: the limit, less the root and the nodes (less than one element left).
    val room = (MAX_PATH_WEIGHT - (nodes + 1) * NODE_WEIGHT) / ELEMENT_WEIGHT
    host.sendChanges(listOf(modifiers(nodes, room / 2), modifiers(1, room - room / 2)))
    // A middle node's modifier counts with the heaviest path below it, and the top's with what is above it.
    assertFailure { host.sendChanges(listOf(modifiers(2, 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    // A lighter modifier makes room below it: the deepest node gives up a node's weight in elements, and a new leaf takes it.
    val node = (NODE_WEIGHT + ELEMENT_WEIGHT - 1) / ELEMENT_WEIGHT
    host.sendChanges(listOf(modifiers(nodes, room / 2 - node), create(100), add(nodes, 100)))
    host.sendChanges(listOf(create(101)))
    assertFailure { host.sendChanges(listOf(add(100, 101))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    // And above it: the top gives up as much, and the next leaf fits.
    host.sendChanges(listOf(modifiers(1, room - room / 2 - node), add(100, 101)))
    host.close()
  }

  @Test fun aHeavierModifierOnASubtreeIsCountedWhenTheSubtreeIsAdded() {
    // The subtree is built detached; its weight goes with it into the tree.
    host.sendChanges(listOf(create(1), addToRoot(1), create(2), create(3), add(2, 3)))
    host.sendChanges(listOf(modifiers(3, (MAX_PATH_WEIGHT - 3 * NODE_WEIGHT) / ELEMENT_WEIGHT)))
    assertFailure { host.sendChanges(listOf(add(1, 2))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    host.sendChanges(listOf(addToRoot(2)))
    host.close()
  }

  @Test fun aStaleHeightIsMadeExactBeforeItRefuses() {
    // Root, A, B. B's elements fill the path to the limit, then B has none; B's lighter modifier leaves A's height an upper bound
    // (past the limit with one more element).
    host.sendChanges(listOf(create(1), addToRoot(1), create(2), add(1, 2)))
    host.sendChanges(listOf(modifiers(2, (MAX_PATH_WEIGHT - 3 * NODE_WEIGHT) / ELEMENT_WEIGHT)))
    host.sendChanges(listOf(modifiers(2, 0)))
    // A's one element: the path weighs 3 widgets and 1 element, far under the limit, and is accepted.
    host.sendChanges(listOf(modifiers(1, 1)))
    // And the same for an Add over a subtree whose stored height is stale.
    host.sendChanges(listOf(create(3), create(4), add(3, 4), modifiers(4, (MAX_PATH_WEIGHT - 4 * NODE_WEIGHT) / ELEMENT_WEIGHT)))
    host.sendChanges(listOf(modifiers(4, 0)))
    host.sendChanges(listOf(add(2, 3)))
    // What is really too heavy is still refused, with its weight, the limit and the setting.
    assertFailure { host.sendChanges(listOf(modifiers(4, MAX_PATH_WEIGHT / ELEMENT_WEIGHT + 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT alone (set by")
    // Root, A (one element), B, C and D: one element past the limit's room.
    val onePast = (MAX_PATH_WEIGHT - 5 * NODE_WEIGHT - ELEMENT_WEIGHT) / ELEMENT_WEIGHT + 1
    val weight = 5 * NODE_WEIGHT + (1 + onePast) * ELEMENT_WEIGHT
    assertThat(weight > MAX_PATH_WEIGHT && weight - ELEMENT_WEIGHT <= MAX_PATH_WEIGHT).isTrue()
    assertFailure { host.sendChanges(listOf(modifiers(4, onePast))) }
      .isInstanceOf<IllegalArgumentException>().message()
      .containing("would weigh $weight, past this host's limit of $MAX_PATH_WEIGHT (set by")
    host.close()
  }

  @Test fun manyRemovesUnderOneParentReadItsChildrenOnce() {
    // The steps are counted, not timed, so a ninth of what the caps let one session hold (11 parents of 9,000 children) will do:
    // all of it takes a browser on a busy CI Mac longer than a test may (15 s).
    val parents = 11
    val perParent = 1_000
    val build = mutableListOf<UiChange>(create(1), addToRoot(1))
    var id = 100
    for (p in 0 until parents) {
      val parent = 2 + p
      build += create(parent)
      build += add(1, parent)
      repeat(perParent) {
        build += create(id)
        build += add(parent, id)
        id++
      }
    }
    host.sendChanges(build)
    val before = host.heightSteps
    // One batch removes every child, one at a time: each parent is lowered once, at the batch's end. Lowered at each Remove, as
    // before, these 11,000 removes would read about 5.5 million children.
    val batch = mutableListOf<UiChange>()
    for (p in 0 until parents) {
      repeat(perParent) { batch += UiChildrenChange(Remove(Id(2 + p), ChildrenTag(1), 0, detach = false)) }
      // And a count of zero (only an old guest's count differs from one; the class has no constructor for it): nothing to lower.
      batch += UiChildrenChange(
        Json.decodeFromString(Change.serializer(), """{"type":"remove","id":${2 + p},"tag":1,"index":0,"count":0}""") as Remove,
      )
    }
    host.sendChanges(batch)
    // Each emptied parent has no child to read; its parent (widget 1) has `parents` children, read once per lowered parent.
    assertThat(host.heightSteps - before).isLessThan(parents.toLong() * (parents + 2))
    host.close()
  }

  @Test fun moreWidgetsOrChildrenThanTheCapsAreRefused() {
    val wide = mutableListOf<UiChange>(create(1), addToRoot(1))
    for (child in 2..TreeWeights.MAX_CHILDREN + 1) {
      wide += create(child)
      wide += add(1, child)
    }
    host.sendChanges(wide)
    host.sendChanges(listOf(create(TreeWeights.MAX_CHILDREN + 2)))
    assertFailure { host.sendChanges(listOf(add(1, TreeWeights.MAX_CHILDREN + 2))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("more than ${TreeWeights.MAX_CHILDREN} children")

    val many = newHost()
    val creates = (1..TreeWeights.MAX_NODES).map { create(it) }
    many.sendChanges(creates)
    assertFailure { many.sendChanges(listOf(create(TreeWeights.MAX_NODES + 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("more than ${TreeWeights.MAX_NODES} widgets")
    many.close()
    host.close()
  }

  /** Wire changes through [UiChange.fromProtocol], as a guest's batch reaches the adapter: the elements are weighed by their tags. */
  private fun HostProtocolAdapter<String>.sendWire(changes: List<Change>) =
    sendChanges(changes.map { UiChange.fromProtocol(LayeredBoxProtocol, it)!! })

  private fun layeredHost() = HostProtocolAdapter(
    guestVersion = RedwoodVersion("0.5.0"),
    container = MutableListChildren(),
    protocol = LayeredBoxProtocol,
    widgetSystem = object : WidgetSystem<String> {
      override fun apply(value: String, element: Modifier.UnscopedElement) = Unit
    },
    eventSink = UiEventSink { },
    leakDetector = LeakDetector.none(),
  )

  private fun wireCreate(id: Int, tag: Int) = dev.keliver.protocol.Create(Id(id), WidgetTag(tag))

  private fun wireAdd(parent: Int, child: Int) = if (parent == 0) Add(Id.Root, ChildrenTag.Root, Id(child), 0) else Add(Id(parent), ChildrenTag(1), Id(child), 0)

  private fun wireModifiers(id: Int, tag: Int, count: Int) =
    dev.keliver.protocol.ModifierChange(Id(id), List(count) { ModifierElement(dev.keliver.protocol.ModifierTag(tag), kotlinx.serialization.json.JsonNull) })

  @Test fun aWidgetThatNestsTwoLayersWeighsTwoLayers() {
    // Tag 2 nests two drawing layers: 22 units each, so a chain of them holds MAX_PATH_WEIGHT / 22 less the root's share.
    assertThat(TreeWeights.widgetWeight(2)).isEqualTo(2 * TreeWeights.LAYER_WEIGHT)
    val fits = (MAX_PATH_WEIGHT - NODE_WEIGHT) / TreeWeights.widgetWeight(2)
    val changes = mutableListOf<Change>()
    for (id in 1..fits) {
      changes += wireCreate(id, LAYERED_BOX)
      changes += wireAdd(id - 1, id)
    }
    val host = layeredHost()
    host.sendWire(changes)
    host.sendWire(listOf(wireCreate(fits + 1, LAYERED_BOX)))
    assertFailure { host.sendWire(listOf(wireAdd(fits, fits + 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    // A plain widget still fits where the layered one did not, when the room left is at least a plain widget's.
    if (MAX_PATH_WEIGHT - NODE_WEIGHT - fits * TreeWeights.widgetWeight(2) >= NODE_WEIGHT) {
      host.sendWire(listOf(wireCreate(fits + 2, 1), wireAdd(fits, fits + 2)))
    }
    host.close()
  }

  @Test fun aLayerElementWeighsALayerAndAPlainOneThree() {
    // Root and one plain widget; tag-7 elements (one layer each, 11) take the rest; a plain element (tag 8, 3) then fits only
    // where at least 3 units are left.
    val room = MAX_PATH_WEIGHT - 2 * NODE_WEIGHT
    val layers = room / TreeWeights.LAYER_WEIGHT
    val host = layeredHost()
    host.sendWire(listOf(wireCreate(1, 1), wireAdd(0, 1), wireModifiers(1, LAYER_ELEMENT, layers)))
    assertFailure { host.sendWire(listOf(wireModifiers(1, LAYER_ELEMENT, layers + 1))) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    // An element the protocol does not know weighs as a plain one, as the fold weighs it.
    val plainLeft = (room - layers * TreeWeights.LAYER_WEIGHT) / ELEMENT_WEIGHT
    val mixed = wireModifiers(1, LAYER_ELEMENT, layers).let { m ->
      dev.keliver.protocol.ModifierChange(m.id, m.elements + List(plainLeft) { ModifierElement(dev.keliver.protocol.ModifierTag(UNKNOWN_ELEMENT), kotlinx.serialization.json.JsonNull) })
    }
    host.sendWire(listOf(mixed))
    val tooMany = dev.keliver.protocol.ModifierChange(mixed.id, mixed.elements + ModifierElement(dev.keliver.protocol.ModifierTag(UNKNOWN_ELEMENT), kotlinx.serialization.json.JsonNull))
    assertFailure { host.sendWire(listOf(tooMany)) }
      .isInstanceOf<IllegalArgumentException>().message().containing("limit of $MAX_PATH_WEIGHT")
    host.close()
  }

  private fun Assert<String?>.containing(text: String) = transform { it!! }.contains(text)
}

private object Padding : Modifier.UnscopedElement

private const val LAYERED_BOX = 2
private const val LAYER_ELEMENT = 7
private const val UNKNOWN_ELEMENT = 8

/** [BoxProtocol] with a second box, tag 2, that nests two drawing layers, and a modifier, tag 7, that makes one. */
private object LayeredBoxProtocol : GeneratedHostProtocol {
  override val mismatchHandler: ProtocolMismatchHandler = ProtocolMismatchHandler.Throwing
  override val json: Json = Json.Default

  override fun widget(tag: WidgetTag): WidgetHostProtocol? = if (tag.value == 1 || tag.value == LAYERED_BOX) BoxWidgetProtocol else null

  override fun createModifier(element: ModifierElement): Modifier = Modifier

  override fun widgetLayers(tag: WidgetTag): Int = if (tag.value == LAYERED_BOX) 2 else 0

  override fun modifierLayers(tag: dev.keliver.protocol.ModifierTag): Int = if (tag.value == LAYER_ELEMENT) 1 else 0
}

/** One widget, tag 1: a box whose children are tag 1. */
private object BoxProtocol : GeneratedHostProtocol {
  override val mismatchHandler: ProtocolMismatchHandler = ProtocolMismatchHandler.Throwing
  override val json: Json = Json.Default

  override fun widget(tag: WidgetTag): WidgetHostProtocol? = if (tag.value == 1) BoxWidgetProtocol else null

  override fun createModifier(element: ModifierElement): Modifier = Modifier
}

private object BoxWidgetProtocol : WidgetHostProtocol {
  override fun <W : Any> createNode(id: Id, widgetSystem: WidgetSystem<W>): ProtocolNode<W> {
    @Suppress("UNCHECKED_CAST")
    return BoxNode(id) as ProtocolNode<W>
  }

  override fun propertyDeserializer(tag: PropertyTag): DeserializationStrategy<Any?>? = null

  override val childrenTags: IntArray = intArrayOf(1)
}

private class BoxNode(id: Id) :
  ProtocolNode<String>(id),
  Widget<String> {
  private val children = ProtocolChildren(MutableListChildren<String>())
  override val widgetTag get() = WidgetTag(1)
  override val widgetName get() = "Box"
  override val widget: Widget<String> get() = this
  override val value: String get() = "box"
  override var modifier: Modifier = Modifier
  override fun apply(change: UiPropertyChange, eventSink: UiEventSink) = Unit
  override fun children(tag: ChildrenTag): ProtocolChildren<String>? = if (tag.value == 1) children else null
  override fun visitIds(visitor: IdVisitor) {
    visitor.visit(id)
    children.visitIds(visitor)
  }
  override fun detach() = children.detach()
}
