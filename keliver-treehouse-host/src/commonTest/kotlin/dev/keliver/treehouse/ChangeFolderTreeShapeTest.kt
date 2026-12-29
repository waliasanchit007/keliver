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
@file:OptIn(KeliverFrameFoldApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.host.TreeWeights
import kotlin.test.Test
import kotlinx.serialization.json.JsonNull

/**
 * The fold sees a batch before the host's adapter does (the frame tap), and walks its own tree recursively. A faulty guest's
 * cycle or very deep tree makes it inconsistent instead (it then blocks, as for any batch it cannot follow), and a removal
 * never recurses.
 */
class ChangeFolderTreeShapeTest {
  private val folder = testFolder(TestSchema.rules, HiddenEntryPolicy.NothingHidden)

  @Test fun aVeryDeepChainIsNotFollowedAndItsRemovalDoesNotRecurse() {
    val deepest = 100_000
    val changes = mutableListOf<Change>(create(deepest, TestSchema.BOX))
    for (id in deepest - 1 downTo 1) {
      changes += create(id, TestSchema.BOX)
      changes += add(id, 1, id + 1, 0)
    }
    changes += addRoot(1)
    changes += ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false)
    folder.apply(changes)
    assertThat(folder.isInconsistent).isTrue()
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("inconsistent")
    folder.marks()
  }

  @Test fun aNodeAddedUnderItsOwnChildIsACycleAndNotFollowed() {
    folder.apply(listOf(create(1, TestSchema.BOX), create(2, TestSchema.BOX), add(1, 1, 2, 0), add(2, 1, 1, 0), addRoot(2)))
    assertThat(folder.isInconsistent).isTrue()
    folder.marks()
  }

  @Test fun removingATreeAtTheLimitForgetsEveryNodeOfIt() {
    // A chain as deep as the fold follows, each link with a leaf beside it, all forgotten by one removal.
    val deepest = MAX_FOLD_PATH_WEIGHT / FOLD_NODE_WEIGHT - 1
    val leaf = 100_000
    val changes = mutableListOf<Change>(create(1, TestSchema.BOX), addRoot(1))
    for (id in 2..deepest) {
      changes += create(id, TestSchema.BOX)
      changes += add(id - 1, 1, id, 0)
      changes += create(leaf + id, TestSchema.BOX)
      changes += add(id - 1, 1, leaf + id, 1)
    }
    folder.apply(changes)
    folder.apply(listOf(ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false)))
    assertThat(folder.isInconsistent).isFalse()
    // Each id is free again: a Create of an id the fold still knows would make it inconsistent.
    val again = mutableListOf<Change>()
    for (id in 1..deepest) again += create(id, TestSchema.BOX)
    for (id in 2..deepest) again += create(leaf + id, TestSchema.BOX)
    folder.apply(again)
    assertThat(folder.isInconsistent).isFalse()
  }

  @Test fun aTreeAtTheLimitIsFollowedAndARemovalMakesRoomAgain() {
    // Widgets without modifiers, the root one of them.
    val deepest = MAX_FOLD_PATH_WEIGHT / FOLD_NODE_WEIGHT - 1
    val changes = mutableListOf<Change>(create(1, TestSchema.BOX), addRoot(1))
    for (id in 2..deepest) {
      changes += create(id, TestSchema.BOX)
      changes += add(id - 1, 1, id, 0)
    }
    folder.apply(changes)
    assertThat(folder.isInconsistent).isFalse()
    folder.apply(listOf(ChildrenChange.Remove(Id(deepest - 1), ChildrenTag(1), 0, detach = false)))
    folder.apply(listOf(create(10_000, TestSchema.BOX), add(deepest - 1, 1, 10_000, 0)))
    assertThat(folder.isInconsistent).isFalse()
    folder.apply(listOf(create(10_001, TestSchema.BOX), add(10_000, 1, 10_001, 0)))
    assertThat(folder.isInconsistent).isTrue()
  }

  private fun modifiers(id: Int, count: Int) = ModifierChange(Id(id), List(count) { ModifierElement(ModifierTag(1), JsonNull) })

  @Test fun oneModifierChangeWithVeryManyElementsIsNotFollowed() {
    folder.apply(listOf(create(1, TestSchema.BOX), addRoot(1), modifiers(1, 100_000)))
    assertThat(folder.isInconsistent).isTrue()
  }

  @Test fun modifiersAddUpAlongAPathAsTheAdaptersRuleCountsThem() {
    // The adapter's limit, to the element: the root and one widget, whose modifiers take the rest; then one more is too many.
    folder.apply(listOf(create(1, TestSchema.BOX), addRoot(1), modifiers(1, (MAX_FOLD_PATH_WEIGHT - 2 * FOLD_NODE_WEIGHT) / FOLD_ELEMENT_WEIGHT)))
    assertThat(folder.isInconsistent).isFalse()
    folder.apply(listOf(create(2, TestSchema.BOX)))
    assertThat(folder.isInconsistent).isFalse()
    folder.apply(listOf(add(1, 1, 2, 0)))
    assertThat(folder.isInconsistent).isTrue()
  }

  @Test fun layersWeighAsTheAdapterWeighsThem() {
    // TEXT nests two drawing layers (22 units), modifier 7 makes one (11), as a schema's @DrawingLayers says; BOX stays 14.
    val layered = testFolder(
      FrameFoldRules(
        replayableWidgets = TestSchema.rules.replayableWidgets,
        replayableModifiers = TestSchema.rules.replayableModifiers,
        widgetLayers = mapOf(TestSchema.TEXT to 2),
        modifierLayers = mapOf(7 to 1),
      ),
    )
    val perNode = TreeWeights.widgetWeight(2)
    assertThat(perNode).isEqualTo(2 * TreeWeights.LAYER_WEIGHT)
    val fits = (MAX_FOLD_PATH_WEIGHT - FOLD_NODE_WEIGHT) / perNode
    val changes = mutableListOf<Change>(create(1, TestSchema.TEXT), addRoot(1))
    for (id in 2..fits) {
      changes += create(id, TestSchema.TEXT)
      changes += add(id - 1, 1, id, 0)
    }
    layered.apply(changes)
    assertThat(layered.isInconsistent).isFalse()
    layered.apply(listOf(create(fits + 1, TestSchema.TEXT), add(fits, 1, fits + 1, 0)))
    assertThat(layered.isInconsistent).isTrue()

    // Elements: the root and one plain widget, layer elements take the rest; one more is too many.
    val elements = testFolder(FrameFoldRules(replayableWidgets = emptySet(), replayableModifiers = emptySet(), modifierLayers = mapOf(7 to 1)))
    val room = (MAX_FOLD_PATH_WEIGHT - 2 * FOLD_NODE_WEIGHT) / TreeWeights.LAYER_WEIGHT
    fun layerElements(count: Int) = ModifierChange(Id(1), List(count) { ModifierElement(ModifierTag(7), JsonNull) })
    elements.apply(listOf(create(1, TestSchema.BOX), addRoot(1), layerElements(room)))
    assertThat(elements.isInconsistent).isFalse()
    elements.apply(listOf(layerElements(room + 1)))
    assertThat(elements.isInconsistent).isTrue()
  }

  @Test fun aModifierOnTopOfAHeavyPathIsCountedWithIt() {
    val nodes = 4
    val changes = mutableListOf<Change>(create(1, TestSchema.BOX), addRoot(1))
    for (id in 2..nodes) {
      changes += create(id, TestSchema.BOX)
      changes += add(id - 1, 1, id, 0)
    }
    changes += modifiers(nodes, (MAX_FOLD_PATH_WEIGHT - (nodes + 1) * FOLD_NODE_WEIGHT) / FOLD_ELEMENT_WEIGHT)
    folder.apply(changes)
    assertThat(folder.isInconsistent).isFalse()
    folder.apply(listOf(modifiers(2, 1)))
    assertThat(folder.isInconsistent).isTrue()
  }
}
