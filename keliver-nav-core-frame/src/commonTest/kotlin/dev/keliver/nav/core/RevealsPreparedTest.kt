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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav.core

import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.ui.Modifier
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * NF5 B4c: `Modifier.revealsPrepared(kind)` is an ordinary modifier function. These run with no composition at all: a plain helper,
 * a chain built once and kept, the mark counted in the chain.
 */
class RevealsPreparedTest {
  private val detail = KeliverNavKind.simple<String, String>("detail", { it }) { }
  private val ghost = KeliverNavKind.simple<String, String>("ghost", { it }, revealable = false) { }

  private fun Modifier.openDetail(): Modifier = fillMaxWidth().revealsPrepared(detail)

  /** How many unscoped elements the chain holds (`fillMaxWidth` is a scoped-free layout element on the wire, so count the mark by difference). */
  private fun unscoped(m: Modifier): Int {
    var n = 0
    m.forEachUnscoped { n++ }
    return n
  }

  @Test
  fun itIsUsableInAPlainHelperAndInAChainBuiltOutsideComposition() {
    val base = unscoped(Modifier.fillMaxWidth())
    assertEquals(base + 1, unscoped(Modifier.openDetail()), "a helper, no composition")
    val kept = Modifier.fillMaxWidth().revealsPrepared(detail)
    assertEquals(base + 1, unscoped(kept), "a chain built once, outside any composition")
    assertEquals(base + 1, unscoped(Modifier.revealsPrepared(detail).fillMaxWidth()), "either order")
  }

  @Test
  fun aKindThatIsNotRevealableIsNotMarkedAndDebugSaysSoOncePerKind() {
    resetRevealsPreparedDebug()
    assertEquals(Modifier, Modifier.revealsPrepared(ghost), "the modifier comes back unchanged")
    assertEquals(unscoped(Modifier.fillMaxWidth()), unscoped(Modifier.fillMaxWidth().revealsPrepared(ghost)), "nothing on the wire")
    repeat(5) { Modifier.revealsPrepared(ghost) }
    assertEquals(1, revealsPreparedDebugMessages.size, "once, not per call")
    assertEquals(true, revealsPreparedDebugMessages.single().contains("ghost"), "it names the kind")
    assertNotEquals(Modifier, Modifier.revealsPrepared(detail))
    assertEquals(1, revealsPreparedDebugMessages.size, "a revealable kind says nothing")
  }
}
