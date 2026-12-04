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
package dev.keliver.compose.gatea.composeui.b1

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.nf5.b1.B1Nav
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The guest's half on the spike's stack: the effect lifecycle of 3.3 (held while Prepared, released
 * at the bind, the park check), the recompose-when-read counter of 3.7, and the token-scoped cancel's
 * cases that only ack.
 */
@OptIn(ExperimentalTestApi::class)
class B1EntryLifecycleTest {
  @Test
  fun aKeyedEffectStartsAtTheBindAndStopsAtThePark() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.guestSettle()
      assertEquals(listOf(1), f.loadStarts)
      f.load(1, "data of one")
      assertTrue(f.hostFrame().has("data of one"))
      f.back()
      f.guestSettle()
      f.hostFrame()
      assertEquals(1, f.nav.parks)
      assertEquals(0, f.nav.leakedParks, "${f.nav.log}")
      val parked = f.nav.prepared.single()
      f.tap("row 2")
      f.guestSettle()
      val shown = f.hostFrame()
      assertEquals(parked.id, shown.id, "the parked entry rebound in place")
      assertTrue(shown.has("Order 2") && shown.has("loading") && !shown.has("data of one"), "$shown")
      assertEquals(listOf(1, 2), f.loadStarts)
    } finally {
      f.close()
    }
  }

  @Test
  fun anEffectThatOutlivesTheVisitIsCaughtByTheParkCheck() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.leakyDetail = true
      f.prepare()
      assertEquals(0, f.leakStarts, "held while Prepared")
      f.tap("row 1")
      f.guestSettle()
      assertEquals(1, f.leakStarts, "released at the bind")
      f.back()
      f.guestSettle()
      assertEquals(1, f.nav.leakedParks, "${f.nav.log}")
      assertTrue(f.nav.prepared.isEmpty(), "the entry is disposed, not kept Prepared")
      assertTrue(f.hostFrame().has("row 1"))
    } finally {
      f.close()
    }
  }

  @Test
  fun preparedEntriesRecomposeOnlyWhenTheyReadWhatChanges() {
    val counts = mutableMapOf<Boolean, Long>()
    for (reads in listOf(false, true)) {
      runComposeUiTest {
        val f = B1Fixture(this)
        try {
          f.detailReadsStack = reads
          f.prepare()
          val base = f.nav.preparedRecompositions()
          repeat(3) {
            f.guest.guestTask { f.nav.navigate(Route.Login) }
            f.guestSettle()
            f.guest.guestTask { f.nav.pop() }
            f.guestSettle()
            f.guest.guestTask { f.ticker++ }
            f.guestSettle()
          }
          counts[reads] = f.nav.preparedRecompositions() - base
        } finally {
          f.close()
        }
      }
    }
    println("B1 recompose-when-read: a shell reading only its route ${counts[false]}, reading the stack ${counts[true]} (3 pushes, 3 pops, 3 ticks)")
    assertEquals(0L, counts[false])
    assertEquals(6L, counts[true], "one recomposition per change it reads")
  }

  private fun nav(): B1Nav<Route> = B1Nav(Route.List) { route ->
    when (route) {
      is Route.Detail, Route.DetailShell -> DetailKind
      else -> null
    }
  }

  @Test
  fun aCancelForAnUnknownTokenOnlyAcks() {
    val nav = nav()
    nav.onHostEvent("cancel:7")
    assertEquals(listOf<Route>(Route.List), nav.stack.map { it.route })
    assertEquals(listOf("cancel 7 acked "), nav.log)
  }

  @Test
  fun aCancelAfterTheGuestWentBackItselfOnlyAcks() {
    val nav = nav()
    nav.prepare(DetailKind)
    val shell = nav.prepared.single()
    nav.onHostEvent("reveal:1:${shell.id}:detail")
    nav.navigate(Route.Detail(1))
    nav.pop()
    nav.onHostEvent("cancel:1")
    assertEquals(listOf<Route>(Route.List), nav.stack.map { it.route })
    assertEquals(1, nav.parks, "only the guest's own back parked it")
    assertEquals("cancel 1 acked ${shell.id}=3", nav.log.last())
  }

  @Test
  fun aCancelAfterAnOtherKindPushPopsIt() {
    val nav = nav()
    nav.prepare(DetailKind)
    val shell = nav.prepared.single()
    nav.onHostEvent("reveal:1:${shell.id}:detail")
    nav.navigate(Route.Login)
    nav.onHostEvent("cancel:1")
    assertEquals(listOf<Route>(Route.List), nav.stack.map { it.route })
    assertEquals("cancel 1 acked ${shell.id}=1", nav.log.last())
  }

  @Test
  fun aCancelAfterTheBindParksTheEntry() {
    val nav = nav()
    nav.prepare(DetailKind)
    val shell = nav.prepared.single()
    nav.onHostEvent("reveal:1:${shell.id}:detail")
    nav.navigate(Route.Detail(1))
    nav.onHostEvent("cancel:1")
    assertEquals(listOf<Route>(Route.List), nav.stack.map { it.route })
    assertEquals(listOf(shell), nav.prepared.toList())
    assertEquals(Route.DetailShell, shell.route)
    assertEquals("cancel 1 acked ${shell.id}=3", nav.log.last())
  }
}
