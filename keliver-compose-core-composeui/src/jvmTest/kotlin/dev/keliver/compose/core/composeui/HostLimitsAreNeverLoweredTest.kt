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

import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.wire.LazyRuns
import dev.keliver.compose.wire.WireDepth
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.TreeWeights
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * What a released host takes from a guest, a later one takes too (docs/COMPATIBILITY_RULES.md, "The protocol"): a limit is never lowered and
 * a weight never raised, or a bundle that already runs on phones is refused, or drawn with parts missing, after an update of the app.
 * The numbers here are those of 0.5.0 and never change. They are written out on purpose, and raising a limit leaves this test green.
 * keliver-compose-values's internal limits (an icon's, a gradient's, the reader's 400 levels) are held by its
 * ValueLimitsAreNeverLoweredTest.
 */
class HostLimitsAreNeverLoweredTest {
  @Test fun aTreeThatAReleasedHostTakes() {
    neverLower("TreeWeights.MAX_TREE_WEIGHT", TreeWeights.MAX_TREE_WEIGHT, 1_134)
    neverLower("TreeWeights.MAX_NODES", TreeWeights.MAX_NODES, 100_000)
    neverLower("TreeWeights.MAX_CHILDREN", TreeWeights.MAX_CHILDREN, 10_000)
    neverRaise("TreeWeights.WIDGET_WEIGHT", TreeWeights.WIDGET_WEIGHT, 14)
    neverRaise("TreeWeights.ELEMENT_WEIGHT", TreeWeights.ELEMENT_WEIGHT, 3)
    // Drawing layers (Android's drawing thread, about 214 nested layers): a layer weighs 11, a widget the larger of 14 and its
    // layers, an element 3 or its layers. Each member's count is held by theDrawingLayersOfEveryMember below.
    neverRaise("TreeWeights.LAYER_WEIGHT", TreeWeights.LAYER_WEIGHT, 11)
    neverRaise("TreeWeights.widgetWeight(0)", TreeWeights.widgetWeight(0), 14)
    neverRaise("TreeWeights.widgetWeight(1)", TreeWeights.widgetWeight(1), 14)
    neverRaise("TreeWeights.widgetWeight(2)", TreeWeights.widgetWeight(2), 22)
    neverRaise("TreeWeights.widgetWeight(3)", TreeWeights.widgetWeight(3), 33)
    neverRaise("TreeWeights.elementWeight(0)", TreeWeights.elementWeight(0), 3)
    neverRaise("TreeWeights.elementWeight(1)", TreeWeights.elementWeight(1), 11)
    neverRaise("TreeWeights.elementWeight(2)", TreeWeights.elementWeight(2), 22)
    // The limit follows the UI thread's stack: half of it in units of 922 bytes, at most MAX_TREE_WEIGHT.
    neverLower("the limit at 8 MB (Android's main thread, an iPhone app linked with -stack_size 0x800000)", TreeWeights.forStackBytes(8L * 1024 * 1024), 1_134)
    neverLower("the limit at an iPhone's default main-thread stack (1,032,192 bytes)", TreeWeights.forStackBytes(1_032_192L), 559)
    neverLower("the limit for a stack the host cannot read", TreeWeights.forStackBytes(null), 559)
    neverLower("the limit at 2,091,096 bytes", TreeWeights.forStackBytes(2_091_096L), 1_134)
  }

  @Test fun aValueThatAReleasedHostReadsWhole() {
    neverLower("WireDepth.MAX", WireDepth.MAX, 100)
    neverLower("WireDepth.MAX_COMMANDS", WireDepth.MAX_COMMANDS, 10_000)
    neverLower("WireDepth.MAX_COMMAND_VALUES", WireDepth.MAX_COMMAND_VALUES, 100_000)
    neverLower("LazyRuns.MAX_POSITIONS", LazyRuns.MAX_POSITIONS, 1_000_000)
    neverLower("LazyRuns.MAX_STICKY_POSITIONS", LazyRuns.MAX_STICKY_POSITIONS, 10_000)
    neverLower("ParsedAnnotatedString.MAX_ANNOTATIONS", ParsedAnnotatedString.MAX_ANNOTATIONS, 10_000)
    neverLower("MAX_DEFAULT_REQUESTS (keyboard default actions run in one frame)", MAX_DEFAULT_REQUESTS, 8)
  }

  /** The pictures of a bundle (design §61): the numbers of 0.5.1, the first release that draws them. */
  @Test fun aPictureThatAReleasedHostDraws() {
    neverLower("BundledPictures.MAX_FILE_BYTES", BundledPictures.MAX_FILE_BYTES, 4_194_304)
    neverLower("BundledPictures.MAX_PIXELS", BundledPictures.MAX_PIXELS, 8_000_000)
    neverLower("BundledPictures.MAX_PIXELS_TOGETHER", BundledPictures.MAX_PIXELS_TOGETHER, 32_000_000)
  }

  /**
   * Each member's drawing layers (`@DrawingLayers`) as 0.5.0 declares them, by the root's wire tag (group tag × 1,000,000 + the
   * member's): a count is never raised, so a member 0.5.0 calls plain stays plain (the rule's margin of two covers a layer
   * found later). A member added after 0.5.0 has a tag above its group's last one here and declares what it nests.
   */
  @Test fun theDrawingLayersOfEveryMember() {
    val protocol = KeliverComposeHostProtocol.create(Json.Default, ProtocolMismatchHandler.Throwing)
    for (group in released) {
      for (tag in group.allWidgetTags) {
        val wire = group.tag * 1_000_000 + tag
        neverRaise("${group.name} widget $tag's drawing layers", protocol.widgetLayers(WidgetTag(wire)), group.widgets[tag] ?: 0)
      }
      for (tag in group.modifierTags) {
        val wire = group.tag * 1_000_000 + tag
        neverRaise("${group.name} modifier $tag's drawing layers", protocol.modifierLayers(ModifierTag(wire)), group.modifiers[tag] ?: 0)
      }
    }
  }

  private class ReleasedGroup(
    val name: String,
    val tag: Int,
    val widgetTags: IntRange,
    val extraWidgetTags: IntRange,
    val modifierTagRange: IntRange,
    val extraModifierTags: IntRange,
    val widgets: Map<Int, Int>,
    val modifiers: Map<Int, Int>,
  ) {
    val modifierTags get() = modifierTagRange + extraModifierTags
    val allWidgetTags get() = widgetTags + extraWidgetTags
  }

  private val released = listOf(
    ReleasedGroup(
      name = "core",
      tag = 10,
      widgetTags = 1..138,
      extraWidgetTags = 500..513,
      modifierTagRange = 1..107,
      extraModifierTags = 500..524,
      widgets = mapOf(
        8 to 1, 9 to 1, 10 to 1, 11 to 3, 12 to 3, 13 to 1, 14 to 2, 15 to 2, 16 to 2, 17 to 2, 18 to 2, 19 to 2, 20 to 2, 21 to 1,
        23 to 2, 24 to 2, 25 to 2, 26 to 2, 30 to 1, 31 to 2, 32 to 2, 34 to 2, 35 to 3, 36 to 3, 37 to 3, 38 to 3, 39 to 3, 40 to 3,
        41 to 2, 42 to 2, 43 to 2, 44 to 2, 45 to 2, 46 to 2, 47 to 2, 48 to 2, 49 to 1, 50 to 1, 51 to 1, 52 to 1, 53 to 1, 54 to 1,
        55 to 1, 56 to 2, 57 to 2, 58 to 4, 59 to 4, 60 to 5, 61 to 2, 62 to 2, 68 to 2, 69 to 2, 70 to 2, 71 to 4, 77 to 2,
        78 to 2, 79 to 2, 80 to 2, 81 to 2, 82 to 2, 83 to 2, 84 to 2, 85 to 1, 86 to 1, 87 to 1, 88 to 1, 89 to 1, 90 to 1, 91 to 1,
        97 to 4, 98 to 4, 99 to 1, 100 to 1, 103 to 3, 104 to 5, 105 to 3, 106 to 5, 107 to 3, 108 to 1, 109 to 5, 110 to 2,
        113 to 2, 114 to 1, 115 to 2, 117 to 4, 118 to 4, 119 to 4, 122 to 1, 123 to 1, 124 to 2,
        125 to 2, 126 to 2, 127 to 5, 128 to 5, 129 to 5, 130 to 1, 131 to 2, 132 to 2, 133 to 2, 134 to 1, 135 to 1, 136 to 1,
        137 to 2, 138 to 1,
        500 to 1, 505 to 3, 506 to 1, 512 to 1, 513 to 4,
      ),
      modifiers = mapOf(
        22 to 3, 23 to 3, 24 to 1, 25 to 1, 26 to 1, 32 to 1, 33 to 1, 34 to 1, 35 to 1, 69 to 1, 71 to 1, 72 to 1, 75 to 1,
        504 to 1, 518 to 1,
      ),
    ),
    ReleasedGroup(
      name = "coil",
      tag = 17,
      widgetTags = 1..2,
      extraWidgetTags = IntRange.EMPTY,
      modifierTagRange = IntRange.EMPTY,
      extraModifierTags = IntRange.EMPTY,
      widgets = mapOf(1 to 1, 2 to 1),
      modifiers = emptyMap(),
    ),
    ReleasedGroup(
      name = "material3-pickers",
      tag = 18,
      widgetTags = 1..6,
      extraWidgetTags = IntRange.EMPTY,
      modifierTagRange = IntRange.EMPTY,
      extraModifierTags = IntRange.EMPTY,
      widgets = mapOf(1 to 2, 2 to 1, 3 to 10, 4 to 5, 5 to 2, 6 to 2),
      modifiers = emptyMap(),
    ),
    ReleasedGroup(
      name = "material3-overlays",
      tag = 19,
      widgetTags = 1..13,
      extraWidgetTags = IntRange.EMPTY,
      modifierTagRange = 1..2,
      extraModifierTags = IntRange.EMPTY,
      widgets = mapOf(1 to 7, 2 to 5, 3 to 2, 4 to 1, 5 to 7, 7 to 2, 8 to 4, 9 to 2, 10 to 2, 11 to 2, 13 to 7),
      modifiers = emptyMap(),
    ),
  )

  private fun neverLower(name: String, now: Int, released: Int) =
    assertTrue(now >= released, "$name is $now; hosts since 0.5.0 take $released, and bundles on phones may need it")

  private fun neverRaise(name: String, now: Int, released: Int) =
    assertTrue(now <= released, "$name is $now; hosts since 0.5.0 have $released, and bundles on phones may need it")
}
