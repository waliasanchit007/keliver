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
package dev.keliver.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NF5 B4f review: the reveal's wire starts with the first marked row. What keliver-nav holds for that is one flag per kind, set by
 * `Modifier.revealsPrepared` (keliver-nav-core-frame) through [KeliverNavKind.noteRevealMark]; the stack's `started` reads it.
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
class RevealMarkTest {
  private val order = KeliverNavKind.simple<String, String>("order", { it }) { }
  private val profile = KeliverNavKind.simple<String, String>("profile", { it }) { }

  @Test
  fun aKindIsUnmarkedUntilARowIsMarkedAndTheMarkIsPerKindAndIdempotent() {
    assertFalse(order.revealMarked)
    assertFalse(profile.revealMarked)
    order.noteRevealMark()
    order.noteRevealMark()
    assertTrue(order.revealMarked)
    assertFalse(profile.revealMarked, "another kind's rows are not this kind's")
    assertTrue(KeliverNavKinds(order, profile).kinds.any { it.revealMarked }, "the host starts the wire when ANY kind has a marked row")
  }

  @Test
  fun theParamsSaidToStartDefaultToStartedForAFrameThatDoesNotAskAndCarryTheFlag() {
    val wire = KeliverNavRevealWire("", "")
    val engine = KeliverNavRevealEvents(FakeReveal)
    assertEquals(true, KeliverNavRevealStackParams(wire, engine).started)
    assertEquals(false, KeliverNavRevealStackParams(wire, engine, started = false).started)
  }

  private object FakeReveal : KeliverNavReveal {
    override fun reveal(token: Int, entryKey: String) = Unit

    override fun cancelReveal(token: Int) = Unit

    override fun revealLive(token: Int) = Unit

    override fun pendingAnswer(): RevealAnswer? = null

    override val wire: RevealWire = RevealWire(emptyList(), null)

    override fun close() = Unit
  }
}
