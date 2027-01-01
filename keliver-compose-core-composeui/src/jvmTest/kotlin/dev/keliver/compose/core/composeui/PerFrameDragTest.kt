/*
 * Copyright (C) 2027 Keliver contributors.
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
@file:OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.gestures.AnchoredDraggableState
import dev.keliver.compose.foundation.gestures.DraggableAnchors
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.anchoredDraggable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.protocol.Change
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Design §37.8: a page of cards on one drag, in a release build. Its first frame waits for none of their forms; each comes in a frame
 * of its own, whatever the finger does meanwhile.
 */
class PerFrameDragTest {
  private val host = KindGuestHost()
  private val state = AnchoredDraggableState(0, DraggableAnchors { repeat(CARDS) { it at -it * STEP } })

  @BeforeTest fun start() = PerFrameProbeStats.memoClear()

  @AfterTest fun stop() = host.close()

  private var callsBefore = 0L

  /** The lambda calls since the last time this was asked. */
  private fun calls(): Long = (PerFrameProbeStats.totalCalls - callsBefore).also { callsBefore = PerFrameProbeStats.totalCalls }

  private fun frame(): Long {
    host.pump()
    return calls()
  }

  private fun show(content: @Composable () -> Unit) {
    calls()
    host.setContent { CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { content() } }
    host.emit()
  }

  @Composable private fun Card(index: Int, of: AnchoredDraggableState<Int> = state) {
    Box(
      Modifier.graphicsLayer {
        val slots = (of.requireOffset() / STEP + index).coerceIn(-1.6f, 1.6f)
        translationX = of.requireOffset() + index * STEP
        translationY = abs(slots) * 14f
        rotationZ = slots * 4f
        scaleX = 1f - abs(slots) * 0.01f
        scaleY = 1f - abs(slots) * 0.01f
      },
    )
  }

  @Composable private fun Strip() {
    Box(Modifier.anchoredDraggable(state, Orientation.Horizontal)) { repeat(CARDS) { Card(it) } }
  }

  /** The layer forms of [batch], as the host reads them. */
  private fun forms(batch: List<Change>): List<PerFrameForm> {
    val found = ArrayList<PerFrameForm>()
    fun look(e: JsonElement) {
      when (e) {
        is JsonObject -> if ("ctor" in e && "out" in e) found += PerFrameForm(e) else e.values.forEach(::look)
        is JsonArray -> e.forEach(::look)
        is JsonPrimitive -> if (e.isString && e.content.startsWith("[")) look(Json.parseToJsonElement(e.content))
      }
    }
    look(Json.encodeToJsonElement(ListSerializer(Change.serializer()), batch))
    return found
  }

  private fun isAtRest(form: PerFrameForm): Boolean = (form.json as JsonObject).getValue("out").let { out -> (out as JsonArray).all { "k" in (it as JsonObject) } }

  @Test fun theFirstFrameHasTheCardsAtRestAndEachNextOneTheFormOfOne() {
    show { Strip() }
    val atOpen = calls()
    assertTrue(atOpen <= CARDS * REST, "$atOpen calls before the first frame")
    val sent = forms(host.batches.last())
    assertEquals(CARDS, sent.size)
    for (form in sent) {
      assertTrue(isAtRest(form), "${form.json}")
      // The host evaluates it like any other form, and draws what was recorded.
      val compiled = form.compile()
      assertEquals(form.fallback()!![0], compiled.eval(0, -300f))
    }
    repeat(CARDS) { index ->
      val runs = frame()
      assertTrue(runs in 50..MOST_IN_A_FRAME, "$runs calls in the frame of card $index")
      val form = forms(host.batches.last()).single()
      assertTrue(!isAtRest(form), "${form.json}")
      val compiled = form.compile()
      for (offset in listOf(0f, -40f, -500.5f, -8 * STEP)) assertEquals(offset + index * STEP, compiled.eval(0, offset), 0.001f, "card $index at $offset")
    }
    val batches = host.batches.size
    repeat(5) { assertEquals(0, frame()) }
    assertEquals(batches, host.batches.size)
  }

  @Test fun aFingerThatComesFirstDoesNotHoldTheCardsUp() {
    show { Strip() }
    calls()
    repeat(CARDS) {
      EventDelivery.touches++
      assertTrue(frame() >= 50, "card $it has frame $it")
    }
    EventDelivery.touches++
    assertEquals(0, frame())
  }

  @Test fun whatAFingerMovesComesBeforeWhatIsAtRest() {
    show {
      repeat(2) { n ->
        val a by animateFloatAsState(0.5f)
        Box(Modifier.graphicsLayer { alpha = a * (n + 1) / 4f })
      }
      Strip()
    }
    val order = ArrayList<Boolean>()
    repeat(CARDS + 2) {
      assertTrue(frame() > 0, "frame $it")
      order += "remote" in forms(host.batches.last()).single().json.toString()
    }
    assertEquals(List(CARDS) { true } + List(2) { false }, order)
    assertEquals(0, frame())
  }

  @Test fun aCardThatComesWhileTheHostHasTheDragIsSentWithItsForm() {
    var more by mutableStateOf(false)
    show {
      Strip()
      if (more) Card(3)
    }
    repeat(CARDS + 2) { frame() }
    more = true
    // The guest cannot know where the finger is now.
    host.pump()
    assertTrue(!isAtRest(forms(host.batches.last()).single()))
  }

  @Test fun aDragWithoutAPlaceYetIsSentWithItsForm() {
    val open = AnchoredDraggableState(0)
    show {
      Box(Modifier.anchoredDraggable(open, Orientation.Horizontal)) {
        Box(Modifier.graphicsLayer { translationX = open.offset * 2f })
      }
    }
    assertTrue(!isAtRest(forms(host.batches.last()).single()))
  }

  private companion object {
    const val CARDS = 9
    const val STEP = 340f

    /** The most calls a block at rest may cost. */
    const val REST = 3L

    /** What one card's probe costs: its pass, its corners and its checks (§37.8). Before, a card took more than 600. */
    const val MOST_IN_A_FRAME = 330L
  }
}
