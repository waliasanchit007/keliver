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

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.AnimatedContent
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.BoxWithConstraints
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Surface
import dev.keliver.compose.material3.Text
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.clip
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.dp
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.TreeWeights
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * One level of a widget kind as a guest sends it, nested on the host as many times as asked: what each kind costs the UI thread's
 * stack per level (StackLevelsIosTest measures it; NestedLevelsTest checks that the copies build and draw). The guest composes the
 * level once around a marker text; its wire (every batch until the host has nothing more to ask, as a lazy list's window or a
 * subcomposing box needs) is copied with new ids, each copy where the marker was in the one before.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
internal object NestedLevels {
  private const val MARKER = "nested-levels-marker"

  /** The kinds measured, by name. */
  val kinds: Map<String, @Composable (@Composable () -> Unit) -> Unit> = linkedMapOf(
    "box" to { hole -> Box { hole() } },
    "card" to { hole -> Card { hole() } },
    "surface" to { hole -> Surface { hole() } },
    "scaffold" to { hole -> Scaffold { hole() } },
    // A scrolling level needs a bounded height inside the one above (Compose refuses an unbounded one): one height element each.
    "lazyColumn" to { hole -> LazyColumn(Modifier.height(400.dp)) { item { hole() } } },
    "boxWithConstraints" to { hole -> BoxWithConstraints { hole() } },
    "pager" to { hole -> HorizontalPager(rememberPagerState { 1 }) { hole() } },
    "animatedVisibility" to { hole -> AnimatedVisibility(true) { hole() } },
    "animatedContent" to { hole -> AnimatedContent(1) { hole() } },
    "verticalScroll" to { hole -> Box(Modifier.height(400.dp).verticalScroll(rememberScrollState())) { hole() } },
    "clickable" to { hole -> Box(Modifier.clickable {}) { hole() } },
    "graphicsLayer" to { hole -> Box(Modifier.graphicsLayer(alpha = 0.5f)) { hole() } },
    "clip" to { hole -> Box(Modifier.clip(RoundedCornerShape(8.dp))) { hole() } },
    "rotation" to { hole -> Box(Modifier.graphicsLayer(rotationZ = 1f)) { hole() } },
    // Many modifiers that each draw into a layer of their own, for few weight units: the worst for Android's drawing thread.
    "layers" to { hole -> Box((1..20).fold(Modifier as Modifier) { m, _ -> m.graphicsLayer(alpha = 0.5f) }) { hole() } },
    "clips" to { hole -> Box((1..20).fold(Modifier as Modifier) { m, _ -> m.clip(RoundedCornerShape(8.dp)) }) { hole() } },
    "rotations" to { hole -> Box((1..20).fold(Modifier as Modifier) { m, _ -> m.graphicsLayer(rotationZ = 1f) }) { hole() } },
    "honest" to { hole -> Scaffold(Modifier.height(400.dp)) { LazyColumn { item { Card { Row { Column { hole() } } } } } } },
  )

  /**
   * What [draw] did: the refusal, if any, the guest's nodes and modifier elements per level, and whether the deepest copy's marker
   * drew (every level above it composed).
   */
  class Drawn(
    val refused: Throwable?,
    val nodesPerLevel: Int,
    val elementsPerLevel: Int,
    val markerShown: Boolean,
    /** What one level weighs on a path, as the host adapter weighs it: each node and element with its drawing layers (TreeWeights). */
    val weightPerLevel: Int,
  )

  /** [levels] nested copies of [kind]'s level, drawn under the root. [maxTreeWeight] is the adapter's limit. */
  fun draw(kind: String, levels: Int, maxTreeWeight: Int = 1_000_000_000): Drawn {
    val level = kinds.getValue(kind)
    var drawn: Drawn? = null
    runComposeUiTest {
      val tap = EventTap()
      val host = guestOnHost(tap = tap, maxTreeWeight = maxTreeWeight) {
        // A recorded layer (graphicsLayer) is sent only to a host that draws recordings.
        CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { level { Text(MARKER) } }
      }
      try {
        setContent { MaterialTheme { host.root.Render(null) } }
        repeat(6) {
          waitForIdle()
          host.pump()
        }
        waitForIdle()
        val captured = host.wire.flatMap { Json.decodeFromString(ListSerializer(Change.serializer()), it) }
        // From here the host's events (the copies' lists asking for windows) go nowhere: the guest has none of these ids.
        tap.hold = true
        val (batch, nodes, elements) = nest(captured, levels)
        val refused = runCatching { host.applyRaw(batch) }.exceptionOrNull()
        waitForIdle()
        val shown = onAllNodesWithText(MARKER).fetchSemanticsNodes().isNotEmpty()
        drawn = Drawn(refused, nodes, elements, shown, weightPerLevel(captured))
      } finally {
        host.close()
      }
    }
    return drawn!!
  }

  private val protocol = KeliverComposeHostProtocol.create(Json.Default, ProtocolMismatchHandler.Throwing)

  /**
   * One level's weight: every node of the guest's tree but the marker text, with its last modifier change's elements, weighed by the
   * root's drawing-layer table. Exact where a level is one chain (box, clip, layers, clips, rotations: each node holds the next); for a
   * kind with nodes beside the chain (a scaffold's bars) it is an upper bound, so the level count "at the limit" is never too high.
   */
  @OptIn(KeliverFrameMarksApi::class)
  private fun weightPerLevel(captured: List<Change>): Int {
    val marker = captured.filterIsInstance<PropertyChange>().first { MARKER in it.value.toString() }.id
    val nodes = captured.filterIsInstance<Create>().filter { it.id != marker }
    val modifiers = captured.filterIsInstance<ModifierChange>().filter { it.id != marker }.groupBy { it.id }.mapValues { it.value.last() }
    return nodes.sumOf { node ->
      TreeWeights.widgetWeight(protocol.widgetLayers(node.tag)) +
        modifiers[node.id]?.elements.orEmpty().filterNot { FrameCacheTags.isReserved(it.tag.value) }
          .sumOf { TreeWeights.elementWeight(protocol.modifierLayers(it.tag)) }
    }
  }

  private fun nest(captured: List<Change>, levels: Int): Triple<List<Change>, Int, Int> {
    val marker = captured.filterIsInstance<PropertyChange>().first { MARKER in it.value.toString() }.id
    val hole = captured.filterIsInstance<ChildrenChange.Add>().first { it.childId == marker }
    val rootAdds = captured.filterIsInstance<ChildrenChange.Add>().filter { it.id == Id.Root }
    val stride = captured.maxOf { maxOf(it.id.value, (it as? ChildrenChange.Add)?.childId?.value ?: 0) } + 1
    fun Id.at(k: Int) = if (this == Id.Root) this else Id(value + (k + 1) * stride)

    val batch = ArrayList<Change>()
    // The guest's own tree leaves first: the copies replace it.
    repeat(rootAdds.size) { batch += ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, detach = false) }
    // The deepest copy first, so that each copy's hole takes a child that exists already.
    for (k in levels - 1 downTo 0) {
      val last = k == levels - 1
      for (change in captured) {
        if (!last && change.id == marker) continue
        batch += when (change) {
          is Create -> Create(change.id.at(k), change.tag)
          is PropertyChange -> PropertyChange(change.id.at(k), change.widgetTag, change.propertyTag, change.value)
          is ModifierChange -> ModifierChange(change.id.at(k), change.elements)
          is ChildrenChange.Add -> when {
            change.id == Id.Root && k > 0 -> continue
            change.id == Id.Root -> ChildrenChange.Add(Id.Root, change.tag, change.childId.at(k), change.index)
            change === hole && !last -> ChildrenChange.Add(hole.id.at(k), hole.tag, rootAdds.first().childId.at(k + 1), hole.index)
            else -> ChildrenChange.Add(change.id.at(k), change.tag, change.childId.at(k), change.index)
          }
          is ChildrenChange.Move -> ChildrenChange.Move(change.id.at(k), change.tag, change.fromIndex, change.toIndex, change.count)
          is ChildrenChange.Remove -> if (change.id == Id.Root) continue else ChildrenChange.Remove(change.id.at(k), change.tag, change.index, change.detach)
        }
      }
    }
    val nodes = captured.filterIsInstance<Create>().count { it.id != marker }
    val elements = captured.filterIsInstance<ModifierChange>().filter { it.id != marker }.groupBy { it.id }.values.sumOf { it.last().elements.size }
    return Triple(batch, nodes, elements)
  }
}
