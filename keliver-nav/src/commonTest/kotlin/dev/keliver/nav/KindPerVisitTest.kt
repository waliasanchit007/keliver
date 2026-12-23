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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The per-visit helpers (NF5 B2): fresh at each visit of a prepared kind's entry, and exactly Compose's `remember`,
 * `rememberSaveable` where there is no visit.
 */
@OptIn(ExperimentalKeliverNavApi::class)
class KindPerVisitTest {
  private val perVisit = mutableListOf<Any>()
  private val saveable = mutableListOf<MutableState<Int>>()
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
      saveable.last().value = 5
      // A cover and a back inside the visit: the same state (the entry is shown again, not parked).
      r.nav.navigate(KRoute.Plain)
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      assertSame(visit7, perVisit.last(), "state of a visit survives a cover inside the visit")
      assertEquals(5, saveable.last().value)
      // The park, and the next bind: item 8's visit starts fresh.
      r.nav.pop()
      r.h.settle(20)
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle(20)
      assertNotSame(visit7, perVisit.last(), "rememberPerVisit: fresh for item 8")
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

  /** A value with a saver of its own, to show that the helper hands [Saver] to `rememberSaveable`. */
  private class Draft(var text: String)

  private val draftSaver = Saver<Draft, String>(save = { it.text }, restore = { Draft(it) })

  /** One composable for both processes: a saved value's key is its call site's, so the old and the new must share it. */
  private fun mount(h: KHarness, registry: SaveableStateRegistry, visit: State<Int>, out: (MutableState<Int>, Draft) -> Unit) {
    h.setContent { SavedBody(registry, visit, out) }
  }

  @Composable
  private fun SavedBody(registry: SaveableStateRegistry, visit: State<Int>, out: (MutableState<Int>, Draft) -> Unit) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, LocalKeliverNavEntryVisit provides visit) {
      out(rememberSaveablePerVisit { mutableStateOf(0) }, rememberSaveablePerVisit(saver = draftSaver) { Draft("") })
    }
  }

  /**
   * Process death: the registry's saved values are restored into a new composition whose visit is NOT the one that was saved
   * (a new process starts its epochs again). A saved value is restored whatever the inputs, as Compose's `rememberSaveable`
   * does, which suits the visit that was live; and the `saver` parameter is the one used both ways.
   */
  @Test
  fun aSavedValueOfTheLiveVisitSurvivesProcessDeath() = runTest {
    var typed: MutableState<Int>? = null
    var draft: Draft? = null
    val visit1 = mutableStateOf(3)
    val registry1 = SaveableStateRegistry(restoredValues = null, canBeSaved = { true })
    val h1 = KHarness(this)
    mount(h1, registry1, visit1) { t, d ->
      typed = t
      draft = d
    }
    typed!!.value = 5
    draft!!.text = "half a note"
    // A new visit in the same process starts fresh (the helper's whole point)...
    visit1.value = 4
    h1.settle()
    assertEquals(0, typed!!.value)
    visit1.value = 3
    h1.settle()
    typed!!.value = 5
    draft!!.text = "half a note"
    val saved = registry1.performSave()

    // ...and after process death the value that was live comes back, in a composition whose visit differs.
    var restoredTyped: MutableState<Int>? = null
    var restoredDraft: Draft? = null
    val registry2 = SaveableStateRegistry(restoredValues = saved, canBeSaved = { true })
    val h2 = KHarness(this)
    mount(h2, registry2, mutableStateOf(1)) { t, d ->
      restoredTyped = t
      restoredDraft = d
    }
    try {
      assertEquals("half a note", restoredDraft!!.text, "through the saver that was passed")
      assertEquals(5, restoredTyped!!.value, "a saved value comes back after process death")
    } finally {
      h1.close()
      h2.close()
    }
  }
}
