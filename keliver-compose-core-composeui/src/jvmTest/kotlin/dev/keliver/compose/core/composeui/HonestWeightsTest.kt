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

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import dev.keliver.compose.core.composeui.googlesamples.guestGoogleSamples
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.host.TreeWeights
import inventory.screens.InventoryScreen
import inventory.screens.InventoryScreenBindings
import inventory.screens.ItemScreen
import inventory.screens.ItemScreenBindings
import inventory.screens.StockRow
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** The limit on an iPhone's default main-thread stack, and for a stack the host cannot read. */
private val SMALL_LIMIT = TreeWeights.forStackBytes(null)

/**
 * The heaviest path the honest screens of this repository send, in the weight the protocol host limits ([TreeWeights]: each node
 * weighs `WIDGET_WEIGHT` and `ELEMENT_WEIGHT` more per modifier element): the generated corpus, Google's samples and the reference
 * app's screens, as their guests send them. The limit must stay far above all of them; this test fails when a screen comes within
 * a third of the small stack's limit.
 */
@OptIn(ExperimentalTestApi::class)
class HonestWeightsTest {
  private class Weight(val id: String, val nodes: Int, val elements: Int, val weight: Int)

  @Test fun honestScreensWeighFarLessThanTheLimit() {
    val screens = (generatedCorpus + generatedCorpusPickers + generatedCorpusOverlays + guestGoogleSamples).map { it.id to it.content } +
      listOf("reference:item" to @Composable { ItemScreen(itemBindings) }, "reference:inventory" to @Composable { InventoryScreen(inventoryBindings) })
    val weights = screens.map { (id, content) -> weigh(id, content) }
    val heaviest = weights.maxBy { it.weight }
    val deepest = weights.maxBy { it.nodes }
    val mostElements = weights.maxBy { it.elements }
    println(
      "honest weights: ${weights.size} screens; heaviest ${heaviest.id} (${heaviest.nodes} nodes, ${heaviest.elements} elements, weight " +
        "${heaviest.weight}); deepest ${deepest.id} (${deepest.nodes} nodes); most elements on a path ${mostElements.id} (${mostElements.elements})",
    )
    weights.sortedByDescending { it.weight }.take(5).forEach { println("honest weights:   ${it.id}: ${it.nodes} nodes, ${it.elements} elements, ${it.weight}") }
    assertTrue(
      heaviest.weight * 3 <= SMALL_LIMIT,
      "the heaviest honest path (${heaviest.id}, ${heaviest.weight}) is within a third of the small stack's limit ($SMALL_LIMIT)",
    )
  }

  /**
   * The corpus is shallow; these are the depths real apps reach (RealisticDepthScreens.kt): sections nested in sections, navigation
   * around a scaffold around a pager around a list of cards, and a dialog over it.
   *
   * Measured 2026-12-29: the pager screen weighs 238 and the dialog over it 255, with room under an iPhone's default stack (559).
   * The deep sections (25 widgets on the path, 67 modifier elements) weigh 551: they fit, with 8 units to spare, and only an app
   * linked with an 8 MB main thread (1,134) has room for them. That is recorded, not hidden: the check below says so when it changes.
   */
  @Test fun realisticScreensFitTheSmallStack() {
    val sections = weigh("deep sections", @Composable { DeepSectionsScreen() })
    val pager = weigh("navigation, scaffold, pager, list of cards", @Composable { NavigatedPagerScreen() })
    val dialog = weigh("a dialog over it", @Composable { DialogOverPagerScreen() })
    for (it in listOf(sections, pager, dialog)) {
      println("realistic weights: ${it.id}: ${it.nodes} nodes, ${it.elements} elements, weight ${it.weight} of $SMALL_LIMIT (and of ${TreeWeights.MAX_TREE_WEIGHT})")
    }
    for (it in listOf(pager, dialog)) {
      assertTrue(it.weight * 4 <= SMALL_LIMIT * 3, "${it.id} weighs ${it.weight}: less than a quarter of $SMALL_LIMIT is left")
    }
    assertTrue(sections.weight <= SMALL_LIMIT, "${sections.id} weighs ${sections.weight}, past $SMALL_LIMIT")
    assertTrue(sections.weight * 2 <= TreeWeights.MAX_TREE_WEIGHT, "${sections.id} weighs ${sections.weight}: past half of ${TreeWeights.MAX_TREE_WEIGHT}")
  }

  /** The heaviest path in the tree [content]'s guest sends: (nodes, their elements, weight) of the heaviest node chain. */
  private fun weigh(id: String, content: @Composable () -> Unit): Weight {
    var result: Weight? = null
    runSkikoComposeUiTest(size = Size(CORPUS_SLOT_WIDTH.toFloat(), CORPUS_SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val host = guestOnHost { content() }
      try {
        repeat(3) { host.pump(it * 16_000_000L) }
        val parent = HashMap<Int, Int>()
        val elements = HashMap<Int, Int>()
        for (text in host.wire) {
          for (change in Json.decodeFromString(ListSerializer(Change.serializer()), text)) {
            when (change) {
              is ChildrenChange.Add -> parent[change.childId.value] = change.id.value
              is ModifierChange -> elements[change.id.value] = change.elements.size
              else -> Unit
            }
          }
        }
        var best = Weight(id, 0, 0, 0)
        for (leaf in parent.keys) {
          var nodes = 1 // the root
          var count = 0
          var at: Int? = leaf
          var steps = 0
          while (at != null && at != Id.Root.value && steps++ < 10_000) {
            nodes++
            count += elements[at] ?: 0
            at = parent[at]
          }
          val weight = nodes * TreeWeights.WIDGET_WEIGHT + count * TreeWeights.ELEMENT_WEIGHT
          if (weight > best.weight) best = Weight(id, nodes, count, weight)
        }
        result = best
      } finally {
        host.close()
      }
    }
    return result!!
  }

  private val itemBindings = object : ItemScreenBindings {
    override val name = "Hex bolt M8"
    override val details = "SKU HB-008, bin A-12"
    override val quantityLabel = "In stock: 42"
    override val isLowStock = true
    override val lowStockWarning = "Low stock: reorder soon"
    override val historyLabel = "Last received 3 days ago"

    override fun back() = Unit

    override fun decrement() = Unit

    override fun increment() = Unit

    override fun receive(amount: Int) = Unit
  }

  private val inventoryBindings = object : InventoryScreenBindings {
    override val query = ""
    override val summary = "2 items"
    override val isEmpty = false
    override val emptyMessage = ""
    override val items = listOf(row("1", "Hex bolt M8", "42 in stock"), row("2", "Washer M8", "300 in stock"))

    override fun search(query: String) = Unit

    override fun clearSearch() = Unit

    override fun open(id: String) = Unit

    private fun row(id: String, name: String, stock: String) = object : StockRow {
      override val id = id
      override val name = name
      override val stockLine = stock
    }
  }
}
