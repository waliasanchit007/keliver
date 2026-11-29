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
package dev.keliver.compose.generator

import kotlin.test.Test
import kotlin.test.assertEquals

/** MS4-09: [slotKind] on hand-written types, one case per kind and each boundary between two. */
class SlotKindTest {
  private val unit = TypeRef("kotlin.Unit")
  private fun t(fq: String, nullable: Boolean = false) = TypeRef(fq, nullable)
  private fun fn(
    vararg params: TypeRef,
    ret: TypeRef = unit,
    composable: Boolean = false,
    receiver: TypeRef? = null,
    nullable: Boolean = false,
    suspend: Boolean = false,
  ) = TypeRef("kotlin.Function${params.size}", nullable, params.toList() + ret, composable, receiver, suspend)

  private val padding = t("androidx.compose.foundation.layout.PaddingValues")

  @Test fun events() {
    assertEquals(SlotKind.K1, slotKind(fn()))
    assertEquals(SlotKind.K1, slotKind(fn(t("kotlin.String"))))
    assertEquals(SlotKind.K1, slotKind(fn(t("kotlin.Float"), nullable = true)))
  }

  @Test fun slots() {
    assertEquals(SlotKind.K2, slotKind(fn(composable = true)))
    assertEquals(SlotKind.K3, slotKind(fn(composable = true, receiver = t("androidx.compose.foundation.layout.RowScope"))))
    assertEquals(SlotKind.K4, slotKind(fn(composable = true, nullable = true)))
    assertEquals(SlotKind.K4, slotKind(fn(composable = true, nullable = true, receiver = t("androidx.compose.foundation.layout.RowScope"))))
    assertEquals(SlotKind.K5, slotKind(fn(t("T0"), composable = true)))
    assertEquals(SlotKind.K5, slotKind(fn(t("kotlin.Int"), composable = true)))
    assertEquals(SlotKind.K6, slotKind(fn(padding, composable = true)))
    assertEquals(SlotKind.K6, slotKind(fn(composable = true, receiver = t("androidx.compose.foundation.layout.BoxWithConstraintsScope"))))
    assertEquals(SlotKind.K7, slotKind(fn(t("androidx.compose.material3.SliderState"), composable = true)))
    // The host decides which page (or overflow item) the slot is called for: K7, not guest data.
    assertEquals(SlotKind.K7, slotKind(fn(t("kotlin.Int"), composable = true, receiver = t("androidx.compose.foundation.pager.PagerScope"))))
    assertEquals(SlotKind.K5, slotKind(fn(t("T0"), composable = true, receiver = t("androidx.compose.animation.AnimatedContentScope"))))
    assertEquals(SlotKind.K8, slotKind(fn(fn(composable = true), composable = true)))
  }

  @Test fun scopeBlocks() {
    assertEquals(SlotKind.K9, slotKind(fn(receiver = t("androidx.compose.foundation.lazy.LazyListScope"))))
    assertEquals(SlotKind.K10, slotKind(fn(receiver = t("androidx.compose.ui.graphics.drawscope.DrawScope"))))
    assertEquals(SlotKind.K10, slotKind(fn(receiver = t("androidx.compose.ui.graphics.GraphicsLayerScope"))))
    assertEquals(SlotKind.K10, slotKind(fn(receiver = t("androidx.compose.ui.semantics.SemanticsPropertyReceiver"))))
  }

  @Test fun eventsWithHostValues() {
    assertEquals(SlotKind.K11, slotKind(fn(t("androidx.compose.ui.unit.IntSize"))))
    assertEquals(SlotKind.K11, slotKind(fn(t("androidx.compose.ui.focus.FocusState"))))
  }

  @Test fun valuesAndAnswers() {
    assertEquals(SlotKind.K12, slotKind(fn(ret = t("kotlin.Float"))))
    assertEquals(SlotKind.K12, slotKind(fn(ret = t("androidx.compose.ui.unit.IntOffset"), receiver = t("androidx.compose.ui.unit.Density"))))
    assertEquals(SlotKind.K13, slotKind(fn(t("T0"), ret = t("kotlin.Boolean"))))
    assertEquals(SlotKind.K13, slotKind(fn(suspend = true, ret = t("kotlin.Boolean"))))
    assertEquals(SlotKind.K13, slotKind(fn(composable = true, ret = t("androidx.compose.ui.graphics.Color"))))
    // One-shot answers are K13, not per-frame values.
    assertEquals(SlotKind.K13, slotKind(fn(ret = t("kotlin.Boolean"))))
    assertEquals(SlotKind.K13, slotKind(fn(ret = t("kotlin.collections.List"))))
    assertEquals(SlotKind.K13, slotKind(fn(ret = t("androidx.compose.ui.focus.FocusRequester", nullable = true))))
    // A callback that asks the host for something (`onTextLayout`'s `() -> TextLayoutResult?`) is a synchronous read.
    assertEquals(SlotKind.K13, slotKind(fn(fn(ret = t("androidx.compose.ui.text.TextLayoutResult", nullable = true)), receiver = t("androidx.compose.ui.unit.Density"))))
    assertEquals(SlotKind.K12, slotKind(fn(ret = t("androidx.compose.ui.unit.Dp"))))
  }

  @Test fun suspendEventsAreEventsAndNonComposableItemBlocksAreLazyContent() {
    val scope = t("kotlinx.coroutines.CoroutineScope")
    assertEquals(SlotKind.K1, slotKind(fn(t("kotlin.Float"), suspend = true, receiver = scope)))
    assertEquals(SlotKind.K11, slotKind(fn(t("androidx.compose.ui.geometry.Offset"), suspend = true, receiver = scope)))
    assertEquals(SlotKind.K9, slotKind(fn(receiver = t("androidx.compose.material3.AppBarRowScope"))))
    assertEquals(SlotKind.K9, slotKind(fn(receiver = t("androidx.compose.material3.AppBarColumnScope"))))
  }

  @Test fun pointerCode() {
    assertEquals(SlotKind.K14, slotKind(fn(suspend = true, receiver = t("androidx.compose.ui.input.pointer.PointerInputScope"))))
    assertEquals(SlotKind.K14, slotKind(fn(t("androidx.compose.ui.input.pointer.PointerEvent"))))
  }

  @Test fun everyKindIsReachable() {
    val seen = setOf(
      slotKind(fn()), slotKind(fn(composable = true)), slotKind(fn(composable = true, receiver = t("a.RowScope"))),
      slotKind(fn(composable = true, nullable = true)), slotKind(fn(t("T0"), composable = true)), slotKind(fn(padding, composable = true)),
      slotKind(fn(t("a.SliderState"), composable = true)), slotKind(fn(fn(composable = true), composable = true)),
      slotKind(fn(receiver = t("androidx.compose.foundation.lazy.LazyListScope"))), slotKind(fn(receiver = t("androidx.compose.ui.graphics.GraphicsLayerScope"))),
      slotKind(fn(t("androidx.compose.ui.unit.IntSize"))), slotKind(fn(ret = t("kotlin.Float"))),
      slotKind(fn(ret = t("kotlin.Boolean"))), slotKind(fn(t("androidx.compose.ui.input.pointer.PointerEvent"))),
    )
    assertEquals(SlotKind.entries.toSet(), seen)
  }
}
