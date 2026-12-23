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

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.lazy.LazyListState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The per-visit helpers (NF5 B2): fresh at each visit of a prepared kind's entry, and exactly Compose's `remember`,
 * `rememberSaveable` and `rememberLazyListState` where there is no visit.
 */
@OptIn(ExperimentalKeliverNavApi::class)
class KindPerVisitTest {
  private val perVisit = mutableListOf<Any>()
  private val saveable = mutableListOf<MutableState<Int>>()
  private val lists = mutableListOf<LazyListState>()
  private val plainRemembered = mutableListOf<Any>()
  private val plainPerVisit = mutableListOf<Any>()

  private fun rigFor(scope: TestScope): KindRig = KindRig(
    scope,
    plain = {
      // A screen that is no kind's: no visit, so each helper is the Compose function it is named after.
      plainRemembered += remember { Any() }
      plainPerVisit += rememberPerVisit { Any() }
      Leaf("plain")
    },
    content = { _ ->
      Leaf("profile")
      perVisit += rememberPerVisit { Any() }
      saveable += rememberSaveablePerVisit { mutableStateOf(0) }
      lists += rememberPerVisitLazyListState()
    },
  )

  @Test
  fun eachVisitGetsFreshStateAndOneVisitKeepsItsOwn() = runTest {
    val r = rigFor(this)
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      val visit7 = perVisit.last()
      val list7 = lists.last()
      saveable.last().value = 5
      // A cover and a back inside the visit: the same state (the entry is shown again, not parked).
      r.nav.navigate(KRoute.Plain)
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      assertSame(visit7, perVisit.last(), "state of a visit survives a cover inside the visit")
      assertSame(list7, lists.last())
      assertEquals(5, saveable.last().value)
      // The park, and the next bind: item 8's visit starts fresh.
      r.nav.pop()
      r.h.settle(20)
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle(20)
      assertNotSame(visit7, perVisit.last(), "rememberPerVisit: fresh for item 8")
      assertNotSame(list7, lists.last(), "rememberPerVisitLazyListState: back at the top")
      assertEquals(0, lists.last().firstVisibleItemIndex)
      assertEquals(0, saveable.last().value, "rememberSaveablePerVisit: fresh")
    } finally {
      r.close()
    }
  }

  @Test
  fun outsideAKindEntryTheyAreCompose() = runTest {
    val r = rigFor(this)
    try {
      r.nav.navigate(KRoute.Plain)
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      r.nav.navigate(KRoute.Plain)
      r.h.settle()
      assertEquals(plainRemembered.size, plainPerVisit.size)
      // `remember` and `rememberPerVisit` agree on every composition of an ordinary screen: both new or both kept.
      for (i in 1 until plainRemembered.size) {
        assertEquals(plainRemembered[i] === plainRemembered[i - 1], plainPerVisit[i] === plainPerVisit[i - 1], "composition $i")
      }
    } finally {
      r.close()
    }
  }
}
