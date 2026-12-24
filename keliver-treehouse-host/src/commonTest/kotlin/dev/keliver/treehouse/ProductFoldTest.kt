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
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dev.keliver.protocol.Change
import dev.keliver.protocol.PropertyChange
import kotlin.test.Test
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * The generated lists of the product groups (the root's union) through the fold itself (review of A1f, L4): an
 * image's model, a lazy item's keys (also after a middle row is dropped), with no hand-written list.
 */
class ProductFoldTest {
  private val rules = productRecordingRules()
  private val fold = rules.foldRules()

  private val image = rules.urlWidgetProperties.keys.first()
  private val lazyItem = rules.positionKeyWidgetProperties.keys.first()
  private val container = rules.replayableWidgets.first {
    it !in rules.atOriginWidgets && it !in rules.urlWidgetProperties && it !in rules.positionKeyWidgetProperties
  }

  private fun root(vararg more: Change): List<Change> = listOf(
    create(1, container),
    modifier(1, cachedFrameElement("shell")),
    addRoot(1),
  ) + more

  private fun foldedChanges(batch: List<Change>, policy: HiddenEntryPolicy = HiddenEntryPolicy.NothingHidden): List<Change> {
    val folder = ChangeFolder(fold, policy, TextLineShapes.OwnLines)
    folder.apply(batch)
    val result = folder.fold()
    assertThat(result).isInstanceOf<FoldResult.Folded>()
    return (result as FoldResult.Folded).snapshot.changes
  }

  @Test fun anImagesModelIsNullInShell() {
    val url = "https://secret.example/avatar-42.png"
    val changes = foldedChanges(
      root(
        create(2, image),
        prop(2, image, rules.urlWidgetProperties.getValue(image).first(), str(url)),
        add(1, 1, 2, 0),
      ),
    )
    val property = changes.filterIsInstance<PropertyChange>().single { it.id.value == 2 }
    assertThat(property.value).isEqualTo(JsonNull)
    assertThat(changes.toString()).doesNotContain(url)
  }

  private fun lazyRows(vararg keys: String): List<Change> = buildList {
    keys.forEachIndexed { index, key ->
      val id = 10 + index
      add(create(id, lazyItem))
      add(prop(id, lazyItem, rules.positionKeyWidgetProperties.getValue(lazyItem).first(), str(key)))
      add(add(1, 1, id, index))
    }
  }

  private fun keysOf(changes: List<Change>) = changes.filterIsInstance<PropertyChange>()
    .filter { it.id.value >= 10 }
    .sortedBy { it.id.value }
    .map { it.value }

  @Test fun aLazyItemsKeyIsItsPosition() {
    val changes = foldedChanges(root(*lazyRows("row-a", "row-b", "row-c").toTypedArray()))
    assertThat(keysOf(changes)).isEqualTo(listOf(JsonPrimitive("0"), JsonPrimitive("1"), JsonPrimitive("2")))
  }

  @Test fun keysAfterADroppedMiddleRowHaveNoGaps() {
    val dropB = HiddenEntryPolicy { _, _, child, _ ->
      child.property(rules.positionKeyWidgetProperties.getValue(lazyItem).first()) == JsonPrimitive("row-b")
    }
    val changes = foldedChanges(root(*lazyRows("row-a", "row-b", "row-c").toTypedArray()), dropB)
    assertThat(keysOf(changes)).isEqualTo(listOf(JsonPrimitive("0"), JsonPrimitive("1")))
    assertThat(changes.toString()).doesNotContain("row-")
  }
}
