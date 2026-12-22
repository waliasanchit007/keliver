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

import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraEntryKind
import dev.keliver.compose.core.modifier.ExtraRevealsPrepared
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * NF5 B4c: a widget with no `revealsPrepared` pays nothing for the feature. Its `onClick` is the very lambda it always was (the
 * same instance, so Compose sees no change), and finding that out allocates no object, however many elements its chain holds.
 */
class RevealClickAllocationTest {
  private val host = object : RevealHost {
    override fun clickWithReveal(kind: String, send: () -> Unit) = send()

    override fun revealBackTarget(token: Any, owner: Any?, coordinates: androidx.compose.ui.layout.LayoutCoordinates?) = Unit
  }

  private val handler: () -> Unit = {}

  /** An unmarked chain with several elements (the kind marker is one of them: it is not a row mark). */
  private fun entryKind(id: String) = object : ExtraEntryKind {
    override val kind = id
  }

  private val unmarked: KeliverModifier = KeliverModifier.then(entryKind("detail")).then(entryKind("other"))
  private val marked: KeliverModifier = unmarked.then(
    object : ExtraRevealsPrepared {
      override val kind = "detail"
    },
  )

  @Test
  fun anUnmarkedWidgetsClickIsTheSameLambda() {
    assertSame(handler, revealingClick(unmarked, host, handler))
    assertSame(handler, revealingClick(KeliverModifier, host, handler))
    assertEquals(null, revealingClick(unmarked, host, null))
  }

  @Test
  fun aMarkedWidgetsClickIsANewLambdaThatAsksTheContainer() {
    assertNotSame(handler, revealingClick(marked, host, handler))
    assertEquals("detail", markOf(marked))
    assertEquals(null, markOf(unmarked))
  }

  @Test
  fun anUnmarkedChainAllocatesNothing() {
    val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    val calls = 20_000
    // Warm up, so the compiler has done what it will do and class loading is behind us.
    repeat(calls) { revealingClick(unmarked, host, handler) }
    val id = Thread.currentThread().id
    val before = bean.getThreadAllocatedBytes(id)
    repeat(calls) { revealingClick(unmarked, host, handler) }
    val bytes = bean.getThreadAllocatedBytes(id) - before
    // Not "zero": the measurement itself and the loop are not free. A lambda per call would be 16+ bytes each, 320 000 or more.
    assertTrue(bytes < calls, "an unmarked chain allocated $bytes bytes over $calls calls")
  }
}
