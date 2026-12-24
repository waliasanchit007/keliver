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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable

/** The routes of an ordinary app, written as Navigation asks for them. */
@Serializable
internal sealed interface SRoute {
  @Serializable
  data object Home : SRoute

  /** `type` is the name the default JSON form uses for the class. */
  @Serializable
  data class Item(val id: Int, val type: String? = null) : SRoute

  @Serializable
  data class Page(val at: Long) : SRoute
}

/** A back stack and what its screens saved, after the guest is thrown away and made again (a rotation, a process death). */
@OptIn(ExperimentalKeliverNavApi::class)
class SavedNavTest {
  /** What each screen holds, by route: the last composition's. */
  private val typed = mutableMapOf<String, MutableState<String>>()

  @Composable
  private fun ItemScreen(id: Int?) {
    Leaf("item $id")
    typed["item $id"] = rememberSaveable { mutableStateOf("") }
    if (ownHolder) {
      rememberSaveableStateHolder().SaveableStateProvider("tab") { typed["tab of $id"] = rememberSaveable { mutableStateOf("") } }
    }
    // A back stack within the screen (tabs, a flow) with a second entry: each entry keeps its state in a registry of its own.
    val steps = rememberKeliverNavController<SRoute>(SRoute.Home)
    stepsOf[id] = steps
    KeliverNavHost(steps) { route ->
      Leaf("step")
      typed["step $route of $id"] = rememberSaveable { mutableStateOf("") }
    }
  }

  private val stepsOf = mutableMapOf<Int?, KeliverNavController<SRoute>>()

  /** Whether [ItemScreen] keeps state in a `rememberSaveableStateHolder` of the app's own. */
  private var ownHolder = false

  /** What a developer reads in the guest's log about a holder that lost its content. */
  private val losses = mutableListOf<String>()
  private val holderLosses = HolderLosses { losses += it }

  private val itemKind = KeliverNavKind.simple<SRoute, SRoute.Item>(id = "item") { route -> ItemScreen(route?.id) }

  private lateinit var nav: KeliverNavController<SRoute>

  /** One life of the guest: everything it has is in its composition, and [registry] is all that outlives it. */
  private inner class Life(scope: TestScope, saved: Map<String, List<Any?>>? = null, prepare: Boolean = false) {
    val registry = SaveableStateRegistry(saved) { true }
    val h = KHarness(scope)

    init {
      h.setContent { App(registry, prepare) }
      h.settle()
    }

    /** What the platform keeps: read while the guest runs, then the guest goes. */
    fun end(): Map<String, List<Any?>> = registry.performSave().also { h.close() }
  }

  @Composable
  private fun App(registry: SaveableStateRegistry, prepare: Boolean) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, LocalHolderLosses provides holderLosses) {
      FeaturesProvided(Container2) {
        nav = rememberKeliverNavController<SRoute>(SRoute.Home)
        // A clock that stands still: no test depends on how fast the machine runs.
        nav.kindController.timeSource = FakeTime()
        KeliverNavHost(nav, KeliverNavRetention(KFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(itemKind)) { route ->
          when (route) {
            SRoute.Home -> {
              Leaf("home")
              typed["home"] = rememberSaveable { mutableStateOf("") }
              if (prepare) KeliverNavPrepare(nav, itemKind)
            }

            is SRoute.Item -> itemKind.Destination(route)

            is SRoute.Page -> {
              Leaf("page")
              typed["page ${route.at}"] = rememberSaveable { mutableStateOf("") }
            }
          }
        }
      }
    }
  }

  @Test
  fun theStackAndEveryScreensStateComeBack() = runTest {
    val page = SRoute.Page(Long.MAX_VALUE)
    val item = SRoute.Item(7, type = "a word")
    val first = Life(this)
    typed.getValue("home").value = "a search"
    nav.navigate(page)
    first.h.settle()
    typed.getValue("page ${page.at}").value = "halfway"
    nav.navigate(item)
    first.h.settle()
    typed.getValue("item 7").value = "a comment"
    val saved = first.end()
    typed.clear()

    val second = Life(this, saved)
    assertEquals(listOf(SRoute.Home, page, item), nav.backstack)
    assertEquals("a comment", typed.getValue("item 7").value)
    nav.pop()
    second.h.settle()
    assertEquals("halfway", typed.getValue("page ${page.at}").value, "a covered screen's state too, when back reaches it")
    nav.pop()
    second.h.settle()
    assertEquals("a search", typed.getValue("home").value)

    // And an entry opened now is a new one: nothing of an old entry is in it.
    nav.navigate(page)
    second.h.settle()
    assertEquals("", typed.getValue("page ${page.at}").value)
    second.h.close()
  }

  @Test
  fun aSecondLifeSavesWhatNoScreenAskedForYet() = runTest {
    val first = Life(this)
    typed.getValue("home").value = "a search"
    nav.navigate(SRoute.Item(7))
    first.h.settle()
    // Only the top is composed after a restore; the state of the one below goes from one life to the next.
    val second = Life(this, first.end())
    val third = Life(this, second.end())
    nav.pop()
    third.h.settle()
    assertEquals("a search", typed.getValue("home").value)
    third.h.close()
  }

  /** I7: the screen a kind's prepared entry showed is saved with its route, and comes back composed as any other screen. */
  @Test
  fun aBoundKindsScreenComesBackWithItsState() = runTest {
    val first = Life(this, prepare = true)
    first.h.settle(20)
    nav.navigate(SRoute.Item(7))
    first.h.settle()
    assertNotNull(nav.entries.last().kindEntry, "the tap was bound to the prepared entry: the state is in the kind's own composition")
    typed.getValue("item 7").value = "a comment"
    val saved = first.end()
    typed.clear()

    val second = Life(this, saved, prepare = true)
    assertEquals(listOf(SRoute.Home, SRoute.Item(7)), nav.backstack)
    assertNull(nav.entries.last().kindEntry, "nothing is prepared in a new process: the screen is composed inline")
    assertEquals("a comment", typed.getValue("item 7").value)
    // Again, now saved from the inline place; and the kind works as before after it.
    val third = Life(this, second.end(), prepare = true)
    assertEquals("a comment", typed.getValue("item 7").value)
    nav.pop()
    third.h.settle(20)
    nav.navigate(SRoute.Item(8))
    third.h.settle()
    assertNotNull(nav.entries.last().kindEntry, "prepared again once the calling screen is back")
    assertEquals("", typed.getValue("item 8").value)
    third.h.close()
  }

  /** And what is in a back stack of the screen's own, on top and covered. */
  @Test
  fun aBoundKindsInnerBackStackComesBackToo() = runTest {
    val step = SRoute.Page(1)
    val first = Life(this, prepare = true)
    first.h.settle(20)
    nav.navigate(SRoute.Item(7))
    first.h.settle()
    assertNotNull(nav.entries.last().kindEntry)
    typed.getValue("step ${SRoute.Home} of 7").value = "the first step"
    stepsOf.getValue(7).navigate(step)
    first.h.settle()
    typed.getValue("step $step of 7").value = "the second step"
    val saved = first.end()
    typed.clear()

    val second = Life(this, saved, prepare = true)
    assertNull(nav.entries.last().kindEntry, "composed inline, at another place")
    assertEquals(listOf(SRoute.Home, step), stepsOf.getValue(7).backstack)
    assertEquals("the second step", typed.getValue("step $step of 7").value)
    // Saved again before anybody went back to the first step.
    val third = Life(this, second.end(), prepare = true)
    stepsOf.getValue(7).pop()
    third.h.settle()
    assertEquals("the first step", typed.getValue("step ${SRoute.Home} of 7").value)
    third.h.close()
    assertEquals(emptyList(), losses)
  }

  /** A known gap: Compose gives the content of an app's own holder a registry nothing can reach. The developer reads of it, once. */
  @Test
  fun anAppsOwnHolderInABoundKindsScreenIsReportedOnce() = runTest {
    ownHolder = true
    // Composed inline both times, as any screen: nothing is lost.
    val first = Life(this)
    nav.navigate(SRoute.Item(7))
    first.h.settle()
    typed.getValue("tab of 7").value = "in a tab"
    val second = Life(this, first.end())
    assertEquals("in a tab", typed.getValue("tab of 7").value)
    second.h.close()
    assertEquals(emptyList(), losses)

    repeat(2) {
      val prepared = Life(this, prepare = true)
      prepared.h.settle(20)
      nav.navigate(SRoute.Item(7))
      prepared.h.settle()
      assertNotNull(nav.entries.last().kindEntry)
      typed.getValue("item 7").value = "a comment"
      typed.getValue("tab of 7").value = "in a tab"
      val after = Life(this, prepared.end(), prepare = true)
      assertEquals("a comment", typed.getValue("item 7").value)
      assertEquals("", typed.getValue("tab of 7").value, "found after all: take the gap out of docs/DEVICE_HOST.md")
      after.h.close()
    }
    assertTrue("rememberSaveableStateHolder" in losses.single(), losses.single())
  }

  /** A prepared entry nobody opened, and a parked one, save nothing: they are made again when idle. */
  @Test
  fun aPreparedAndAParkedEntrySaveNothing() = runTest {
    val first = Life(this, prepare = true)
    first.h.settle(20)
    val shell = assertNotNull(nav.kindController.prepared.singleOrNull())
    typed.getValue("item null").value = "written by the shell"
    assertEquals(emptyList(), valuesOf(first.registry.performSave(), shell.nav.id))

    nav.navigate(SRoute.Item(7))
    first.h.settle()
    typed.getValue("item 7").value = "a comment"
    assertTrue(valuesOf(first.registry.performSave(), shell.nav.id).isNotEmpty())
    nav.pop()
    first.h.settle(20)
    assertEquals(emptyList(), valuesOf(first.registry.performSave(), shell.nav.id))
    first.h.close()
  }

  /**
   * What the back stack's SaveableStateHolder saved for one entry. Nulls left out: two calls that have one key (as Compose gives the item's
   * text and its inner back stack) are saved as a list with a place for each, and a place without a value is null.
   */
  private fun valuesOf(saved: Map<String, List<Any?>>, id: Long): List<Any> =
    saved.values.flatten().filterIsInstance<Map<*, *>>().firstNotNullOfOrNull { it[id] as? Map<*, *> }.orEmpty()
      .values.flatMap { it as List<*> }.filterNotNull()

  /** Without `@Serializable` the stack cannot be saved: it starts again, says so, and no new screen gets an old one's state. */
  @Test
  fun aStackThatCannotBeSavedStartsAgainAndIsReported() {
    val reports = mutableListOf<String>()
    val saver = navControllerSaver<KRoute>(KRoute.Home, { null }) { reports += it }
    val scope = SaverScope { true }

    val old = KeliverNavController<KRoute>(KRoute.Home)
    with(saver) { scope.save(old) }
    assertEquals(emptyList(), reports, "a stack at its start has nothing to lose")

    old.navigate(KRoute.Plain)
    val saved = assertNotNull(with(saver) { scope.save(old) })
    assertTrue("Plain needs @Serializable" in reports.single(), reports.single())
    val restored = assertNotNull(saver.restore(saved))
    assertEquals(listOf<KRoute>(KRoute.Home), restored.backstack)
    restored.navigate(KRoute.Plain)
    assertTrue(restored.entries.last().id > old.entries.last().id, "the old entry's saved state is not the new one's")
  }

  @Test
  fun aKeyIsFoundFromAnotherPlace() {
    // Two paths to the same call, as Compose hashes them: rotate, then xor.
    fun key(place: Long, vararg calls: Long): String = calls.fold(place) { hash, call -> hash.rotateLeft(3) xor call }.toString(36)
    val old = -0x2ab7_19c3_55ef_0123L
    val now = 0x1234_5678_9abc_def0L
    val calls = longArrayOf(0x55aaL, -7L, 0x7fff_1234L)
    val candidates = keysFromPlace(key(now, *calls), now = key(now, 99L), old = key(old, 99L))
    assertTrue(key(old, *calls) in candidates)
    assertTrue(keysFromPlace("the app's own key", key(now), key(old)).none())
  }
}
